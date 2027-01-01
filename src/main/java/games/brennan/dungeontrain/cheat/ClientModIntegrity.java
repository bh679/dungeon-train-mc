package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * A guest's own mods, judged for that guest alone: on a dedicated server, and on a world its host
 * opened to others (Open to LAN, Essential).
 *
 * <p>{@link CheatModIntegrity} and {@link UnapprovedModIntegrity} read the mod list of the JVM the
 * server runs in. That is the host's whole game, and nobody else's: a guest's client-only mods
 * (x-ray, a minimap with a mob radar) are not in it. So each remote client reports what it has
 * installed as it joins ({@code net.ClientModReportPacket}), and the server judges that list with
 * the same rules and the same relay switches it applies to itself. The host of an integrated
 * server sends nothing and is not judged here ({@link #judges}).</p>
 *
 * <p><b>Who it costs.</b> Only the player who has the mod. A client mod helps its owner find or
 * survive things; it creates nothing, so nothing counterfeit can be handed on, and a guest cannot
 * use one to put the host into Free Play. A mod on the server changes the game for everyone and
 * still costs everyone. A host is told once which guest it is.</p>
 *
 * <p><b>No report.</b> A client that sends nothing within {@link #GRACE_TICKS} is Free Play until it
 * does. Until then the player is left alone: everything that reads {@link RunIntegrity#isCheated}
 * at login would otherwise treat a fair player as Free Play for the first second of every join.
 * A report that leaves out the game itself ({@link #plausible}) counts as none.</p>
 *
 * <p><b>It stays for the run.</b> What a guest was caught with is kept on the player
 * ({@link ModCheckLatch}), so coming back without it does not make the same run count again. It
 * ends where {@code RUN_CHEATED} ends: with the life on a dedicated server, with the world
 * elsewhere. Silence is never kept: it costs only while it lasts.</p>
 *
 * <p>This is a soft honesty check like the rest: a rewritten client can report whatever it likes.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ClientModIntegrity {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How long a joining client has to report before it counts as unchecked: 30 s. */
    static final int GRACE_TICKS = 600;
    private static final int SWEEP_INTERVAL_TICKS = 20;
    /** A client re-reports when its file scan finishes; more than a few is noise. */
    static final int MAX_REPORTS_PER_LOGIN = 4;

    /** What a client said it has installed. */
    public record Report(boolean scanned, Map<String, String> mods, List<ModFileFingerprint> files) {
        public Report {
            mods = Map.copyOf(mods);
            files = List.copyOf(files);
        }
    }

    /** What that came to: display strings per kind, each empty when clean. */
    public record Verdict(List<String> cheat, List<String> unapproved, List<String> unverified) {
        static final Verdict CLEAN = new Verdict(List.of(), List.of(), List.of());
    }

    /** Ids every real game reports. A list without them was not read from a game. */
    static final Set<String> ALWAYS_PRESENT = Set.of("minecraft", "neoforge", DungeonTrain.MOD_ID);

    private static final class Entry {
        final int joinedTick;
        volatile Report report;
        /** What this run was caught with before, or on this visit. */
        volatile ModCheckLatch latch = ModCheckLatch.EMPTY;
        /** The report and the latch together: what the run is judged on. */
        volatile Verdict verdict = Verdict.CLEAN;
        /** The report alone, to tell "installed now" from "installed earlier". */
        volatile Verdict current = Verdict.CLEAN;
        volatile boolean graceOver;
        boolean hostTold;
        int reports;

        Entry(int joinedTick) {
            this.joinedTick = joinedTick;
        }
    }

    private static final Map<UUID, Entry> ENTRIES = new ConcurrentHashMap<>();
    private static int tickCounter;

    private ClientModIntegrity() {}

    /** Is this player Free Play for their own installed mods, or for never reporting them? */
    public static boolean isPlayerFreePlay(ServerPlayer player) {
        Entry e = ENTRIES.get(player.getUUID());
        if (e == null) return false;
        Report r = e.report;
        return costs(r != null, r != null && r.scanned(), e.graceOver, e.verdict,
            ApprovedModList.enforce(), ApprovedModList.enforceHashes());
    }

    /**
     * Pure: does this state cost the run? A report sent before the client's file scan finished is
     * followed by a second, so its missing file list is given the same grace time as no report.
     * A finding costs whether or not a report has come: it may be one kept from an earlier visit.
     */
    static boolean costs(boolean reported, boolean scanned, boolean graceOver, Verdict v,
                         boolean enforceIds, boolean enforceHashes) {
        if (found(v, enforceIds, enforceHashes)) return true;
        if (!reported) return graceOver;
        return enforceHashes && !scanned && graceOver;
    }

    /** Pure: does this verdict name something that costs, under these switches? */
    static boolean found(Verdict v, boolean enforceIds, boolean enforceHashes) {
        return !v.cheat().isEmpty()
            || (enforceIds && !v.unapproved().isEmpty())
            || (enforceHashes && !v.unverified().isEmpty());
    }

    /**
     * Pure: is this player's own game judged here? Everyone real except the host of an integrated
     * server, whose game is the server's JVM and is read by the server's own checks.
     */
    static boolean judges(boolean fake, boolean integratedHost) {
        return !fake && !integratedHost;
    }

    /** Pure: could this list have come from a real game? It always names these three. */
    static boolean plausible(Report report) {
        return report.mods().keySet().containsAll(ALWAYS_PRESENT);
    }

    /** Pure: a "scan finished" report that names no file did not finish a scan. */
    static Report normalised(Report report) {
        if (!report.scanned() || !report.files().isEmpty()) return report;
        return new Report(false, report.mods(), report.files());
    }

    /** The reasons behind {@link #isPlayerFreePlay}, for the badge tooltip. */
    public static List<RunIntegrity.FreePlayCause> causes(ServerPlayer player) {
        if (!isPlayerFreePlay(player)) return List.of();
        Entry e = ENTRIES.get(player.getUUID());
        if (e == null) return List.of();
        List<RunIntegrity.FreePlayCause> out = new ArrayList<>();
        if (earlierOnly(e)) {
            out.add(cause("mods_earlier", foundItems(e.verdict)));
            return out;
        }
        if (e.report == null) {
            out.add(cause("mods_unreported", List.of()));
            return out;
        }
        Verdict v = e.verdict;
        if (!v.cheat().isEmpty()) out.add(cause("cheat_mod", v.cheat()));
        if (ApprovedModList.enforce() && !v.unapproved().isEmpty()) out.add(cause("unapproved_mod", v.unapproved()));
        if (ApprovedModList.enforceHashes() && !unverifiedOf(e).isEmpty()) out.add(cause("unverified_mod", unverifiedOf(e)));
        return out;
    }

    /** The unverified files, or the "still being checked" line for a file list that never came. */
    private static List<String> unverifiedOf(Entry e) {
        Report r = e.report;
        if (r != null && !r.scanned() && e.graceOver) return List.of(UnapprovedModIntegrity.PENDING);
        return e.verdict.unverified();
    }

    /** Is the run paying only for what was kept from before, with nothing flagged in the game now? */
    private static boolean earlierOnly(Entry e) {
        boolean ids = ApprovedModList.enforce();
        boolean hashes = ApprovedModList.enforceHashes();
        return found(e.verdict, ids, hashes) && !found(e.current, ids, hashes);
    }

    /** Everything in a verdict that costs under the live switches, as one list. */
    private static List<String> foundItems(Verdict v) {
        List<String> out = new ArrayList<>(v.cheat());
        if (ApprovedModList.enforce()) out.addAll(v.unapproved());
        if (ApprovedModList.enforceHashes()) out.addAll(v.unverified());
        return out;
    }

    private static RunIntegrity.FreePlayCause cause(String key, List<String> details) {
        return new RunIntegrity.FreePlayCause(
            Component.translatable("chat.dungeontrain.free_play.cause." + key), RunIntegrity.detailLine(details));
    }

    /** Start the clock for a joining player. Called from {@code CheatDetectionEvents.onLogin}. */
    public static void onLogin(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        boolean host = server != null && server.isSingleplayerOwner(player.getGameProfile());
        if (!judges(player instanceof FakePlayer, host)) return;
        Entry e = new Entry(server == null ? 0 : server.getTickCount());
        if (player.hasData(ModDataAttachments.MOD_CHECK_LATCH.get())) {
            e.latch = player.getData(ModDataAttachments.MOD_CHECK_LATCH.get());
            if (!e.latch.isEmpty()) e.verdict = judgeLive(e.latch.applyTo(null));
        }
        ENTRIES.put(player.getUUID(), e);
        // A run already paying for an earlier visit is told now; the login's own reconcile (which
        // runs after this) puts the badge on.
        if (isPlayerFreePlay(player)) {
            LOGGER.info("[DungeonTrain] {} is on a run flagged earlier: {}", player.getGameProfile().getName(),
                describe(e.verdict));
            try {
                sendNotice(player, e);
                tellHost(player, e);
            } catch (Exception ex) {
                LOGGER.warn("[DungeonTrain] Could not tell {} about the mod check", player.getName().getString(), ex);
            }
        }
    }

    /** A client's report has arrived whole. Server thread. */
    public static void onReport(ServerPlayer player, Report raw) {
        Entry e = ENTRIES.get(player.getUUID());
        if (e == null || ++e.reports > MAX_REPORTS_PER_LOGIN) return;
        if (!plausible(raw)) {
            // Counts as no report: the grace clock keeps running.
            LOGGER.warn("[DungeonTrain] {} sent a mod list without the game in it ({} mods): ignored.",
                player.getGameProfile().getName(), raw.mods().size());
            return;
        }
        Report report = normalised(raw);
        boolean before = isPlayerFreePlay(player);
        Verdict previous = e.verdict;
        e.report = report;
        settle(player, e);
        boolean after = isPlayerFreePlay(player);
        LOGGER.info("[DungeonTrain] {} reported {} mods, {} files{}: {}", player.getGameProfile().getName(),
            report.mods().size(), report.files().size(), report.scanned() ? "" : " (file scan not finished)",
            describe(e.verdict));
        if (before != after || (after && !previous.equals(e.verdict))) apply(player, e, after);
    }

    /** The relay's lists changed: judge every stored report again. Server thread. */
    public static void rejudgeAll(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Entry e = ENTRIES.get(player.getUUID());
            if (e == null || (e.report == null && e.latch.isEmpty())) continue;
            boolean before = isPlayerFreePlay(player);
            settle(player, e);
            boolean after = isPlayerFreePlay(player);
            if (before != after) apply(player, e, after);
        }
    }

    /**
     * Judge this player again from what they sent and what is kept, and keep anything new that
     * costs. Server thread.
     */
    private static void settle(ServerPlayer player, Entry e) {
        Report report = e.report;
        boolean ids = ApprovedModList.enforce();
        boolean hashes = ApprovedModList.enforceHashes();
        if (report != null) {
            e.current = judgeLive(report);
            if (found(e.current, ids, hashes) && LiveServer.isEnforcing()) {
                // Sent away, and nothing is kept: without the mod, the same run carries on.
                kickForMods(player, e.current);
                e.verdict = e.latch.isEmpty() ? Verdict.CLEAN : judgeLive(e.latch.applyTo(null));
                return;
            }
            if (found(e.current, ids, hashes)) {
                try {
                    ModCheckLatch grown = e.latch.plus(report, liveJudge(), ids, hashes);
                    if (grown != e.latch) {
                        e.latch = grown;
                        player.setData(ModDataAttachments.MOD_CHECK_LATCH.get(), grown);
                    }
                } catch (RuntimeException ex) {
                    // The run still costs for as long as the report stands; only the keeping failed.
                    LOGGER.warn("[DungeonTrain] Could not keep {}'s mod check: {}",
                        player.getGameProfile().getName(), ex.toString());
                }
            }
        }
        e.verdict = report == null && e.latch.isEmpty() ? Verdict.CLEAN : judgeLive(e.latch.applyTo(report));
    }

    /** A Live server: known cheat mods count towards a ban, a mod that only isn't approved does not. */
    private static void kickForMods(ServerPlayer player, Verdict verdict) {
        LiveServer.kick(player, offenceFor(verdict), String.join(", ", foundItems(verdict)));
    }

    /** Pure. */
    static LiveServer.Offence offenceFor(Verdict verdict) {
        return verdict.cheat().isEmpty() ? LiveServer.Offence.UNAPPROVED_MOD : LiveServer.Offence.CHEAT_MOD;
    }

    /** The live lists, read once, as a judge for any number of reports. */
    private static Function<Report, Verdict> liveJudge() {
        Set<String> cheat = CheatModList.effective();
        Set<String> approved = ApprovedModList.approved();
        List<String> prefixes = ApprovedModList.prefixes();
        Set<String> revoked = ApprovedModList.revoked();
        Set<String> hashes = ApprovedModList.approvedHashes();
        Set<String> carriers = ApprovedModList.carrierApproved();
        return r -> judge(r, cheat, approved, prefixes, revoked, hashes, carriers);
    }

    private static Verdict judgeLive(Report report) {
        try {
            return liveJudge().apply(report);
        } catch (RuntimeException ex) {
            // Same direction as the server's own scan: a judgement that throws is not a clean one.
            LOGGER.warn("[DungeonTrain] Could not judge a client's mod report: {}", ex.toString());
            return new Verdict(List.of(), List.of(), List.of(UnapprovedModIntegrity.UNCHECKABLE));
        }
    }

    /**
     * Pure: one report against the lists. Ids use the server's own two rules unchanged. A file
     * counts as verified when its hash, or the hash of the jar that generated it, is approved; the
     * package comparison the server runs on its own files needs the jar and is not repeated here.
     */
    static Verdict judge(Report report, Set<String> cheatIds, Set<String> approvedIds, List<String> prefixes,
                         Set<String> revokedIds, Set<String> approvedSha1s, Set<String> carrierApproved) {
        List<String> cheat = CheatModIntegrity.detectedFrom(cheatIds, report.mods());
        List<String> unapproved = UnapprovedModIntegrity.unapprovedFrom(approvedIds, prefixes, revokedIds,
            cheatIds, report.mods());
        TreeSet<String> unverified = new TreeSet<>();
        for (ModFileFingerprint f : report.files()) {
            boolean ok = ApprovedModList.isFileApproved(f, approvedSha1s)
                || (f.carrierSha1() != null && !f.carrierSha1().isEmpty()
                    && (approvedSha1s.contains(f.carrierSha1()) || carrierApproved.contains(f.carrierSha1())));
            if (!ok) unverified.add(f.display());
        }
        return new Verdict(cheat, unapproved, List.copyOf(unverified));
    }

    /** Bring the badge, the Ender Chest and the chat in line after this player's answer changed. */
    private static void apply(ServerPlayer player, Entry e, boolean freePlay) {
        try {
            RunIntegrity.reconcileFreePlayEffect(player);
            EnderChestLockBridge.engage(player);
            games.brennan.dungeontrain.command.PerksCommandVisibility.refreshAll(player.getServer());
            if (!freePlay) {
                if (!RunIntegrity.isCheated(player)) {
                    player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.mods_cleared")
                        .withStyle(ChatFormatting.GREEN));
                }
                return;
            }
            sendNotice(player, e);
            tellHost(player, e);
        } catch (Exception ex) {
            LOGGER.warn("[DungeonTrain] Could not apply the mod check to {}", player.getName().getString(), ex);
        }
    }

    /**
     * On a world its host opened to others, tell the host once per visit which guest is in Free
     * Play for their mods, and that it costs the host nothing. A dedicated server has no host.
     */
    private static void tellHost(ServerPlayer guest, Entry e) {
        MinecraftServer server = guest.getServer();
        if (e.hostTold || server == null || server.isDedicatedServer()) return;
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (other == guest || !server.isSingleplayerOwner(other.getGameProfile())) continue;
            e.hostTold = true;
            other.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.guest_mods",
                guest.getGameProfile().getName()).withStyle(ChatFormatting.GRAY));
        }
    }

    private static void sendNotice(ServerPlayer player, Entry e) {
        if (earlierOnly(e)) {
            RunIntegrity.sendFreePlayNotice(player,
                Component.translatable("chat.dungeontrain.free_play.cause.mods_earlier"));
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.cheat_mods",
                String.join(", ", foundItems(e.verdict))).withStyle(ChatFormatting.GRAY));
            return;
        }
        if (e.report == null) {
            RunIntegrity.sendFreePlayNotice(player,
                Component.translatable("chat.dungeontrain.free_play.cause.mods_unreported"));
            return;
        }
        Verdict v = e.verdict;
        if (!v.cheat().isEmpty()) {
            notice(player, "cheat_mod", "cheat_mods", v.cheat());
        }
        if (ApprovedModList.enforce() && !v.unapproved().isEmpty()) {
            notice(player, "unapproved_mod", "unapproved_mods", v.unapproved());
        }
        if (ApprovedModList.enforceHashes() && !unverifiedOf(e).isEmpty()) {
            notice(player, "unverified_mod", "unverified_mods", unverifiedOf(e));
        }
    }

    /** The same three lines the server's own mods get at login: cause, what, and what to do. */
    private static void notice(ServerPlayer player, String causeKey, String listKey, List<String> items) {
        RunIntegrity.sendFreePlayNotice(player,
            Component.translatable("chat.dungeontrain.free_play.cause." + causeKey));
        player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play." + listKey,
            String.join(", ", items)).withStyle(ChatFormatting.GRAY));
        player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play." + listKey + "_fix")
            .withStyle(ChatFormatting.GRAY));
    }

    private static String describe(Verdict v) {
        if (v.equals(Verdict.CLEAN)) return "clean";
        return "cheat=" + v.cheat() + " unapproved=" + v.unapproved() + " unverified=" + v.unverified();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (ENTRIES.isEmpty()) return;
        if (++tickCounter < SWEEP_INTERVAL_TICKS) return;
        tickCounter = 0;
        MinecraftServer server = event.getServer();
        int now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Entry e = ENTRIES.get(player.getUUID());
            if (e == null || e.graceOver) continue;
            Report r = e.report;
            if (r != null && r.scanned()) continue;
            if (!graceOver(e.joinedTick, now)) continue;
            if (LiveServer.isEnforcing() && costs(r != null, false, true, Verdict.CLEAN,
                    ApprovedModList.enforce(), ApprovedModList.enforceHashes())) {
                LiveServer.kick(player, LiveServer.Offence.NO_MOD_LIST, "");
                continue;
            }
            boolean before = isPlayerFreePlay(player);
            e.graceOver = true;
            if (before == isPlayerFreePlay(player)) continue;
            LOGGER.warn("[DungeonTrain] {} sent no {} within {} s: Free Play until one arrives.",
                player.getGameProfile().getName(), r == null ? "mod report" : "mod file list", GRACE_TICKS / 20);
            apply(player, e, true);
        }
    }

    /** Pure: has a client that joined at {@code joinedTick} run out of time to report? */
    static boolean graceOver(int joinedTick, int nowTick) {
        return nowTick - joinedTick >= GRACE_TICKS;
    }

    /**
     * Where a death starts a new run (a dedicated server), the new run starts with nothing kept,
     * exactly as {@link SharedWorldFairPlay#onClone} drops {@code RUN_CHEATED}. Elsewhere the run is
     * the world, and what is kept stays with it.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClone(PlayerEvent.Clone event) {
        if (!SharedWorldFairPlay.isActive() || !event.isWasDeath()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        player.removeData(ModDataAttachments.MOD_CHECK_LATCH.get());
        Entry e = ENTRIES.get(player.getUUID());
        if (e == null || e.latch.isEmpty()) return;
        e.latch = ModCheckLatch.EMPTY;
        // What is installed right now is still installed: the new run is judged on it at once.
        settle(player, e);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        ENTRIES.remove(event.getEntity().getUUID());
        games.brennan.dungeontrain.net.ClientModReportPacket.forget(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ENTRIES.clear();
        tickCounter = 0;
    }
}
