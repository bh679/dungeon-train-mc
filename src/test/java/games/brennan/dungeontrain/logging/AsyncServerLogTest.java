package games.brennan.dungeontrain.logging;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.ConfigurationSource;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.config.xml.XmlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link AsyncServerLog} in a private log4j context, with outputs that can be stuck like a slow disk. */
@Timeout(20)
final class AsyncServerLogTest {

    private static final String SERVER = AsyncRouteAppender.SERVER_THREAD_NAME;
    private static final String RENDER = AsyncRouteAppender.RENDER_THREAD_NAME;
    private static final String DT = "games.brennan.dungeontrain.train.CarriagePlacer";
    private static final String JITTER = "games.brennan.dungeontrain.jitter";
    private static final long FLUSH_MS = 10_000L;
    /** The two file outputs, at the levels FML's log4j2.xml gives them. */
    private static final String ROOT_XML = """
            <Configuration status="warn" shutdownHook="disable">
              <Loggers>
                <Root level="all">
                  <AppenderRef ref="File" level="info"/>
                  <AppenderRef ref="DebugFile" level="debug"/>
                </Root>
              </Loggers>
            </Configuration>
            """;

    private record Line(String text, Level level, String thread, long millis) {}

    /** Records lines. The queue's thread waits on {@code disk}; direct writers do not, so tests can tell them apart. */
    private static final class Output extends AbstractAppender {
        final List<Line> lines = new CopyOnWriteArrayList<>();
        private final CountDownLatch disk;

        Output(String name, CountDownLatch disk) {
            super(name, null, null, true, Property.EMPTY_ARRAY);
            this.disk = disk;
            start();
        }

        @Override
        public void append(LogEvent event) {
            if (Thread.currentThread().getName().contains("AsyncAppender")) awaitDisk();
            lines.add(new Line(event.getMessage().getFormattedMessage(), event.getLevel(),
                    event.getThreadName(), event.getTimeMillis()));
        }

        private void awaitDisk() {
            try {
                disk.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        List<String> texts() {
            return lines.stream().map(Line::text).toList();
        }
    }

    private final CountDownLatch disk = new CountDownLatch(1);
    private final Output file = new Output("File", disk);
    private final Output debugFile = new Output("DebugFile", disk);
    private LoggerContext ctx;

    @BeforeEach
    void setUp() throws IOException {
        ctx = new LoggerContext("async-server-log-test");
        InputStream xml = new ByteArrayInputStream(ROOT_XML.getBytes(StandardCharsets.UTF_8));
        ctx.start(new XmlConfiguration(ctx, new ConfigurationSource(xml)) {
            @Override
            protected void doConfigure() {
                addAppender(file);
                addAppender(debugFile);
                super.doConfigure();
            }
        });
    }

    @AfterEach
    void tearDown() {
        disk.countDown();
        ctx.stop();
    }

    private AsyncServerLog installQueueing(int capacity) {
        AsyncServerLog log = AsyncServerLog.install(ctx, AsyncServerLog.LOGGER_NAMES, capacity);
        log.setQueueing(true);
        return log;
    }

    /** What {@code Configurator.setLevel} does, which only reaches the JVM-wide context, not this one. */
    private void capAtInfo(String name) {
        ctx.getConfiguration().addLogger(name, new LoggerConfig(name, Level.INFO, true));
        ctx.updateLoggers();
    }

    private static void runOn(String threadName, Runnable body) throws InterruptedException {
        Thread thread = startOn(threadName, body);
        thread.join();
    }

    private static Thread startOn(String threadName, Runnable body) {
        Thread thread = new Thread(body, threadName);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    @Test
    @DisplayName("a stuck disk does not hold the server thread, and every line lands in order once it recovers")
    void stuckDiskDoesNotBlockCaller() throws InterruptedException {
        AsyncServerLog log = installQueueing(AsyncServerLog.QUEUE_CAPACITY);
        Logger logger = ctx.getLogger(DT);
        // Returns only because logging does not wait: the disk is stuck until countDown below.
        runOn(SERVER, () -> IntStream.range(0, 1000).forEach(i -> logger.info("line {}", i)));
        assertTrue(file.lines.isEmpty());

        disk.countDown();
        log.close(FLUSH_MS);
        List<String> expected = IntStream.range(0, 1000).mapToObj(i -> "line " + i).toList();
        assertEquals(expected, file.texts());
        assertEquals(expected, debugFile.texts());
    }

    @Test
    @DisplayName("text, time and thread are the caller's, whatever changes before the write")
    void capturesValuesTimeAndThread() throws InterruptedException {
        AsyncServerLog log = installQueueing(16);
        Logger logger = ctx.getLogger(DT);
        List<String> live = new ArrayList<>(List.of("before"));
        runOn(SERVER, () -> logger.info("tags={}", live));
        long logged = System.currentTimeMillis();
        live.add("after");
        Thread.sleep(50);

        disk.countDown();
        log.close(FLUSH_MS);
        Line line = file.lines.getFirst();
        assertEquals("tags=[before]", line.text());
        assertEquals(SERVER, line.thread());
        assertTrue(line.millis() <= logged, "stamped when logged, not when written");
    }

    @Test
    @DisplayName("INFO reaches both files once, DEBUG only the debug file")
    void keepsLevelRouting() throws InterruptedException {
        AsyncServerLog log = installQueueing(16);
        runOn(SERVER, () -> {
            ctx.getLogger(DT).info("info");
            ctx.getLogger(DT).debug("debug");
            ctx.getLogger("DungeonTrain").info("entry point");
        });
        disk.countDown();
        log.close(FLUSH_MS);
        assertEquals(List.of("info", "entry point"), file.texts());
        assertEquals(List.of("info", "debug", "entry point"), debugFile.texts());
    }

    @Test
    @DisplayName("warnings, other threads and other mods are written directly, even with the disk queue stuck")
    void urgentLinesStaySynchronous() throws InterruptedException {
        installQueueing(16);
        runOn(SERVER, () -> {
            ctx.getLogger(DT).info("queued");
            ctx.getLogger(DT).warn("warn");
            ctx.getLogger(DT).error("error");
            ctx.getLogger("other.mod.Thing").info("other mod");
        });
        runOn("DT-Shutdown-Watchdog", () -> ctx.getLogger(DT).info("watchdog"));
        assertEquals(List.of("warn", "error", "other mod", "watchdog"), file.texts());
    }

    @Test
    @DisplayName("with queueing off, server-thread lines are written directly")
    void offMeansDirect() throws InterruptedException {
        AsyncServerLog log = installQueueing(16);
        log.setQueueing(false);
        runOn(SERVER, () -> ctx.getLogger(DT).info("stopping"));
        assertEquals(List.of("stopping"), file.texts());
    }

    @Test
    @DisplayName("lines logged after the exit flush still land")
    void linesAfterCloseAreDirect() throws InterruptedException {
        AsyncServerLog log = installQueueing(16);
        disk.countDown();
        log.close(FLUSH_MS);
        log.setQueueing(true);
        runOn(SERVER, () -> ctx.getLogger(DT).info("late"));
        assertEquals(List.of("late"), file.texts());
    }

    @Test
    @DisplayName("a full queue makes the caller wait instead of losing lines")
    void fullQueueLosesNothing() throws InterruptedException {
        AsyncServerLog log = installQueueing(4);
        Logger logger = ctx.getLogger(DT);
        Thread server = startOn(SERVER, () -> IntStream.range(0, 50).forEach(i -> logger.info("{}", i)));
        server.join(200);
        assertTrue(server.isAlive(), "more lines than the queue holds: the caller waits");

        disk.countDown();
        server.join();
        log.close(FLUSH_MS);
        assertEquals(IntStream.range(0, 50).mapToObj(Integer::toString).toList(), file.texts());
    }

    @Test
    @DisplayName("the jitter cap holds and its lines are queued, whichever is set up first")
    void jitterCapSurvives() throws InterruptedException {
        capAtInfo(JITTER);
        AsyncServerLog log = installQueueing(16);
        runOn(SERVER, () -> {
            ctx.getLogger(JITTER).debug("capped");
            ctx.getLogger(JITTER).info("before install");
        });
        capAtInfo(JITTER + ".late");
        runOn(SERVER, () -> {
            ctx.getLogger(JITTER + ".late").debug("capped too");
            ctx.getLogger(JITTER + ".late").info("after install");
        });
        assertTrue(file.lines.isEmpty(), "queued, not written directly");
        disk.countDown();
        log.close(FLUSH_MS);
        assertEquals(List.of("before install", "after install"), debugFile.texts());
    }

    @Test
    @DisplayName("an output another mod attached in code still gets every line once")
    void keepsOutputsAttachedInCode() throws InterruptedException {
        Output extra = new Output("OtherMod", disk);
        ctx.getConfiguration().getRootLogger().addAppender(extra, null, null);
        installQueueing(16);
        runOn(SERVER, () -> ctx.getLogger(DT).info("seen"));
        assertEquals(List.of("seen"), extra.texts());
        assertFalse(file.texts().contains("seen"), "the file output is still behind the queue");
    }

    @Test
    @DisplayName("a stuck disk does not hold the render thread once the client is queueing; warnings stay direct")
    void renderThreadQueuedWhenClientOn() throws InterruptedException {
        AsyncServerLog log = AsyncServerLog.install(ctx, AsyncServerLog.LOGGER_NAMES, 16);
        log.setClientQueueing(true);
        runOn(RENDER, () -> {
            ctx.getLogger(DT).info("render info");
            ctx.getLogger(DT).warn("render warn");
        });
        runOn(SERVER, () -> ctx.getLogger(DT).info("server, no world running"));
        assertEquals(List.of("render warn", "server, no world running"), file.texts());

        disk.countDown();
        log.close(FLUSH_MS);
        assertTrue(file.texts().contains("render info"));
        assertEquals(RENDER, file.lines.getLast().thread());
    }

    @Test
    @DisplayName("the server's switch alone leaves render-thread lines direct, and the client's can be turned off")
    void renderThreadDirectWhenClientOff() throws InterruptedException {
        AsyncServerLog log = installQueueing(16);
        runOn(RENDER, () -> ctx.getLogger(DT).info("loading"));
        log.setClientQueueing(true);
        log.setClientQueueing(false);
        runOn(RENDER, () -> ctx.getLogger(DT).info("shutting down"));
        assertEquals(List.of("loading", "shutting down"), file.texts());
    }

    @Test
    @DisplayName("installing keeps a level another mod set on its logger in code")
    void keepsOtherModsLevels() {
        Logger other = ctx.getLogger("journeymap");
        other.setLevel(Level.INFO);
        assertFalse(other.isDebugEnabled());
        Logger ours = ctx.getLogger(DT);
        ours.setLevel(Level.ERROR);

        AsyncServerLog.install(ctx, AsyncServerLog.LOGGER_NAMES, 16);
        assertFalse(other.isDebugEnabled(), "still capped at INFO");
        assertTrue(other.isInfoEnabled());
        assertTrue(ours.isDebugEnabled(), "our own loggers take the new configuration");
    }
}
