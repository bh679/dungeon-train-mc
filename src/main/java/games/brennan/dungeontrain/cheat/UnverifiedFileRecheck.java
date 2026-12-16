package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.DtModVerifyBridge;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Reads unverified mod files again during the session, so a bad read no longer needs a restart.
 *
 * <p><b>Why.</b> Each jar is hashed once at launch. On a machine with flaky memory that one read can
 * come back wrong (same size as the published file, different SHA-1), and the session ran as Free
 * Play until the player restarted, though the file on disk was fine. Zantek2's BetterEnd, Dec 2026:
 * 8 such reports on the relay, the bigger the jar the likelier.</p>
 *
 * <p><b>What.</b> A minute after the session is judged, every unverified file the engine rates
 * {@link UnapprovedModIntegrity.Tier#PLAUSIBLE} (its code is the approved mod it claims, only the
 * hash is unknown) is read again past the file cache ({@link DtModVerifyBridge#rehash}), then
 * {@link UnapprovedModIntegrity#rejudge} clears Free Play if the fresh hash is approved. A second
 * round follows five minutes later if something is still unverified. Suspect files are never
 * re-read, and a re-read never approves anything: the fresh hash meets the same approved list.</p>
 *
 * <p><b>Same file only.</b> The fresh hash must speak for the code that is running, so only a file unchanged
 * since launch is read, and it is looked at again after the read ({@link LaunchFileRecord}). A mod file
 * replaced while the game runs needs a restart.</p>
 *
 * <p><b>One runner, three triggers.</b> The Unsupported Mods screen checks as soon as it opens and on
 * its Check again button; the session schedule above checks in game. All go through
 * {@link #checkNow}, which keeps a single check in flight (a second call joins it), and server start
 * waits for it ({@link #awaitIdle}), so no world starts on a half-finished check.</p>
 */
public final class UnverifiedFileRecheck {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Delay before the first re-read, from the end of the boot judgement. */
    static final long FIRST_DELAY_MS = 60_000;
    /** Delay before the second re-read, from the end of the first. */
    static final long SECOND_DELAY_MS = 300_000;
    /** Automatic in-game re-read rounds per session (the screen and its button come on top). */
    static final int MAX_ROUNDS = 2;
    /** Most bytes one round reads; the smallest candidates first. */
    static final long MAX_ROUND_BYTES = 1L << 30;

    /** Bumped at every server stop: a re-check scheduled for an earlier session does nothing. */
    private static final AtomicInteger SESSION = new AtomicInteger();
    private static volatile int rounds;
    /** The check running now, or null. Joined by any caller who asks while it runs. */
    private static volatile CompletableFuture<List<ModFileFingerprint>> inFlight;

    private UnverifiedFileRecheck() {}

    /** The session's files have been judged: schedule the first re-read if any are worth one. */
    public static void onSessionJudged(MinecraftServer server) {
        if (server == null || rounds > 0) return;
        schedule(server, FIRST_DELAY_MS, SESSION.get());
    }

    /** The server stopped: forget its schedule. */
    public static void onServerStopped() {
        SESSION.incrementAndGet();
        rounds = 0;
    }

    private static void schedule(MinecraftServer server, long delayMs, int session) {
        List<String> names = candidates();
        if (names.isEmpty()) return;
        rounds++;
        LOGGER.info("[DungeonTrain] Reading {} unverified mod file(s) again in {} s: {}",
            names.size(), delayMs / 1000, String.join(", ", names));
        CompletableFuture.delayedExecutor(delayMs, TimeUnit.MILLISECONDS).execute(() -> {
            if (SESSION.get() != session) return;
            checkNow().thenAccept(files -> server.execute(() -> {
                if (SESSION.get() == session && rounds < MAX_ROUNDS) schedule(server, SECOND_DELAY_MS, session);
            }));
        });
    }

    /**
     * Read the current candidates again now (or join the check already running). On completion the
     * session is re-judged and the relay told; completes with the fresh fingerprint list, or empty when
     * there was nothing to read or no engine. Never completes exceptionally. Any thread.
     */
    public static synchronized CompletableFuture<List<ModFileFingerprint>> checkNow() {
        CompletableFuture<List<ModFileFingerprint>> running = inFlight;
        if (running != null && !running.isDone()) return running;
        List<String> names = candidates();
        if (names.isEmpty()) return CompletableFuture.completedFuture(List.of());
        LOGGER.info("[DungeonTrain] Checking {} unverified mod file(s) again: {}", names.size(), String.join(", ", names));
        CompletableFuture<List<ModFileFingerprint>> f = DtModVerifyBridge.rehash(names)
            .handle((files, err) -> files == null ? List.<ModFileFingerprint>of() : files)
            .thenApply(files -> {
                if (!files.isEmpty()) {
                    List<ModFileFingerprint> trusted = LaunchFileRecord.settle(names, files);
                    UnapprovedModIntegrity.rejudge();
                    ApprovedModListFetcher.reverify(trusted);
                }
                return files;
            });
        inFlight = f;
        return f;
    }

    /** Is a check running right now? */
    public static boolean isChecking() {
        CompletableFuture<List<ModFileFingerprint>> f = inFlight;
        return f != null && !f.isDone();
    }

    /** Wait up to {@code maxMs} for a running check to finish. Never throws. */
    public static void awaitIdle(long maxMs) {
        CompletableFuture<List<ModFileFingerprint>> f = inFlight;
        if (f == null || f.isDone()) return;
        try {
            f.get(maxMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Mod file re-check still running after {} ms; judging without it", maxMs);
        }
    }

    /** Would {@code fileName} be read again by a check right now? (The screen starts one only if so.) */
    public static boolean isCandidate(String fileName) {
        return fileName != null && candidates().contains(fileName);
    }

    /** The file names worth reading again right now; empty while hashes are not enforced or not known. */
    static List<String> candidates() {
        if (!ApprovedModList.enforceHashes() || !DtModVerifyBridge.isPresent() || !DtModVerifyBridge.isDone()) {
            return List.of();
        }
        var approved = ApprovedModList.approvedHashes();
        var packages = ApprovedModList.knownPackages();
        // The disk is asked last, and only about the few files that are plausible.
        List<ModFileFingerprint> plausible = DtModVerifyBridge.current(0).stream()
            .filter(f -> UnapprovedModIntegrity.tierOf(f, approved, packages) == UnapprovedModIntegrity.Tier.PLAUSIBLE)
            .filter(LaunchFileRecord::unchanged).toList();
        return pick(plausible, f -> UnapprovedModIntegrity.Tier.PLAUSIBLE, MAX_ROUND_BYTES);
    }

    /**
     * Pure: the plausible files (code matches an approved mod, hash unknown), smallest first until
     * {@code maxBytes}, as file names sorted. Verified, unknown and suspect files are left alone.
     */
    static List<String> pick(List<ModFileFingerprint> files, Function<ModFileFingerprint, UnapprovedModIntegrity.Tier> tier,
                             long maxBytes) {
        List<ModFileFingerprint> plausible = new ArrayList<>();
        for (ModFileFingerprint f : files) {
            if (tier.apply(f) == UnapprovedModIntegrity.Tier.PLAUSIBLE) plausible.add(f);
        }
        plausible.sort(Comparator.comparingLong(ModFileFingerprint::size).thenComparing(ModFileFingerprint::fileName));
        List<String> out = new ArrayList<>();
        long total = 0;
        for (ModFileFingerprint f : plausible) {
            if (total + f.size() > maxBytes) break;
            total += f.size();
            out.add(f.fileName());
        }
        out.sort(String::compareTo);
        return List.copyOf(out);
    }
}
