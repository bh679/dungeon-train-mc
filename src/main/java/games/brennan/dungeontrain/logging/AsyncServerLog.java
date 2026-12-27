package games.brennan.dungeontrain.logging;

import com.mojang.logging.LogUtils;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AsyncAppender;
import org.apache.logging.log4j.core.config.AppenderControl;
import org.apache.logging.log4j.core.config.AppenderRef;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Takes Dungeon Train's INFO and DEBUG lines off the server thread while a world runs, and off the
 * render thread while the client runs.
 *
 * <p>FML's {@code log4j2.xml} writes and flushes every line on the thread that logged it, so a slow
 * disk stops the game at whichever line comes next: a 2026-12 sweep of player bug logs found three
 * players stalled there, for up to about five seconds. This puts log4j's own {@link AsyncAppender}
 * in front of the same outputs, for Dungeon Train's loggers only. The text, timestamp, level and
 * thread name are taken when the line is logged, so it reads the same in the file.</p>
 *
 * <p>No line is dropped: if {@value #QUEUE_CAPACITY} are already waiting, the caller waits, as it
 * always did before. {@link AsyncRouteAppender} decides what is queued. During a stall a warning can
 * land in the file above earlier queued lines; the timestamps give the real order.</p>
 *
 * <p>The render thread was added after a 2026-12 sweep found four players' clients stopped for about
 * a second at a time on the same writes ({@code LifeDisqualificationClient}, ride photos, the engine
 * sound). The same sweep showed installing this had been switching other mods' debug logging on: see
 * {@link #keepingLevels}.</p>
 */
public final class AsyncServerLog {

    /** Loggers covered, with everything below them. The second is the name mod entry points log under. */
    static final List<String> LOGGER_NAMES = List.of("games.brennan.dungeontrain", "DungeonTrain");
    /** About 31 s of lines at the busiest rate in player logs (260 a second); hours at a usual one. */
    static final int QUEUE_CAPACITY = 8192;
    /** How long JVM exit waits for queued lines to reach the disk. */
    private static final long EXIT_FLUSH_MS = 5_000L;

    private static final String QUEUE_NAME = "DungeonTrainAsync";
    private static final String ROUTE_NAME = "DungeonTrainRoute";

    private static AsyncServerLog installed;
    private static boolean installAttempted;
    /** Asked for before or after install, so the order of the two starts does not matter. */
    private static boolean serverWanted;
    private static boolean clientWanted;

    private final AsyncAppender queue;
    private final AsyncRouteAppender route;

    private AsyncServerLog(AsyncAppender queue, AsyncRouteAppender route) {
        this.queue = queue;
        this.route = route;
    }

    /** Queue server-thread lines from now on, installing on first use. If that fails, logging stays as it was. */
    public static synchronized void start() {
        serverWanted = true;
        apply();
    }

    /** Write the server thread's lines directly again. Lines already queued still land. */
    public static synchronized void stop() {
        serverWanted = false;
        apply();
    }

    /** Queue render-thread lines from now on, installing on first use. If that fails, logging stays as it was. */
    public static synchronized void startClient() {
        clientWanted = true;
        apply();
    }

    /** Write the render thread's lines directly again. Lines already queued still land. */
    public static synchronized void stopClient() {
        clientWanted = false;
        apply();
    }

    private static void apply() {
        if (!installAttempted && (serverWanted || clientWanted)) {
            installAttempted = true;
            installed = installOrNull();
        }
        if (installed == null) return;
        installed.setQueueing(serverWanted);
        installed.setClientQueueing(clientWanted);
    }

    private static AsyncServerLog installOrNull() {
        try {
            // Not the log4j-core backend (shouldn't happen under Minecraft): nothing to do.
            if (!(LogManager.getContext(false) instanceof LoggerContext ctx)) return null;
            AsyncServerLog log = install(ctx, LOGGER_NAMES, QUEUE_CAPACITY);
            // FML turns log4j's own shutdown hook off, and the queue's thread is a daemon.
            Runtime.getRuntime().addShutdownHook(
                    new Thread(() -> log.close(EXIT_FLUSH_MS), "DT-Log-Flush"));
            return log;
        } catch (RuntimeException | LinkageError e) {
            LogUtils.getLogger().warn(
                    "[DungeonTrain] Could not move server log lines off the server thread; "
                            + "they stay synchronous.", e);
            return null;
        }
    }

    /** Puts the queue in front of the root logger's outputs for {@code loggerNames}. Starts with queueing off. */
    static AsyncServerLog install(LoggerContext ctx, List<String> loggerNames, int capacity) {
        Configuration config = ctx.getConfiguration();
        LoggerConfig root = config.getRootLogger();
        Map<String, Appender> unnamed = new HashMap<>(root.getAppenders());
        List<AppenderRef> refs = new ArrayList<>();
        List<AppenderControl> queued = new ArrayList<>();
        for (AppenderRef ref : root.getAppenderRefs()) {
            Appender output = unnamed.remove(ref.getRef());
            if (output == null) continue;
            refs.add(ref);
            queued.add(new AppenderControl(output, ref.getLevel(), ref.getFilter()));
        }
        // Attached in code by another mod: log4j does not expose its level, so it gets every line.
        List<AppenderControl> directOnly = unnamed.values().stream()
                .map(output -> new AppenderControl(output, null, null)).toList();
        if (refs.isEmpty()) throw new IllegalStateException("the root logger has no configured outputs");

        AsyncAppender queue = AsyncAppender.newBuilder()
                .setName(QUEUE_NAME)
                .setConfiguration(config)
                .setAppenderRefs(refs.toArray(AppenderRef[]::new))
                .setBufferSize(capacity)
                .setBlocking(true)
                .setShutdownTimeout(EXIT_FLUSH_MS)
                .build();
        queue.start();
        AsyncRouteAppender route = new AsyncRouteAppender(ROUTE_NAME, queue, queued, directOnly);
        route.start();
        config.addAppender(queue);
        config.addAppender(route);

        for (String name : loggerNames) attach(config, name, route);
        keepingLevels(ctx, loggerNames, ctx::updateLoggers);
        return new AsyncServerLog(queue, route);
    }

    /**
     * Runs {@code update} (log4j's {@code updateLoggers}), then puts back every other mod's logger
     * level it changed.
     *
     * <p>{@code updateLoggers} resets each logger to the level in the configuration, discarding one
     * set in code with {@code Logger.setLevel}. JourneyMap caps its logger at INFO that way; without
     * this, installing the queue turned its DEBUG lines on, each flushed to {@code journeymap.log} on
     * the render thread: 106 client freezes in one slow-disk player's 2026-12 reports. Our own
     * loggers are left alone, since picking up the new configuration is the point for them.</p>
     */
    static void keepingLevels(LoggerContext ctx, List<String> ownNames, Runnable update) {
        Map<Logger, Level> before = new HashMap<>();
        for (Logger logger : ctx.getLoggers()) {
            if (!isOwn(logger.getName(), ownNames)) before.put(logger, logger.getLevel());
        }
        update.run();
        before.forEach((logger, level) -> {
            if (logger.getLevel() != level) logger.setLevel(level);
        });
    }

    private static boolean isOwn(String loggerName, List<String> ownNames) {
        return ownNames.stream().anyMatch(own -> loggerName.equals(own) || loggerName.startsWith(own + "."));
    }

    private static void attach(Configuration config, String name, AsyncRouteAppender route) {
        LoggerConfig existing = config.getLoggerConfig(name);
        if (name.equals(existing.getName())) {
            existing.addAppender(route, null, null);
            existing.setAdditive(false);
            return;
        }
        // A null level inherits the parent's, and children such as the capped jitter logger keep theirs.
        LoggerConfig created = new LoggerConfig(name, null, false);
        created.addAppender(route, null, null);
        config.addLogger(name, created);
    }

    void setQueueing(boolean on) {
        route.setQueueing(on);
    }

    void setClientQueueing(boolean on) {
        route.setClientQueueing(on);
    }

    /** Stop queueing and wait up to {@code timeoutMs} for what is queued to be written. */
    void close(long timeoutMs) {
        route.setQueueing(false);
        route.setClientQueueing(false);
        queue.stop(timeoutMs, TimeUnit.MILLISECONDS);
    }
}
