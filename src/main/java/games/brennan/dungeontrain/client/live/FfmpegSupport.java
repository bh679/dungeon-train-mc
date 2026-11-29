package games.brennan.dungeontrain.client.live;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.mixin.vista.VistaModClientAccessor;
import net.mehvahdjukaar.vista.VistaModClient;
import net.minecraft.Util;
import net.mehvahdjukaar.vista.client.web.ffmpeg.FFmpeg;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Vista's downloaded ffmpeg, as the Live Feed uses it. Vista fetches a static build per client the
 * first time its welcome screen is accepted, into its private {@code ffmpegFuture}, which DT reads
 * through {@link VistaModClientAccessor}: Vista 5.6.6 removed the public {@code getFFmpegFuture()}
 * and {@code getFFmpeg()}, and its replacement {@code awaitFFmpeg()} blocks. When that download
 * fails, or the player declined it, {@link FfmpegInstaller} fetches DT's own copy and hands it to
 * Vista. {@link State} tells the UI what to say while waiting. Any Vista call that no longer links
 * reads as {@link State#OFF}: the Live Feed stays off rather than crashing the client.
 */
public final class FfmpegSupport {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** An {@code -encoders} line for ffmpeg's own AAC encoder: flags starting with A (audio), then {@code aac}. */
    private static final Pattern AAC_ENCODER = Pattern.compile("(?m)^\\s*A\\S*\\s+aac\\s");
    private static final long PROBE_TIMEOUT_S = 5;
    @Nullable private static CompletableFuture<Boolean> aac;
    @Nullable private static volatile Boolean readrateCatchup;
    /** Whether {@code -thread_queue_size} works as an input option; null until {@link #probeAac} has asked. */
    @Nullable private static volatile Boolean inputQueue;
    /** How often {@link #logProgress} writes a line while the download runs. */
    static final long PROGRESS_LOG_MS = 15_000;
    /** The Vista future whose outcome is already being logged; Vista hands out one per launch. */
    @Nullable private static volatile CompletableFuture<FFmpeg> watched;
    private static volatile long watchedSinceMs;
    private static volatile long lastProgressLogMs;
    /**
     * Where Vista's future comes from; a test swaps it. Lambdas, not method references: a reference
     * links when this class initialises, so a missing Vista method would crash there, outside the guard.
     */
    static volatile Supplier<CompletableFuture<FFmpeg>> futureSource = () -> VistaModClientAccessor.dungeontrain$getFfmpegFuture();
    /** Vista's own download percentage; a test swaps it. */
    static volatile IntSupplier vistaProgressSource = () -> VistaModClient.getFFmpegDownloadProgress();
    /** Set once a Vista call fails to link, so the warning is written once and Vista is not asked again. */
    private static volatile boolean vistaUnlinked;
    private static volatile boolean progressUnlinked;

    public enum State {
        /** Vista has not been asked to fetch ffmpeg (its welcome screen was declined or not yet shown). */
        OFF,
        /** Vista, or DT's {@link FfmpegInstaller}, is downloading or verifying the binary. */
        DOWNLOADING,
        /** Vista tried and failed; no ffmpeg this session. */
        FAILED,
        READY
    }

    private FfmpegSupport() {}

    /** Vista's ffmpeg future, or null when it has none or this Vista no longer has the seam. Never blocks. */
    @Nullable
    static CompletableFuture<FFmpeg> vistaFuture() {
        if (vistaUnlinked) return null;
        try {
            return futureSource.get();
        } catch (LinkageError | AssertionError | RuntimeException e) {
            unlinked(e);
            return null;
        }
    }

    private static int vistaProgress() {
        if (progressUnlinked) return -1;
        try {
            return vistaProgressSource.getAsInt();
        } catch (LinkageError | AssertionError | RuntimeException e) {
            // Only the bars lose their percentage; the feed itself does not depend on it.
            progressUnlinked = true;
            LOGGER.warn("[DungeonTrain] this Vista version reports no ffmpeg download progress DT can read: {}", e.toString());
            return -1;
        }
    }

    private static void unlinked(Throwable e) {
        if (vistaUnlinked) return;
        vistaUnlinked = true;
        LOGGER.warn("[DungeonTrain] this Vista version's ffmpeg seam is not one DT knows; the Live Feed stays off: {}", e.toString());
    }

    /** Test hook: puts the Vista seams and the once-only flag back. */
    static void resetVistaSeams() {
        futureSource = () -> VistaModClientAccessor.dungeontrain$getFfmpegFuture();
        vistaProgressSource = () -> VistaModClient.getFFmpegDownloadProgress();
        vistaUnlinked = false;
        progressUnlinked = false;
    }

    public static State state() {
        CompletableFuture<FFmpeg> f = vistaFuture();
        if (FfmpegInstaller.running() && (f == null || f.isCompletedExceptionally())) return State.DOWNLOADING;
        if (f == null) return State.OFF;
        if (!f.isDone()) return State.DOWNLOADING;
        return f.isCompletedExceptionally() ? State.FAILED : State.READY;
    }

    @Nullable
    public static FFmpeg get() {
        if (state() != State.READY) return null;
        CompletableFuture<FFmpeg> f = vistaFuture();
        return f == null ? null : f.getNow(null);
    }

    /** Download percentage for the TV's bars: DT's own install while it runs, else Vista's; -1 when unknown. */
    public static int downloadProgress() {
        return FfmpegInstaller.running() ? FfmpegInstaller.progress() : vistaProgress();
    }

    /**
     * Logs how Vista's download ends, once per future, and starts DT's own copy when it fails: Vista's own log line is easy to miss, and a
     * download that never ends writes nothing at all. Any thread; safe to call every frame.
     */
    public static void watch() {
        CompletableFuture<FFmpeg> f = vistaFuture();
        if (f == null || f == watched) return;
        synchronized (FfmpegSupport.class) {
            if (f == watched) return;
            watched = f;
            watchedSinceMs = System.currentTimeMillis();
            lastProgressLogMs = watchedSinceMs;
        }
        if (f.isDone()) {
            // Settled before anyone asked: nothing to wait for, but a failure still gets DT's copy.
            if (f.isCompletedExceptionally()) FfmpegInstaller.afterVistaFailed();
            return;
        }
        long since = watchedSinceMs;
        f.whenComplete((ffmpeg, e) -> {
            long secs = (System.currentTimeMillis() - since) / 1000;
            if (e == null) {
                LOGGER.info("[DungeonTrain] Vista's ffmpeg is ready ({} s after the Live Feed first waited for it)", secs);
            } else {
                LOGGER.warn("[DungeonTrain] Vista's ffmpeg download failed after {} s: {}", secs, e.toString());
                FfmpegInstaller.afterVistaFailed();
            }
        });
    }

    /**
     * While DOWNLOADING: "waiting for Vista's ffmpeg: 42% (30 s)" every {@link #PROGRESS_LOG_MS},
     * so a stalled download shows as a flat percentage in the log rather than silence.
     */
    public static void logProgress(long nowMs) {
        if (state() != State.DOWNLOADING || nowMs - lastProgressLogMs < PROGRESS_LOG_MS) return;
        lastProgressLogMs = nowMs;
        int pct = downloadProgress();
        LOGGER.info("[DungeonTrain] waiting for Vista's ffmpeg: {} ({} s)",
            pct >= 0 ? pct + "%" : "no progress reported", (nowMs - watchedSinceMs) / 1000);
    }

    /** Resolves to Vista's ffmpeg once ready; fails if Vista's download failed or is off. */
    public static CompletableFuture<FFmpeg> whenReady() {
        CompletableFuture<FFmpeg> f = vistaFuture();
        if (f == null) return CompletableFuture.failedFuture(new IllegalStateException("vista ffmpeg off"));
        return f;
    }

    /**
     * Whether this ffmpeg can encode AAC (stream audio). Asked once per launch with
     * {@code ffmpeg -encoders}, on a pool thread once Vista's ffmpeg is ready — never on the render
     * thread. A failed, missing or slow answer counts as no. Any thread.
     */
    public static synchronized CompletableFuture<Boolean> aacEncoder() {
        CompletableFuture<Boolean> known = aac;
        if (known != null) return known;
        // Vista not asked yet: answer no for now, and ask again once it has been.
        if (vistaFuture() == null) return CompletableFuture.completedFuture(false);
        CompletableFuture<Boolean> probe = whenReady()
            .thenApplyAsync(FfmpegSupport::probeAac, Util.ioPool())
            .exceptionally(e -> false);
        aac = probe;
        return probe;
    }

    /**
     * Blocking: runs {@code ffmpeg -encoders} with stdout drained on its own thread, so a stuck
     * process is bounded by {@link #PROBE_TIMEOUT_S} rather than by its pipe closing.
     */
    private static boolean probeAac(FFmpeg ffmpeg) {
        inputQueue = probeInputQueue(ffmpeg);
        try {
            Process p = ffmpeg.runFFmpeg("-hide_banner", "-encoders");
            drain(p.getErrorStream(), "encoders-err");
            CompletableFuture<String> out = readAll(p.getInputStream(), "encoders-out");
            if (!p.waitFor(PROBE_TIMEOUT_S, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                LOGGER.warn("[DungeonTrain] ffmpeg -encoders took over {} s; stream audio off", PROBE_TIMEOUT_S);
                return false;
            }
            return listsAacEncoder(out.get(PROBE_TIMEOUT_S, TimeUnit.SECONDS));
        } catch (IOException | ExecutionException | TimeoutException e) {
            LOGGER.warn("[DungeonTrain] could not ask ffmpeg for its encoders: {}", e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    /**
     * Whether the encoders may give each input {@code -thread_queue_size}. FFmpeg up to 8 takes it as
     * an input option; FFmpeg 9 made it output-only, and an encoder given it on an input exits at once
     * (stream sound lost since gyan.dev's "latest release" became 9.1 on 2026-11-20). Known once the
     * AAC probe has run; false before then, or when the probe failed, which is safe on every version.
     */
    public static boolean inputQueueOption() {
        return Boolean.TRUE.equals(inputQueue);
    }

    /** Blocking: a tiny run with the option on an input; exit 0 means this ffmpeg accepts it. */
    private static boolean probeInputQueue(FFmpeg ffmpeg) {
        boolean ok = false;
        try {
            Process p = ffmpeg.runFFmpeg(inputQueueProbeArgs());
            drain(p.getErrorStream(), "queue-probe-err");
            drain(p.getInputStream(), "queue-probe-out");
            if (p.waitFor(PROBE_TIMEOUT_S, TimeUnit.SECONDS)) ok = p.exitValue() == 0; else p.destroyForcibly();
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] could not ask ffmpeg about -thread_queue_size: {}", e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        LOGGER.info("[DungeonTrain] ffmpeg {} -thread_queue_size on inputs", ok ? "accepts" : "rejects");
        return ok;
    }

    /** The probe's arguments: a twentieth of a second of silence, read with an input queue, thrown away. */
    static String[] inputQueueProbeArgs() {
        return new String[] {"-hide_banner", "-loglevel", "error", "-nostdin",
            "-thread_queue_size", "8", "-f", "lavfi", "-i", "anullsrc", "-t", "0.05", "-f", "null", "-"};
    }

    /** Reads a process stream to its end on a daemon thread. */
    private static CompletableFuture<String> readAll(InputStream in, String tag) {
        CompletableFuture<String> result = new CompletableFuture<>();
        Thread t = new Thread(() -> {
            try (in) {
                result.complete(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                result.completeExceptionally(e);
            }
        }, "dt-live-" + tag + "-read");
        t.setDaemon(true);
        t.start();
        return result;
    }

    /**
     * Whether this ffmpeg has {@code -readrate_catchup} (7.1+), which lets the Live Feed decoder pace
     * at real speed yet catch up after a stall. Vista prefers a system ffmpeg on PATH, which can be
     * older. Asked once per launch with {@code ffmpeg -h long}; a failed or slow answer counts as no.
     */
    public static boolean hasReadrateCatchup(FFmpeg ffmpeg) {
        Boolean known = readrateCatchup;
        if (known != null) return known;
        boolean found = false;
        try {
            Process p = ffmpeg.runFFmpeg("-hide_banner", "-h", "long");
            drain(p.getErrorStream(), "help-err");
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (p.waitFor(PROBE_TIMEOUT_S, TimeUnit.SECONDS)) found = listsReadrateCatchup(out); else p.destroyForcibly();
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] could not ask ffmpeg for its options: {}", e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        readrateCatchup = found;
        LOGGER.info("[DungeonTrain] live decoder: ffmpeg {} -readrate_catchup", found ? "has" : "lacks");
        return found;
    }

    /** True when {@code ffmpeg -h long} output lists the {@code -readrate_catchup} option. */
    static boolean listsReadrateCatchup(String helpOutput) {
        return helpOutput.contains("-readrate_catchup ");
    }

    /** True when {@code ffmpeg -encoders} output lists the native {@code aac} encoder. */
    static boolean listsAacEncoder(String encodersOutput) {
        return AAC_ENCODER.matcher(encodersOutput).find();
    }

    /** Drain a process stream to the log on a daemon thread — ffmpeg blocks on a full stderr pipe. */
    public static void drain(InputStream in, String tag) {
        drain(in, tag, line -> { });
    }

    /** {@link #drain(InputStream, String)}, handing each line to {@code onLine} as well (on the drain thread). */
    public static void drain(InputStream in, String tag, java.util.function.Consumer<String> onLine) {
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.isBlank()) continue;
                    LOGGER.debug("[DungeonTrain] {}: {}", tag, line);
                    onLine.accept(line);
                }
            } catch (IOException ignored) {
                // process ended
            }
        }, "dt-live-" + tag + "-drain");
        t.setDaemon(true);
        t.start();
    }
}
