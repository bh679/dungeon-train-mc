package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.DtModVerifyBridge;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Dungeon Train's difficulty and loot balance assume a level playing field. {@link CheatModIntegrity}
 * asks whether a mod we know is cheating is installed; this class asks the broader question the
 * balance actually depends on — is everything installed something we have <b>approved</b>? A run
 * with an unapproved mod present is not necessarily cheating, but it is not comparable to anyone
 * else's, so it runs in <b>Free Play</b> (see {@link RunIntegrity}).
 *
 * <p><b>Session-only</b>, exactly like {@link CheatModIntegrity}: the mod list is re-scanned at
 * every server start ({@link ServerAboutToStartEvent} — covers the SP integrated server and
 * dedicated servers) and cleared on stop. Removing the mod restores normal play on the next boot.
 * Nothing is written to the world or player.</p>
 *
 * <p><b>Enforcement ships ON and the relay can switch it off</b> ({@link ApprovedModList#enforce}).
 * While it is off the scan still runs and still logs what it found, but {@link #isSessionFreePlay}
 * returns false and no run is affected. That kill switch exists because the failure direction here
 * is the opposite of the blacklist's — a missing blacklist entry lets one cheat through, a missing
 * APPROVAL free-plays every honest player running that mod.</p>
 *
 * <p><b>Known cheat mods are left to {@link CheatModIntegrity}.</b> They are unapproved too, but
 * naming them twice at login would say the same thing in a vaguer way; the specific "a known cheat
 * mod is installed" notice is the more useful one, so this class excludes them from its own list.</p>
 *
 * <p><b>Coverage:</b> in single-player the integrated server shares the JVM with the client, so
 * {@link ModList} sees <em>all</em> mods including client-only ones — the primary case. On a
 * dedicated server, {@link ModList} sees only server-side mods, and on a world opened to others
 * only the host's; each guest's own mods are reported by their game and judged for them alone by
 * {@link ClientModIntegrity}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class UnapprovedModIntegrity {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Unapproved mods found at the current server session's boot, as {@code "<modId> v<version>"}
     * display strings; empty when clean (or no server is running). Immutable snapshot, replaced
     * whole — never mutated (volatile: written on the server thread, read from event handlers).
     *
     * <p>Populated whether or not enforcement is on: with the relay kill switch thrown, detection
     * still runs and gets logged while the consequence does not.</p>
     */
    private static volatile List<String> detected = List.of();

    /**
     * Installed mod FILES the relay could not verify at this session's boot — the hash-verified
     * half (2026-10), as {@link ModFileFingerprint#display()} strings. A file is unverified when its
     * SHA-1 is not on {@link ApprovedModList#approvedHashes()}: not a published build of an
     * approved mod, or one the relay has not placed yet. Costs the run only while
     * {@link ApprovedModList#enforceHashes()} is on. Immutable, replaced whole.
     */
    private static volatile List<String> unverified = List.of();

    /** What a scan that has not finished yet reads as while it is pending (fails closed). */
    static final String PENDING = "mod files (still being checked)";
    /** What a judgement that threw reads as while the engine is present (fails closed). */
    static final String UNCHECKABLE = "mod files (could not be checked)";

    private static volatile net.minecraft.server.MinecraftServer server;

    /**
     * Mod ids whose file is judged by id elsewhere and so is never hashed: the game, the loader,
     * DT's own jar (with everything it embeds) and the verification engine itself.
     */
    public static final Set<String> EXEMPT_IDS = Set.of("minecraft", "neoforge", "forge", "dungeontrain", "dtmodverify");

    /** How long the boot-time scan waits for the engine's file scan before judging without it. */
    static final long SCAN_WAIT_MS = 5000;
    /**
     * How long server start waits for an in-flight relay verify before judging from the cache. A
     * client's fetch started at the title screen and is long done; a dedicated server's starts
     * here, and a few seconds is cheap next to a session judged a launch late.
     */
    static final long FETCH_WAIT_MS = 8000;
    /** How long server start waits for a running re-check of flagged files before judging without it. */
    static final long RECHECK_WAIT_MS = 15_000;
    private static volatile boolean serverRunning;

    /** The verdict tiers of the file check — anything but {@link #VERIFIED} costs the run (see {@link #tierOf}). */
    public enum Tier { VERIFIED, PLAUSIBLE, UNKNOWN, SUSPECT }

    private UnapprovedModIntegrity() {}

    /**
     * Is the current server session Free Play because of the whitelist — an unapproved mod ID
     * (while id enforcement is on) or an unverified mod file (while hash enforcement is on)?
     */
    public static boolean isSessionFreePlay() {
        return isIdFreePlay() || isFileFreePlay();
    }

    /** The id half alone: an unapproved mod ID is installed and the relay's enforcement switch is on. */
    public static boolean isIdFreePlay() {
        return ApprovedModList.enforce() && !detected.isEmpty();
    }

    /** {@link #isIdFreePlay}, for a session started now: the title screen, where none has been scanned yet. */
    public static boolean nextSessionIdFreePlay() {
        return ApprovedModList.enforce() && !scan().isEmpty();
    }

    /** The file half alone: an unverified mod file is installed and hash enforcement is on. */
    public static boolean isFileFreePlay() {
        return ApprovedModList.enforceHashes() && !unverified.isEmpty();
    }

    /** Pure: the session's file findings plus the engine's tamper findings, sorted, each once. */
    static List<String> combine(List<String> files, List<String> tampered) {
        if (tampered.isEmpty()) return files;
        java.util.TreeSet<String> out = new java.util.TreeSet<>(files);
        out.addAll(tampered);
        return List.copyOf(out);
    }

    /**
     * The unverified mod files found at this session's boot, e.g. {@code "xray.jar (jei)"} — the
     * file name and the ids it claims, so the player sees WHICH jar to reinstall or remove.
     */
    public static List<String> unverified() {
        return unverified;
    }

    /**
     * The unapproved mods found at this session's boot, e.g. {@code "somemod v1.2.3"} — shown to
     * the player in the login notice so they can see exactly WHAT tripped Free Play. Empty when
     * clean. Non-empty while enforcement is off means nothing has been applied.
     */
    public static List<String> detected() {
        return detected;
    }

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        // Best-effort: refresh the relay overlay for next boot (async; current boot uses the cache).
        // On a dedicated server this is what starts the file scan (no-op without the engine).
        DtModVerifyBridge.scan(EXEMPT_IDS);
        ApprovedModListFetcher.ensureFetched();
        serverRunning = true;
        server = event.getServer();
        detected = scan();
        // Never a session late: give the relay's answer a moment to land before judging, so a mod
        // updated this launch is judged against what the relay knows now, not last launch's cache.
        ApprovedModListFetcher.awaitSettled(FETCH_WAIT_MS);
        // A re-check of flagged files (Unsupported Mods screen, or the last session's schedule) may
        // still be running: no world starts on a half-finished check.
        UnverifiedFileRecheck.awaitIdle(RECHECK_WAIT_MS);
        unverified = scanFiles();
        if (unverified.contains(PENDING)) {
            // A late scan is judged when it lands, relay answer or not — on the server thread.
            var s = server;
            DtModVerifyBridge.onScanDone(() -> {
                if (s != null) s.execute(() -> { rejudge(); UnverifiedFileRecheck.onSessionJudged(s); });
            });
        }
        if (!unverified.isEmpty()) {
            if (ApprovedModList.enforceHashes()) {
                LOGGER.warn("[DungeonTrain] Unverified mod file(s) installed — this session runs in Free Play: {}",
                    String.join(", ", unverified));
            } else {
                LOGGER.info("[DungeonTrain] Unverified mod file(s) installed, but the hash check is not "
                    + "enforcing — this session plays normally: {}", String.join(", ", unverified));
            }
        }
        // A file that read wrong at boot (flaky memory) is read again in a minute rather than
        // costing the player a restart — see UnverifiedFileRecheck.
        if (!unverified.contains(PENDING)) UnverifiedFileRecheck.onSessionJudged(server);
        if (detected.isEmpty()) return;
        if (ApprovedModList.enforce()) {
            LOGGER.warn("[DungeonTrain] Unapproved mod(s) installed — this session runs in Free Play: {}",
                String.join(", ", detected));
        } else {
            // The kill-switch line. Worth logging loudly enough to find in a player's log when they
            // ask why their run WOULD have been Free Play, without warning about a thing that has
            // not happened.
            LOGGER.info("[DungeonTrain] Unapproved mod(s) installed, but the approved-mod list is not "
                + "enforcing — this session plays normally: {}", String.join(", ", detected));
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        UnverifiedFileRecheck.onServerStopped();
        serverRunning = false;
        server = null;
        detected = List.of();
        unverified = List.of();
    }

    /**
     * Re-judge the running session's files against freshly-landed relay knowledge — the second
     * half of "never a session late": a verify answer that arrives after boot (slow relay, slow
     * scan) still clears a taint before, or even after, the player logs in. Also runs when a scan
     * that was still pending at boot completes. No-op without a server.
     */
    public static void rejudge() {
        if (!serverRunning) return;
        // Guests' reported mods are judged against the same lists.
        var live = server;
        if (live != null) live.execute(() -> ClientModIntegrity.rejudgeAll(live));
        List<String> before = unverified;
        List<String> after = scanFiles();
        if (!before.equals(after)) {
            unverified = after;
            LOGGER.info("[DungeonTrain] Mod files re-judged with fresh relay knowledge: {} -> {}",
                before.isEmpty() ? "clean" : before, after.isEmpty() ? "clean" : after);
            var s = server;
            if (s != null) s.execute(() -> updatePlayers(s, before, after));
        }
    }

    /**
     * On the server thread, after a re-judgement changed the file findings: bring every online
     * player's Free Play badge in line (it used to stay until they logged in again), and when the
     * files are now all verified and nothing else keeps the run in Free Play, say so once.
     */
    private static void updatePlayers(net.minecraft.server.MinecraftServer s, List<String> before, List<String> after) {
        boolean cleared = !before.isEmpty() && after.isEmpty() && ApprovedModList.enforceHashes();
        for (net.minecraft.server.level.ServerPlayer p : s.getPlayerList().getPlayers()) {
            RunIntegrity.reconcileFreePlayEffect(p);
            if (cleared && !RunIntegrity.isCheated(p)) {
                p.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                        "chat.dungeontrain.free_play.unverified_rechecked")
                    .withStyle(net.minecraft.ChatFormatting.GREEN));
                // A crash now is judged by the badge on disk (SaveFreePlayProbe#hadFreePlayBadge), and
                // the next autosave can be minutes away: save the player without it straight away.
                if (s.isSingleplayerOwner(p.getGameProfile())) games.brennan.dungeontrain.nap.NapWakeSave.now(p);
            }
        }
    }

    /**
     * The hash half of the boot scan: every installed file whose SHA-1 is not approved, every file
     * the engine should have hashed but did not, and any sign the engine is not DT's own. Fails
     * CLOSED while the engine is present: a scan still running after {@link #SCAN_WAIT_MS} reads as
     * {@link #PENDING} (and is re-judged when it lands), a judgement that throws as
     * {@link #UNCHECKABLE}. Without the engine nothing is hashed and the answer stays empty —
     * the id-only check decides, exactly as before the hash check existed.
     */
    static List<String> scanFiles() {
        if (!DtModVerifyBridge.isPresent()) return List.of();
        try {
            List<ModFileFingerprint> files = DtModVerifyBridge.current(SCAN_WAIT_MS);
            boolean done = DtModVerifyBridge.isDone();
            List<String> found = judgeFiles(done, files, expectedJarNames(), ApprovedModList.approvedHashes(),
                ApprovedModList.knownPackages());
            return combine(found, EngineIntegrity.tampered());
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not judge the installed mod files — treating them as "
                + "unverified: {}", t.toString());
            return List.of(UNCHECKABLE);
        }
    }

    /**
     * Pure: the file findings for one judgement. A scan not yet done is {@link #PENDING}, never
     * clean; a done scan is its unverified files plus every expected jar it did not hash.
     */
    static List<String> judgeFiles(boolean scanDone, List<ModFileFingerprint> files, Collection<String> expectedJarNames,
                                   Set<String> approvedSha1s, Map<String, Set<String>> knownPackages) {
        if (!scanDone) return List.of(PENDING);
        java.util.TreeSet<String> out = new java.util.TreeSet<>(unverifiedFrom(files, approvedSha1s, knownPackages));
        out.addAll(missingFrom(files, expectedJarNames));
        return List.copyOf(out);
    }

    /**
     * Pure: the expected jars the scan returned no fingerprint for — a jar the engine could not hash
     * is not a verified one. Names are compared by file name, the engine's {@code fileName}.
     */
    static List<String> missingFrom(List<ModFileFingerprint> scanned, Collection<String> expectedJarNames) {
        Set<String> seen = new java.util.HashSet<>();
        for (ModFileFingerprint f : scanned) seen.add(f.fileName());
        List<String> out = new ArrayList<>();
        for (String name : new java.util.TreeSet<>(expectedJarNames)) {
            if (!seen.contains(name)) out.add(name + " (could not hash)");
        }
        return List.copyOf(out);
    }

    /**
     * The plain {@code .jar} outermost files the engine must have fingerprinted: every loaded mod
     * file's outermost file, minus those carrying an exempt id (the engine skips those whole). The
     * mapping is the engine's own ({@link DtModVerifyBridge#outermostPath}) so that a mod a custom
     * locator opened from inside a library shell (Sodium's NeoForge build) counts as the shell here
     * exactly as the scan counts it — otherwise its nested jars would read as "could not hash".
     */
    static Set<String> expectedJarNames() {
        Map<java.nio.file.Path, Boolean> exempt = new LinkedHashMap<>();
        for (var info : ModList.get().getModFiles()) {
            java.nio.file.Path p = DtModVerifyBridge.outermostPath(info.getFile());
            boolean ex = info.getMods().stream().anyMatch(m -> EXEMPT_IDS.contains(ModIds.normalise(m.getModId())));
            exempt.merge(p, ex, Boolean::logicalOr);
        }
        return expectedFrom(exempt);
    }

    /** Pure: outermost path → carries an exempt id; the non-exempt plain-jar file names. */
    static Set<String> expectedFrom(Map<java.nio.file.Path, Boolean> outermostExempt) {
        Set<String> out = new java.util.TreeSet<>();
        outermostExempt.forEach((p, ex) -> {
            if (ex || p.getFileName() == null) return;
            String name = p.getFileName().toString();
            if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".jar") && !java.nio.file.Files.isDirectory(p)) out.add(name);
        });
        return out;
    }

    /**
     * Pure: which installed files are NOT on the approved-hash list, as display strings (sorted).
     * Only a file whose hash is known counts: a mod is whitelisted by its published files, so a
     * plausible or unknown jar (a hash nobody has placed yet) is unverified like a suspect one.
     * Package-visible for unit tests — no live scanner needed.
     */
    static List<String> unverifiedFrom(List<ModFileFingerprint> files, Set<String> approvedSha1s,
                                       Map<String, Set<String>> knownPackages) {
        List<String> found = new ArrayList<>();
        for (ModFileFingerprint f : files) {
            if (tierOf(f, approvedSha1s, knownPackages) != Tier.VERIFIED) found.add(f.display());
        }
        found.sort(String::compareTo);
        return List.copyOf(found);
    }

    /**
     * Which tier is this file in? The rule itself lives in the {@code dtmodverify} engine
     * ({@link DtModVerifyBridge#tierOf}); without it every file is {@link Tier#UNKNOWN}, never suspect.
     * <ul>
     *   <li>{@link Tier#VERIFIED} — its hash is approved.</li>
     *   <li>{@link Tier#PLAUSIBLE} — hash unknown, but every id it declares has known packages
     *       and the jar's packages intersect each id's — a fresh release or a GitHub build of a
     *       mod we approve. Unverified: no hash on record means it does not count.</li>
     *   <li>{@link Tier#UNKNOWN} — hash unknown and some declared id has no package knowledge at
     *       all. Unverified, and the relay queues it for the operator.</li>
     *   <li>{@link Tier#SUSPECT} — it declares no ids, or its packages share nothing with a
     *       declared id's known set: code that is not the mod it claims to be. Free Play.</li>
     * </ul>
     * A resource-only mod (no classes) is known as an empty set: a jar with classes claiming it
     * is suspect, one without is plausible. A file that changed on disk since launch
     * ({@link LaunchFileRecord}) is never verified by its hash, only plausible.
     */
    static Tier tierOf(ModFileFingerprint f, Set<String> approvedSha1s, Map<String, Set<String>> knownPackages) {
        Tier tier = DtModVerifyBridge.tierOf(f, approvedSha1s, knownPackages, EXEMPT_IDS);
        return tier == Tier.VERIFIED && LaunchFileRecord.isDistrusted(f.fileName()) ? Tier.PLAUSIBLE : tier;
    }

    /**
     * Live-state convenience for the client popup: the installed file declaring {@code modId}, if
     * that file is unverified right now; null when it is verified or the scan is not done.
     */
    public static ModFileFingerprint unverifiedFileOf(String modId) {
        ModFileFingerprint f = DtModVerifyBridge.fileOf(modId);
        return f != null && tierOf(f, ApprovedModList.approvedHashes(), ApprovedModList.knownPackages()) != Tier.VERIFIED
            ? f : null;
    }

    /** Essential's mod id. Its own updater replaces the store jar, so its files are verified by build. */
    public static final String ESSENTIAL_ID = "essential";

    /**
     * Is the installed Essential an unverified build right now? Essential's builds are approved from
     * its own update service as they come out (the relay records each new one), plus two older
     * builds approved by hand — so an unverified Essential is nearly always an old build, and the
     * fix is "update Essential", not the generic "reinstall from CurseForge or Modrinth". False
     * when Essential is not installed or the scan is not done.
     */
    public static boolean essentialOutdated() {
        return unverifiedFileOf(ESSENTIAL_ID) != null;
    }

    /** Pure: is {@code f} an Essential jar whose hash is not approved? Package-visible for tests. */
    static boolean isOutdatedEssential(ModFileFingerprint f, Set<String> approvedSha1s, Map<String, Set<String>> knownPackages) {
        return f != null && f.modIds().contains(ESSENTIAL_ID) && tierOf(f, approvedSha1s, knownPackages) != Tier.VERIFIED;
    }

    /**
     * Enumerate installed mods (id → version) and match against {@link ApprovedModList}. Wrapped so
     * a broken mod list can never take the game down at boot — a scan failure means "nothing
     * unapproved", matching the defensive posture of {@link CheatModIntegrity#scan}. That is also
     * the only sane direction: a scan that cannot see the mod list must not conclude that every mod
     * is unapproved.
     */
    static List<String> scan() {
        try {
            Map<String, String> installed = new LinkedHashMap<>();
            for (var info : ModList.get().getMods()) {
                installed.put(info.getModId(), info.getVersion().toString());
            }
            return unapprovedFrom(ApprovedModList.approved(), ApprovedModList.prefixes(),
                ApprovedModList.revoked(), CheatModList.effective(), installed);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not scan the mod list against the approved list — "
                + "assuming everything is approved: {}", t.toString());
            return List.of();
        }
    }

    /**
     * Pure: which installed mods are NOT approved, as {@code "<modId> v<version>"} display strings
     * (sorted for stable output). Package-visible for unit tests — no live {@link ModList} needed.
     *
     * @param approvedIds lowercase approved mod IDs (from {@link ApprovedModList#approved()})
     * @param prefixes    raw-ID prefixes that also count as approved
     * @param revokedIds  lowercase revoked IDs — never approved, whichever rule would have matched
     * @param cheatIds    the blacklist; those mods are reported by {@link CheatModIntegrity}
     *                    instead, so they are left out here rather than named twice
     * @param installed   installed mod ID → version
     */
    static List<String> unapprovedFrom(Set<String> approvedIds, List<String> prefixes,
                                       Set<String> revokedIds, Set<String> cheatIds,
                                       Map<String, String> installed) {
        List<String> found = new ArrayList<>();
        for (Map.Entry<String, String> e : installed.entrySet()) {
            if (!isUnsupported(e.getKey(), approvedIds, prefixes, revokedIds, cheatIds)) continue;
            found.add(e.getKey() + " v" + e.getValue());
        }
        found.sort(String::compareTo);
        return List.copyOf(found);
    }

    /**
     * Pure: is this installed mod one the Unsupported Mods screen should list — not approved (by id
     * or prefix, and not revoked) and NOT a known cheat mod, which keeps its own notice instead?
     */
    static boolean isUnsupported(String modId, Set<String> approvedIds, List<String> prefixes,
                                 Set<String> revokedIds, Set<String> cheatIds) {
        String id = ModIds.normalise(modId);
        if (id.isEmpty()) return false;
        if (cheatIds != null && cheatIds.contains(id)) return false;
        return !ApprovedModList.isApproved(id, approvedIds, prefixes, revokedIds);
    }

    /**
     * Live-state convenience for the client popup: is {@code modId} unsupported right now (judged
     * against baked ∪ cached/live relay approvals, minus revocations, minus the blacklist)?
     */
    public static boolean isUnsupported(String modId) {
        return isUnsupported(modId, ApprovedModList.approved(), ApprovedModList.prefixes(),
            ApprovedModList.revoked(), CheatModList.effective());
    }
}
