package games.brennan.dungeontrain.client.perf;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perf.ServerLoadSampler;
import games.brennan.dungeontrain.util.PauseEvidence;
import games.brennan.dungeontrain.util.RollingDumpWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.slf4j.Logger;

import java.time.Instant;
import java.util.Map;

/**
 * Freeze forensics for the client: the render-thread twin of
 * {@link games.brennan.dungeontrain.event.ServerStallWatchdog}. A daemon thread checks four times a
 * second when the last frame started and, once no frame has started for {@link #STALL_LOG_MS}, logs
 * the render thread's live stack (and the sound thread's) to {@code latest.log}.
 *
 * <p>Exists because a Lag report of 29 Oct 2026 ("lagged when I threw a trident") held a single
 * 13,129 ms frame with the server ticking normally throughout: the client hung, and nothing in either
 * log said where. The server has had a watchdog for that since #1335; the client had none.</p>
 *
 * <h2>What is a freeze</h2>
 * <p>Simpler than the server's question. The render loop keeps drawing frames in the pause menu, in
 * every screen and on loading screens, so a frame that has not started for {@link #STALL_LOG_MS} is a hang
 * whatever the player is doing — there is no idle state to filter out. The one thing that looks like a
 * hang and may not be is macOS holding the main thread in {@code glfwPollEvents} while the window is
 * dragged or resized. That is labelled ({@code osEventLoop=true}), not skipped: a driver hang sits in
 * the same frames.</p>
 *
 * <h2>The sound thread</h2>
 * <p>Every dump also carries the top of the {@code Sound engine} thread's stack. The 29 Oct freeze was
 * followed at once by the train engine loop being re-created, which only happens when the sound
 * manager has dropped it, so the sound system is the first suspect — and a render thread waiting on
 * the sound executor shows only the wait, not what the sound thread is doing.</p>
 *
 * <h2>Getting the log home</h2>
 * <p>When a dumped freeze ends, {@link LagReportPrompt} may offer in chat (only after a freeze of {@link #PROMPT_MIN_FREEZE_MS} or more) to send the log to the
 * developer.</p>
 *
 * <h2>Recent builds only</h2>
 * <p>Nothing is dumped unless {@link LagReportVersionGate} confirms this build is within 20 minor
 * versions of the newest release. Once the update feed says it is older, the sampler thread ends
 * for the session.</p>
 *
 * <h2>Budget</h2>
 * <p>The same rules as the server's, for the same reason (the 512 KB log tail a bug report attaches):
 * a freeze from {@link #LONG_STALL_MS} is always dumped; a shorter one at most once per
 * {@link #SHORT_DUMP_COOLDOWN_MS} (only in-world dumps start that cooldown: a join's loading-screen
 * freezes would otherwise hide the first in-world minute) and {@link #MAX_SHORT_DUMPS} times per
 * rolling hour; a freeze that persists is re-dumped every {@link #REDUMP_COOLDOWN_MS}. See {@link #mayDump}.</p>
 *
 * <h2>Freeze or pause</h2>
 * <p>As on the server, every freeze line carries {@code watchdogLateMs=} and {@code gcMs=}
 * ({@link PauseEvidence}): lateness near the freeze's length means the whole process stopped, not
 * only the render thread. A wake {@link PauseEvidence#PAUSE_LOG_MS} late is logged by itself as
 * "process paused", and a freeze the budget held back leaves one line when it ends.</p>
 *
 * <p>Cost: one volatile write per frame, and a sampler that sleeps 250 ms between reads of it. Stacks
 * are taken only inside a freeze already {@link #STALL_LOG_MS} old. Never interrupts, never touches game state.
 * Runs in release builds — player reports are the point.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ClientStallWatchdog {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * A frame that has not started for this long gets its first stack dump. Sampled every 250 ms,
     * so freezes from about 1 s are reliably caught (it was 2 s until a Lag report of 24 Nov 2026
     * held one unexplained 1,105 ms frame).
     */
    static final long STALL_LOG_MS = 750;
    /**
     * The chat lag prompt is only offered after a freeze this long: dumping 1 s freezes is for
     * the log, and must not ask players about every hitch.
     */
    static final long PROMPT_MIN_FREEZE_MS = 2_000;
    /** A freeze this long is always dumped; shorter ones share {@link #SHORT_DUMP_COOLDOWN_MS}. */
    static final long LONG_STALL_MS = 5_000;
    /** At most one short-freeze dump this often, so a hitchy session cannot fill the log tail. */
    static final long SHORT_DUMP_COOLDOWN_MS = 60_000;
    /** At most this many short-freeze dumps in any rolling hour ({@link RollingDumpWindow}); long freezes are not counted or capped. */
    static final int MAX_SHORT_DUMPS = 10;
    /** At most this many "process paused" lines in any rolling hour. */
    static final int MAX_PAUSE_LINES = 20;
    /** At most this many one-line notes for freezes the dump budget held back, in any rolling hour. */
    static final int MAX_SKIPPED_LINES = 60;
    /** {@code lastShortDumpAt} before the first short dump. */
    static final long NEVER = -1;
    /** Repeat dumps at most this often while the same freeze persists. */
    private static final long REDUMP_COOLDOWN_MS = 10_000;
    private static final long SAMPLE_INTERVAL_MS = 250;

    /** Vanilla's {@code SoundEngineExecutor} thread name. */
    private static final String SOUND_THREAD_NAME = "Sound engine";
    /** Frames kept from the sound thread — enough to see what it is doing, not the whole loop. */
    private static final int SOUND_FRAMES = 25;

    /** GLFW's binding class and the event-pump method macOS blocks in during a window drag. */
    private static final String GLFW_CLASS = "org.lwjgl.glfw.GLFW";
    private static final String POLL_EVENTS = "PollEvents";
    /** How far from the top the event pump may sit and still be what the thread is blocked in. */
    private static final int OS_SCAN_DEPTH = 6;

    /** {@code System.nanoTime()} at the start of the last frame; 0 before the first. */
    private static volatile long lastFrameNanos;
    private static Thread renderThread;

    private ClientStallWatchdog() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onFrame(RenderFrameEvent.Pre event) {
        lastFrameNanos = System.nanoTime();
        if (renderThread == null) start(Thread.currentThread());
    }

    private static void start(Thread render) {
        renderThread = render;
        Thread sampler = new Thread(() -> sampleLoop(render), "DT-Client-Stall-Watchdog");
        sampler.setDaemon(true);
        sampler.start();
    }

    private static void sampleLoop(Thread render) {
        long frozenFrame = 0;      // lastFrameNanos of the frame the current report is about; 0 = none
        long frozenSince = 0;      // wall clock the reported freeze began
        boolean frozenInWorld = false;
        long lastProbeAt = 0;
        long lastShortDumpAt = NEVER;
        RollingDumpWindow shortDumps = new RollingDumpWindow(MAX_SHORT_DUMPS);
        // Whether the whole process stopped or only the render thread: see PauseEvidence.
        PauseEvidence evidence = new PauseEvidence(ServerLoadSampler::gcPauseMillisTotal);
        RollingDumpWindow pauseLines = new RollingDumpWindow(MAX_PAUSE_LINES);
        RollingDumpWindow skippedLines = new RollingDumpWindow(MAX_SKIPPED_LINES);
        long lastFrameSeen = 0;    // the frame the evidence episode is about
        long skippedFrame = 0;     // a freeze the dump budget held back; 0 = none
        try {
            while (render.isAlive()) {
                long sleepStart = System.nanoTime();
                Thread.sleep(SAMPLE_INTERVAL_MS);
                long late = evidence.onWake((System.nanoTime() - sleepStart) / 1_000_000L, SAMPLE_INTERVAL_MS);
                long frame = lastFrameNanos;
                long now = System.currentTimeMillis();
                long stalled = (System.nanoTime() - frame) / 1_000_000L;
                if (late >= PauseEvidence.PAUSE_LOG_MS && pauseLines.countWithin(now) < MAX_PAUSE_LINES) {
                    pauseLines.record(now);
                    LOGGER.warn("[DT-ClientStallWatchdog] process paused ~{} ms: the watchdog thread woke that late, so every thread stopped, not only the render thread (gc {} ms in that time)",
                        late, evidence.lastWakeGcMs());
                }
                if (skippedFrame != 0 && frame != skippedFrame) {
                    if (frozenFrame != skippedFrame && skippedLines.countWithin(now) < MAX_SKIPPED_LINES) {
                        skippedLines.record(now);
                        LOGGER.warn("[DT-ClientStallWatchdog] render thread froze ~{} ms, no stack dump (dump budget spent){}",
                            (frame - skippedFrame) / 1_000_000L, evidence.suffix());
                    }
                    skippedFrame = 0;
                }
                if (frozenFrame != 0 && frame != frozenFrame) {
                    // Both stamps are frame starts, so this is the frozen frame's length to the frame.
                    long freezeMs = (frame - frozenFrame) / 1_000_000L;
                    LOGGER.warn("[DT-ClientStallWatchdog] render thread recovered after ~{} ms freeze{}", freezeMs, evidence.suffix());
                    if (shouldPrompt(freezeMs)) {
                        LagReportPrompt.onFreezeRecovered(freezeMs, frozenSince, frozenInWorld);
                    }
                    frozenFrame = 0;
                    lastProbeAt = 0;
                }
                if (frame != lastFrameSeen) {
                    lastFrameSeen = frame;
                    evidence.startEpisode();
                }
                if (now - lastProbeAt < REDUMP_COOLDOWN_MS) continue;
                if (!LagReportVersionGate.enabled()) {
                    if (LagReportVersionGate.ruledOut()) {
                        LOGGER.info("[DT-ClientStallWatchdog] this build is over {} minor versions behind the latest release; lag detection is off this session",
                            LagReportVersionGate.MAX_MINORS_BEHIND);
                        return;
                    }
                    // Not known to be recent yet (feed pending or offline): no dump, no prompt.
                    frozenFrame = 0;
                    continue;
                }
                if (!mayDump(stalled, lastShortDumpAt, shortDumps.countWithin(now), now)) {
                    // Held back by the budget: it still leaves one line when it ends.
                    if (stalled >= STALL_LOG_MS && frame != 0) skippedFrame = frame;
                    continue;
                }

                StackTraceElement[] stack = render.getStackTrace();
                // The frame may have started between reading the clock and taking the stack.
                if (lastFrameNanos != frame) continue;
                boolean inWorld = dump(render, stack, stalled, evidence.suffix());
                lastProbeAt = now;
                if (frozenFrame != frame) {
                    frozenSince = now - stalled;
                    frozenInWorld = inWorld;
                }
                frozenFrame = frame;
                if (stalled < LONG_STALL_MS) {
                    // Loading-screen freezes are routine on every join; letting them start the
                    // cooldown would leave the first in-world minute, and its lag prompt, undumped.
                    if (inWorld) lastShortDumpAt = now;
                    shortDumps.record(now);
                    if (shortDumps.countWithin(now) == MAX_SHORT_DUMPS) {
                        LOGGER.warn("[DT-ClientStallWatchdog] {} short-freeze dumps written in the last hour; freezes under {} ms are not dumped until {}",
                            MAX_SHORT_DUMPS, LONG_STALL_MS, Instant.ofEpochMilli(shortDumps.reopensAt(now)));
                    }
                }
            }
        } catch (InterruptedException ignored) {
            // JVM shutting down — exit quietly
        }
    }

    /**
     * Whether a freeze this long may be dumped now: never under {@link #STALL_LOG_MS}, always from
     * {@link #LONG_STALL_MS}, and in between only once per {@link #SHORT_DUMP_COOLDOWN_MS} and while
     * fewer than {@link #MAX_SHORT_DUMPS} short dumps were written in the last hour ({@code lastShortDumpAt} is
     * when the last one was written, or {@link #NEVER}). Package-private and pure, unit-tested.
     */
    static boolean mayDump(long stalledMs, long lastShortDumpAt, int shortDumps, long now) {
        if (stalledMs < STALL_LOG_MS) return false;
        if (stalledMs >= LONG_STALL_MS) return true;
        if (shortDumps >= MAX_SHORT_DUMPS) return false;
        return lastShortDumpAt == NEVER || now - lastShortDumpAt >= SHORT_DUMP_COOLDOWN_MS;
    }

    /** Whether a recovered freeze this long may offer the chat lag prompt. Pure, unit-tested. */
    static boolean shouldPrompt(long freezeMs) {
        return freezeMs >= PROMPT_MIN_FREEZE_MS;
    }

    /**
     * True when the thread is blocked in GLFW's event pump — where macOS parks the main thread while
     * the window is dragged or resized. Only the top {@link #OS_SCAN_DEPTH} frames count: deeper down
     * the pump is just the caller of whatever is really blocking. Package-private, Minecraft-free,
     * unit-tested.
     */
    static boolean isOsEventLoop(StackTraceElement[] stack) {
        if (stack == null) return false;
        int depth = Math.min(stack.length, OS_SCAN_DEPTH);
        for (int i = 0; i < depth; i++) {
            StackTraceElement frame = stack[i];
            if (GLFW_CLASS.equals(frame.getClassName()) && frame.getMethodName().contains(POLL_EVENTS)) {
                return true;
            }
        }
        return false;
    }

    /** Logs the dump; returns whether a world was loaded (the label's {@code inWorld}). */
    private static boolean dump(Thread render, StackTraceElement[] stack, long stalledMs, String evidence) {
        Minecraft mc = Minecraft.getInstance();
        // Racy reads from another thread, for the label only: the render thread is stuck, so these
        // are not changing under us, and a stale value costs nothing but a slightly wrong label.
        Screen screen = mc.screen;
        boolean inWorld = mc.level != null;
        StringBuilder sb = new StringBuilder(4096);
        sb.append("[DT-ClientStallWatchdog] render thread frozen for ~").append(stalledMs)
            .append(" ms").append(evidence).append(" — state=").append(render.getState())
            .append(", inWorld=").append(inWorld)
            .append(", screen=").append(screen == null ? "none" : screen.getClass().getSimpleName())
            .append(", osEventLoop=").append(isOsEventLoop(stack))
            .append(", stack:");
        for (StackTraceElement frame : stack) {
            sb.append("\n    at ").append(frame);
        }
        appendSoundThread(sb);
        LOGGER.warn(sb.toString());
        return inWorld;
    }

    private static void appendSoundThread(StringBuilder sb) {
        for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
            Thread thread = entry.getKey();
            if (!SOUND_THREAD_NAME.equals(thread.getName())) continue;
            StackTraceElement[] stack = entry.getValue();
            sb.append("\n  \"").append(SOUND_THREAD_NAME).append("\" state=").append(thread.getState());
            int depth = Math.min(stack.length, SOUND_FRAMES);
            for (int i = 0; i < depth; i++) {
                sb.append("\n    at ").append(stack[i]);
            }
            if (stack.length > depth) sb.append("\n    ... ").append(stack.length - depth).append(" more");
            return;
        }
        sb.append("\n  (no \"").append(SOUND_THREAD_NAME).append("\" thread)");
    }
}
