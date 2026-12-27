package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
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

/**
 * A guest's own mods on a <b>dedicated server</b>, judged for that guest alone.
 *
 * <p>{@link CheatModIntegrity} and {@link UnapprovedModIntegrity} read the mod list of the JVM the
 * server runs in. In singleplayer that is the player's whole game. On a dedicated server it is only
 * the server's mods, so a guest's client-only mods (x-ray, a minimap with a mob radar) were never
 * seen. Here each client reports what it has installed as it joins
 * ({@code net.ClientModReportPacket}), and the server judges that list with the same rules and the
 * same relay switches it applies to itself.</p>
 *
 * <p><b>Who it costs.</b> Only the player who has the mod. A client mod helps its owner find or
 * survive things; it creates nothing, so nothing counterfeit can be handed on. A mod on the server
 * changes the game for everyone and still costs everyone.</p>
 *
 * <p><b>No report.</b> A client that sends nothing within {@link #GRACE_TICKS} is Free Play until it
 * does. Until then the player is left alone: everything that reads {@link RunIntegrity#isCheated}
 * at login would otherwise treat a fair player as Free Play for the first second of every join.</p>
 *
 * <p>Session-only: nothing is saved, and the answer lasts while the player is connected. This is a
 * soft honesty check like the rest: a rewritten client can report whatever it likes.</p>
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

    private static final class Entry {
        final int joinedTick;
        volatile Report report;
        volatile Verdict verdict = Verdict.CLEAN;
        volatile boolean graceOver;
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
        if (!SharedWorldFairPlay.isActive()) return false;
        Entry e = ENTRIES.get(player.getUUID());
        if (e == null) return false;
        Report r = e.report;
        return costs(r != null, r != null && r.scanned(), e.graceOver, e.verdict,
            ApprovedModList.enforce(), ApprovedModList.enforceHashes());
    }

    /**
     * Pure: does this state cost the run? A report sent before the client's file scan finished is
     * followed by a second, so its missing file list is given the same grace time as no report.
     */
    static boolean costs(boolean reported, boolean scanned, boolean graceOver, Verdict v,
                         boolean enforceIds, boolean enforceHashes) {
        if (!reported) return graceOver;
        return !v.cheat().isEmpty()
            || (enforceIds && !v.unapproved().isEmpty())
            || (enforceHashes && (!v.unverified().isEmpty() || (!scanned && graceOver)));
    }

    /** The reasons behind {@link #isPlayerFreePlay}, for the badge tooltip. */
    public static List<RunIntegrity.FreePlayCause> causes(ServerPlayer player) {
        if (!isPlayerFreePlay(player)) return List.of();
        Entry e = ENTRIES.get(player.getUUID());
        if (e == null) return List.of();
        List<RunIntegrity.FreePlayCause> out = new ArrayList<>();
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

    private static RunIntegrity.FreePlayCause cause(String key, List<String> details) {
        return new RunIntegrity.FreePlayCause(
            Component.translatable("chat.dungeontrain.free_play.cause." + key), RunIntegrity.detailLine(details));
    }

    /** Start the clock for a joining player. Called from {@code CheatDetectionEvents.onLogin}. */
    public static void onLogin(ServerPlayer player) {
        if (!SharedWorldFairPlay.isActive() || player instanceof FakePlayer) return;
        MinecraftServer server = player.getServer();
        ENTRIES.put(player.getUUID(), new Entry(server == null ? 0 : server.getTickCount()));
    }

    /** A client's report has arrived whole. Server thread. */
    public static void onReport(ServerPlayer player, Report report) {
        if (!SharedWorldFairPlay.isActive()) return;
        Entry e = ENTRIES.get(player.getUUID());
        if (e == null || ++e.reports > MAX_REPORTS_PER_LOGIN) return;
        boolean before = isPlayerFreePlay(player);
        Verdict previous = e.verdict;
        e.verdict = judgeLive(report);
        e.report = report;
        boolean after = isPlayerFreePlay(player);
        LOGGER.info("[DungeonTrain] {} reported {} mods, {} files{}: {}", player.getGameProfile().getName(),
            report.mods().size(), report.files().size(), report.scanned() ? "" : " (file scan not finished)",
            describe(e.verdict));
        if (before != after || (after && !previous.equals(e.verdict))) apply(player, e, after);
    }

    /** The relay's lists changed: judge every stored report again. Server thread. */
    public static void rejudgeAll(MinecraftServer server) {
        if (!SharedWorldFairPlay.isActive() || server == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Entry e = ENTRIES.get(player.getUUID());
            if (e == null || e.report == null) continue;
            boolean before = isPlayerFreePlay(player);
            e.verdict = judgeLive(e.report);
            boolean after = isPlayerFreePlay(player);
            if (before != after) apply(player, e, after);
        }
    }

    private static Verdict judgeLive(Report report) {
        try {
            return judge(report, CheatModList.effective(), ApprovedModList.approved(), ApprovedModList.prefixes(),
                ApprovedModList.revoked(), ApprovedModList.approvedHashes(), ApprovedModList.carrierApproved());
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
        } catch (Exception ex) {
            LOGGER.warn("[DungeonTrain] Could not apply the mod check to {}", player.getName().getString(), ex);
        }
    }

    private static void sendNotice(ServerPlayer player, Entry e) {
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
        if (!SharedWorldFairPlay.isActive()) return;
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
