package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link ServerStallWatchdog#isIdleBetweenTicks} — the test that decides whether a
 * stopped tick counter is a freeze worth dumping or a player in the pause menu.
 *
 * <p>Pure-logic coverage with no Minecraft types, in the bootstrap-free style of
 * {@link NearestPickerTest}: the subject is a {@code StackTraceElement[]}, so the fixtures are the
 * <b>real</b> stacks the rule was drawn around rather than invented ones — the idle stack from the
 * player log of 09 Sep 2026 (which produced 64 false stall warnings in an hour) and the fluid-cascade
 * chunk load from issue #1335, which is a genuine stall and must keep being reported.</p>
 *
 * <p>Frames carry only the class and method names because that is all the rule reads. Note the
 * {@code TRANSFORMER/minecraft@1.21.1/} prefix seen in a log line is the module banner
 * {@code StackTraceElement.toString()} prints, not part of {@code getClassName()} — the fixtures use
 * the plain binary names the rule is matched against.</p>
 */
final class ServerStallWatchdogTest {

    private static final String SERVER = "net.minecraft.server.MinecraftServer";

    /** A frame with just the two fields the rule reads. */
    private static StackTraceElement frame(String className, String methodName) {
        return new StackTraceElement(className, methodName, "Source.java", 1);
    }

    /**
     * The 194-second "stall" from the player log, verbatim and in order: an integrated server parked
     * in the pause menu with ModernFix's wrappers interleaved.
     */
    private static StackTraceElement[] pausedStack() {
        return new StackTraceElement[] {
            frame("jdk.internal.misc.Unsafe", "park"),
            frame("java.util.concurrent.locks.LockSupport", "parkNanos"),
            frame(SERVER, "wrapOperation$zpa000$modernfix$waitLongerForTasks"),
            frame(SERVER, "waitForTasks"),
            frame("net.minecraft.util.thread.BlockableEventLoop", "managedBlock"),
            frame(SERVER, "managedBlock"),
            frame(SERVER, "mixinextras$bridge$managedBlock$271"),
            frame(SERVER, "wrapOperation$zpa000$modernfix$managedBlock"),
            frame(SERVER, "waitUntilNextTick"),
            frame(SERVER, "runServer"),
            frame(SERVER, "lambda$spin$2"),
            frame("java.lang.Thread", "run"),
        };
    }

    /**
     * The stall recorded in issue #1335: a fluid spread on the server thread dragging in a
     * synchronous chunk load through Sable's physics pipeline. Parks, and goes through
     * {@code managedBlock} — the two things a looser rule would have keyed on — but never through
     * the tick loop's wait, because the work is inside {@code tickServer}.
     */
    private static StackTraceElement[] chunkLoadStallStack() {
        return new StackTraceElement[] {
            frame("jdk.internal.misc.Unsafe", "park"),
            frame("java.util.concurrent.locks.LockSupport", "parkNanos"),
            frame("net.minecraft.util.thread.BlockableEventLoop", "managedBlock"),
            frame("net.minecraft.server.level.ServerChunkCache", "getChunk"),
            frame("net.minecraft.world.level.Level", "getChunk"),
            frame("dev.ryanhcode.sable.physics.LevelAccelerator", "grabChunkFast"),
            frame("dev.ryanhcode.sable.physics.LevelAccelerator", "getBlockState"),
            frame("dev.ryanhcode.sable.physics.VoxelNeighborhoodState", "getState"),
            frame("dev.ryanhcode.sable.physics.RapierPhysicsPipeline", "handleBlockChange"),
            frame("dev.ryanhcode.sable.SableCommonEvents", "handleBlockChange"),
            frame("net.minecraft.world.level.Level", "setBlock"),
            frame("net.minecraft.world.level.material.FlowingFluid", "spread"),
            frame("net.minecraft.server.level.ServerLevel", "tickFluid"),
            frame("net.minecraft.server.level.ServerLevel", "tick"),
            frame(SERVER, "tickChildren"),
            frame(SERVER, "tickServer"),
            frame(SERVER, "runServer"),
            frame("java.lang.Thread", "run"),
        };
    }

    @Test
    @DisplayName("the pause-menu stack from the player log reads as idle, not a stall")
    void pausedStack_isIdle() {
        assertTrue(ServerStallWatchdog.isIdleBetweenTicks(pausedStack()));
    }

    /**
     * The 225-second "stall" from the player log of 19 Sep 2026: the integrated server in its own
     * pause loop, which never passes through {@code waitUntilNextTick}.
     */
    private static StackTraceElement[] integratedPausedStack() {
        return new StackTraceElement[] {
            frame("java.util.Collections$UnmodifiableCollection$1", "<init>"),
            frame("java.util.Collections$UnmodifiableCollection", "iterator"),
            frame("net.minecraft.client.server.IntegratedServer", "tickPaused"),
            frame("net.minecraft.client.server.IntegratedServer", "tickServer"),
            frame(SERVER, "runServer"),
            frame(SERVER, "lambda$spin$2"),
            frame("java.lang.Thread", "run"),
        };
    }

    @Test
    @DisplayName("the integrated server's tickPaused loop reads as idle, not a stall")
    void integratedPausedStack_isIdle() {
        assertTrue(ServerStallWatchdog.isIdleBetweenTicks(integratedPausedStack()));
    }

    @Test
    @DisplayName("the #1335 chunk-load stall is still a stall — it parks and managed-blocks too")
    void chunkLoadStall_isNotIdle() {
        assertFalse(ServerStallWatchdog.isIdleBetweenTicks(chunkLoadStallStack()));
    }

    @Test
    @DisplayName("a mixin that swallows waitForTasks still leaves waitUntilNextTick to match")
    void idleSurvivesAMissingFrame() {
        List<StackTraceElement> frames = new ArrayList<>(List.of(pausedStack()));
        frames.removeIf(f -> f.getMethodName().contains("ForTasks"));
        assertTrue(ServerStallWatchdog.isIdleBetweenTicks(
            frames.toArray(new StackTraceElement[0])));
    }

    @Test
    @DisplayName("a wait frame buried under real work is not idle — the depth cap holds")
    void waitFramePastTheDepthCap_isNotIdle() {
        List<StackTraceElement> frames = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            frames.add(frame("games.brennan.dungeontrain.train.TrainCarriageAppender", "tick" + i));
        }
        frames.add(frame(SERVER, "waitUntilNextTick"));
        frames.add(frame("java.lang.Thread", "run"));
        assertFalse(ServerStallWatchdog.isIdleBetweenTicks(
            frames.toArray(new StackTraceElement[0])));
    }

    @Test
    @DisplayName("a null or empty stack is not idle — nothing to prove it")
    void nullAndEmptyAreNotIdle() {
        assertFalse(ServerStallWatchdog.isIdleBetweenTicks(null));
        assertFalse(ServerStallWatchdog.isIdleBetweenTicks(new StackTraceElement[0]));
    }

    /**
     * One of the 53 dumps from a player log of October 2026: the paused integrated server spinning
     * through {@code runServer}'s bookkeeping. The tick counter stands still, the thread is neither
     * parked in {@code waitUntilNextTick} nor in {@code tickPaused}, and no tick work is on the stack.
     */
    private static StackTraceElement[] integratedPauseBookkeepingStack() {
        return new StackTraceElement[] {
            frame("net.minecraft.Util", "getNanos"),
            frame(SERVER, "logFullTickTime"),
            frame(SERVER, "finishMeasuringTaskExecutionTime"),
            frame(SERVER, "wrapOperation$zpa000$modernfix$preventTicks"),
            frame(SERVER, "runServer"),
            frame(SERVER, "lambda$spin$2"),
            frame("java.lang.Thread", "run"),
        };
    }

    @Test
    @DisplayName("the paused server's bookkeeping spin is not idle by the old rule, so the positive test must catch it")
    void pauseBookkeeping_isNotInsideTick() {
        assertFalse(ServerStallWatchdog.isIdleBetweenTicks(integratedPauseBookkeepingStack()));
        assertFalse(ServerStallWatchdog.isInsideTick(integratedPauseBookkeepingStack()));
    }

    @Test
    @DisplayName("the other pause shapes carry no tick work either")
    void pauseStacks_areNotInsideTick() {
        assertFalse(ServerStallWatchdog.isInsideTick(pausedStack()));
        assertFalse(ServerStallWatchdog.isInsideTick(integratedPausedStack()));
        assertFalse(ServerStallWatchdog.isInsideTick(null));
        assertFalse(ServerStallWatchdog.isInsideTick(new StackTraceElement[0]));
    }

    @Test
    @DisplayName("a stall inside tickChildren is tick work")
    void chunkLoadStall_isInsideTick() {
        assertTrue(ServerStallWatchdog.isInsideTick(chunkLoadStallStack()));
    }

    @Test
    @DisplayName("a queued task run between ticks (doRunTask) is tick work")
    void queuedTask_isInsideTick() {
        StackTraceElement[] stack = {
            frame("org.apache.logging.log4j.core.appender.rolling.RollingRandomAccessFileManager", "flush"),
            frame("net.minecraft.server.MinecraftServer", "lambda$saveEverything$0"),
            frame("net.minecraft.util.thread.BlockableEventLoop", "doRunTask"),
            frame(SERVER, "pollTaskInternal"),
            frame(SERVER, "waitUntilNextTick"),
            frame(SERVER, "runServer"),
        };
        assertTrue(ServerStallWatchdog.isInsideTick(stack));
    }

    /**
     * The two "stalls" of 10 s and 16 s from a player log of 16 Dec 2026, both taken while a book was
     * open: a paused server running queued chunk work looks exactly like a stalled one.
     */
    private static StackTraceElement[] pausedChunkWorkStack(StackTraceElement... top) {
        List<StackTraceElement> frames = new ArrayList<>(List.of(top));
        frames.addAll(List.of(
            frame("net.minecraft.world.level.chunk.LevelChunk", "postProcessGeneration"),
            frame("net.minecraft.server.level.ChunkMap", "lambda$prepareTickingChunk$27"),
            frame("net.minecraft.server.level.ChunkResult$Success", "ifSuccess"),
            frame("net.minecraft.server.level.ChunkMap", "lambda$prepareTickingChunk$28"),
            frame("java.util.concurrent.CompletableFuture$UniApply", "tryFire"),
            frame("java.util.concurrent.CompletableFuture$Completion", "run"),
            frame("net.minecraft.util.thread.BlockableEventLoop", "doRunTask"),
            frame("net.minecraft.server.level.ServerChunkCache$MainThreadExecutor", "pollTask"),
            frame(SERVER, "pollTaskInternal"),
            frame(SERVER, "waitUntilNextTick"),
            frame(SERVER, "runServer")));
        return frames.toArray(new StackTraceElement[0]);
    }

    @Test
    @DisplayName("chunk work in a pause passes both stack tests, so only the loop count can tell it apart")
    void pausedChunkWork_needsTheLoopCount() {
        StackTraceElement[] spread = pausedChunkWorkStack(
            frame("net.minecraft.world.level.chunk.PalettedContainer", "get"),
            frame("dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline", "handleBlockChange"),
            frame("net.minecraft.world.level.Level", "setBlock"),
            frame("net.minecraft.world.level.material.FlowingFluid", "spreadTo"),
            frame("net.minecraft.world.level.material.FluidState", "tick"));
        StackTraceElement[] shapes = pausedChunkWorkStack(
            frame("net.minecraft.world.level.chunk.PalettedContainer", "get"),
            frame("net.minecraft.world.level.Level", "getBlockState"),
            frame("net.minecraft.world.level.block.Block", "updateFromNeighbourShapes"));
        for (StackTraceElement[] stack : List.of(spread, shapes)) {
            assertFalse(ServerStallWatchdog.isIdleBetweenTicks(stack));
            assertTrue(ServerStallWatchdog.isInsideTick(stack));
        }
        StallClock clock = new StallClock(0);
        clock.restart(446, 100, 0);
        assertTrue(clock.movedOn(446, 101, true));
    }

    @Test
    @DisplayName("a mixin-wrapped tickServer frame still counts as tick work")
    void wrappedTickFrame_isInsideTick() {
        StackTraceElement[] stack = {
            frame("dev.ryanhcode.sable.physics.PhysicsChunkTicketManager", "inhabitChunk"),
            frame(SERVER, "wrapOperation$abc000$somemod$tickServer"),
            frame(SERVER, "runServer"),
        };
        assertTrue(ServerStallWatchdog.isInsideTick(stack));
    }

    private static final String CHUNK_CACHE = "net.minecraft.server.level.ServerChunkCache";

    /**
     * The 22-second stall from the player log of 28 Sep 2026: the server thread, between ticks,
     * running a chunk load that some other thread asked for ({@code lambda$getChunk$0} is vanilla's
     * marshal of an off-thread {@code getChunk}), nested twice.
     */
    private static StackTraceElement[] offThreadChunkLoadStack() {
        return new StackTraceElement[] {
            frame("jdk.internal.misc.Unsafe", "park"),
            frame("net.minecraft.util.thread.BlockableEventLoop", "waitForTasks"),
            frame("net.minecraft.util.thread.BlockableEventLoop", "managedBlock"),
            frame(CHUNK_CACHE + "$MainThreadExecutor", "managedBlock"),
            frame(CHUNK_CACHE, "getChunk"),
            frame(CHUNK_CACHE, "lambda$getChunk$0"),
            frame("net.minecraft.util.thread.BlockableEventLoop", "doRunTask"),
            frame(CHUNK_CACHE, "pollTask"),
            frame(SERVER, "pollTaskInternal"),
            frame("net.minecraft.util.thread.BlockableEventLoop", "managedBlock"),
            frame(SERVER, "waitUntilNextTick"),
            frame(SERVER, "runServer"),
            frame("java.lang.Thread", "run"),
        };
    }

    @Test
    @DisplayName("the marshal frame marks the server thread as servicing an off-thread chunk load")
    void offThreadLoad_isRecognised() {
        assertTrue(ServerStallWatchdog.isOffThreadChunkLoad(offThreadChunkLoadStack()));
    }

    @Test
    @DisplayName("an off-thread chunk load serviced between ticks is tick work")
    void offThreadLoad_isInsideTick() {
        assertTrue(ServerStallWatchdog.isInsideTick(offThreadChunkLoadStack()));
    }

    @Test
    @DisplayName("a DT-side synchronous chunk load has no marshal frame and is not an off-thread load")
    void ownChunkLoad_isNotOffThread() {
        assertFalse(ServerStallWatchdog.isOffThreadChunkLoad(chunkLoadStallStack()));
        assertFalse(ServerStallWatchdog.isOffThreadChunkLoad(pausedStack()));
        assertFalse(ServerStallWatchdog.isOffThreadChunkLoad(null));
    }

    @Test
    @DisplayName("a mixin-wrapped marshal frame still matches")
    void wrappedMarshalFrame_isRecognised() {
        StackTraceElement[] stack = {
            frame(CHUNK_CACHE, "wrapOperation$abc000$somemod$lambda$getChunk$0"),
            frame(SERVER, "runServer"),
        };
        assertTrue(ServerStallWatchdog.isOffThreadChunkLoad(stack));
    }

    @Test
    @DisplayName("a worker blocked in ServerChunkCache.getChunk is a requester; an idle worker is not")
    void requesterClassification() {
        StackTraceElement[] requester = {
            frame("java.util.concurrent.CompletableFuture", "join"),
            frame(CHUNK_CACHE, "getChunk"),
            frame("net.minecraft.world.level.Level", "getChunk"),
            frame("com.example.othermod.Worker", "run"),
        };
        StackTraceElement[] idleWorker = {
            frame("jdk.internal.misc.Unsafe", "park"),
            frame("java.util.concurrent.ForkJoinPool", "awaitWork"),
        };
        assertTrue(ServerStallWatchdog.isChunkRequester(requester));
        assertFalse(ServerStallWatchdog.isChunkRequester(idleWorker));
        assertFalse(ServerStallWatchdog.isChunkRequester(null));
    }

    // ---- mayDump: the short-stall budget ----

    private static final long T = 1_000_000L;

    @Test
    @DisplayName("Under the first-dump threshold nothing is dumped")
    void underThreshold_isNotDumped() {
        assertFalse(ServerStallWatchdog.mayDump(ServerStallWatchdog.STALL_LOG_MS - 1, ServerStallWatchdog.NEVER, 0, T));
    }

    @Test
    @DisplayName("The first short stall is dumped")
    void firstShortStall_isDumped() {
        assertTrue(ServerStallWatchdog.mayDump(ServerStallWatchdog.STALL_LOG_MS, ServerStallWatchdog.NEVER, 0, T));
    }

    @Test
    @DisplayName("A second short stall inside the budget is held back, and allowed once it has passed")
    void shortStallInsideBudget_isSuppressed() {
        long last = T - ServerStallWatchdog.SHORT_DUMP_COOLDOWN_MS + 1;
        assertFalse(ServerStallWatchdog.mayDump(2_600, last, 1, T));
        assertTrue(ServerStallWatchdog.mayDump(2_600, T - ServerStallWatchdog.SHORT_DUMP_COOLDOWN_MS, 1, T));
    }

    @Test
    @DisplayName("A long stall is dumped even inside the short-stall budget")
    void longStall_ignoresBudget() {
        assertTrue(ServerStallWatchdog.mayDump(ServerStallWatchdog.LONG_STALL_MS, T - 1, 1, T));
    }

    @Test
    @DisplayName("Short stalls stop being dumped at the hourly cap; the last one under it still is")
    void shortStalls_stopAtHourlyCap() {
        int cap = ServerStallWatchdog.MAX_SHORT_DUMPS;
        assertTrue(ServerStallWatchdog.mayDump(2_600, ServerStallWatchdog.NEVER, cap - 1, T));
        assertFalse(ServerStallWatchdog.mayDump(2_600, ServerStallWatchdog.NEVER, cap, T));
    }

    @Test
    @DisplayName("A long stall is dumped even after the hourly cap is used up")
    void longStall_ignoresHourlyCap() {
        assertTrue(ServerStallWatchdog.mayDump(ServerStallWatchdog.LONG_STALL_MS, ServerStallWatchdog.NEVER,
            ServerStallWatchdog.MAX_SHORT_DUMPS, T));
    }

    @Test
    @DisplayName("topFrame: the innermost frame that is not the JDK's")
    void topFrame_skipsJdkFrames() {
        StackTraceElement[] stack = {
            new StackTraceElement("sun.nio.ch.FileDispatcherImpl", "force0", "FileDispatcherImpl.java", -2),
            new StackTraceElement("java.nio.channels.FileChannel", "force", "FileChannel.java", 1),
            new StackTraceElement("dev.ryanhcode.sable.sublevel.storage.SubLevelStorageFile", "close", "SubLevelStorageFile.java", 80),
            new StackTraceElement("net.minecraft.server.MinecraftServer", "tickServer", "MinecraftServer.java", 900),
        };
        assertEquals("SubLevelStorageFile.close", ServerStallWatchdog.topFrame(stack));
    }

    @Test
    @DisplayName("topFrame: an all-JDK or empty stack still answers")
    void topFrame_fallbacks() {
        StackTraceElement[] jdkOnly = {new StackTraceElement("java.lang.Thread", "sleep", "Thread.java", 1)};
        assertEquals("Thread.sleep", ServerStallWatchdog.topFrame(jdkOnly));
        assertEquals("unknown", ServerStallWatchdog.topFrame(new StackTraceElement[0]));
        assertEquals("unknown", ServerStallWatchdog.topFrame(null));
    }
}
