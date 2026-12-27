package games.brennan.dungeontrain.logging;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.appender.AsyncAppender;
import org.apache.logging.log4j.core.config.AppenderControl;
import org.apache.logging.log4j.core.config.Property;

import java.util.List;

/**
 * Sends each Dungeon Train log line either to a queue or straight to the files, decided once per line.
 *
 * <p>Only what can freeze the game without being urgent is queued: INFO and below, from the server
 * thread while {@link #setQueueing} is on, and from the render thread while
 * {@link #setClientQueueing} is on. Everything else is written on the calling thread as before:
 * warnings and errors, and lines from other threads (the stall and shutdown watchdogs among them), so
 * what a crash is diagnosed from never waits in memory.</p>
 */
final class AsyncRouteAppender extends AbstractAppender {

    /** Vanilla's name for the server thread, integrated and dedicated alike. */
    static final String SERVER_THREAD_NAME = "Server thread";
    /** Vanilla's name for the client's main thread: it renders, ticks the client and handles packets. */
    static final String RENDER_THREAD_NAME = "Render thread";

    private final AsyncAppender queue;
    /** The outputs the queue writes to, with the same levels and filters. */
    private final List<AppenderControl> queuedOutputs;
    /** Outputs attached in code, which the queue cannot look up by name: always written directly. */
    private final List<AppenderControl> directOnlyOutputs;
    private volatile boolean queueing;
    private volatile boolean clientQueueing;

    AsyncRouteAppender(String name, AsyncAppender queue, List<AppenderControl> queuedOutputs,
                       List<AppenderControl> directOnlyOutputs) {
        super(name, null, null, true, Property.EMPTY_ARRAY);
        this.queue = queue;
        this.queuedOutputs = List.copyOf(queuedOutputs);
        this.directOnlyOutputs = List.copyOf(directOnlyOutputs);
    }

    /** Queue the server thread's lines. */
    void setQueueing(boolean on) {
        queueing = on;
    }

    /** Queue the render thread's lines. */
    void setClientQueueing(boolean on) {
        clientQueueing = on;
    }

    @Override
    public void append(LogEvent event) {
        directOnlyOutputs.forEach(output -> output.callAppender(event));
        if (!shouldQueue(event) || !enqueue(event)) {
            queuedOutputs.forEach(output -> output.callAppender(event));
        }
    }

    private boolean shouldQueue(LogEvent event) {
        if (event.getLevel().isMoreSpecificThan(Level.WARN)) return false;
        String thread = event.getThreadName();
        return (queueing && SERVER_THREAD_NAME.equals(thread))
                || (clientQueueing && RENDER_THREAD_NAME.equals(thread));
    }

    /**
     * The queue builds the line's text here, on the calling thread, so arguments may be live game
     * objects. False when the queue was stopped under us (JVM exit), so the line goes out directly.
     */
    private boolean enqueue(LogEvent event) {
        try {
            queue.append(event);
            return true;
        } catch (IllegalStateException stopped) {
            return false;
        }
    }
}
