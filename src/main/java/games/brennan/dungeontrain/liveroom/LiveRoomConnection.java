package games.brennan.dungeontrain.liveroom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.SecureRandom;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One world's link to the live room relay: a worker thread that does all the talking, and a queue
 * of results that the server thread empties with {@link #drain} once a tick.
 *
 * <p>The server thread never waits on this: {@link #lookup} and everything on the lookup and session
 * return at once, and a failure of any kind is logged and leaves the room a normal one. Only
 * {@link #close}, at server stop, waits, and for one second at most.</p>
 */
public final class LiveRoomConnection implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(LiveRoomConnection.class);

    /** How often the worker looks at its timers. */
    private static final long TICK_MS = 10;
    /** Past this many results waiting, poses are dropped (a newer one always follows). Events never are. */
    static final int MAX_WAITING_RESULTS = 2_048;
    /** Results handled per server tick, so a burst cannot make one tick long. */
    static final int RESULTS_PER_DRAIN = 512;
    private static final long CLOSE_WAIT_MS = 1_000;

    private final ScheduledExecutorService worker;
    private final LiveRoomLink link;
    private final ConcurrentLinkedQueue<Runnable> results = new ConcurrentLinkedQueue<>();
    private final AtomicInteger waiting = new AtomicInteger();
    private volatile boolean closed;

    /** A link over UDP, on the real clock. */
    public LiveRoomConnection(LiveRoomRelayAddress relay) {
        this(relay, new UdpLiveRoomTransport());
    }

    public LiveRoomConnection(LiveRoomRelayAddress relay, LiveRoomTransport transport) {
        this.worker = Executors.newSingleThreadScheduledExecutor(work -> {
            Thread thread = new Thread(work, "DungeonTrain-LiveRoom");
            thread.setDaemon(true);
            return thread;
        });
        SecureRandom random = new SecureRandom();
        this.link = new LiveRoomLink(transport, relay.host(), relay.port(), () -> System.nanoTime() / 1_000_000L,
            this::queue, this::onWorker, random::nextInt);
        worker.scheduleAtFixedRate(() -> guarded(link::tick), TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
    }

    /** Start looking. Returns at once. The listener is only ever called from {@link #drain}. */
    public LiveRoomLookup lookup(LiveRoomRequest request, LiveRoomListener listener) {
        return link.lookup(request, listener);
    }

    /** Carry on an open lookup with a newer room ticket (the one it has is about to run out). */
    public void renew(LiveRoomLookup open, String ticket) {
        link.renew(open, ticket);
    }

    /** Did the relay stop this lookup because its room ticket ran out? */
    public boolean ticketRanOut(LiveRoomLookup ended) {
        return link.ticketRanOut(ended);
    }

    /** Run what has arrived. Server thread, once a tick. Returns how many results it ran. */
    public int drain() {
        int ran = 0;
        Runnable result;
        while (ran < RESULTS_PER_DRAIN && (result = results.poll()) != null) {
            waiting.decrementAndGet();
            ran++;
            try {
                result.run();
            } catch (RuntimeException e) {
                LOGGER.error("[DungeonTrain] Live room: a listener failed; the room carries on", e);
            }
        }
        return ran;
    }

    /** One line on what the link is doing, for the debug command. */
    public String status() {
        LiveRoomLink.Stats stats = link.stats();
        return stats.phase().toLowerCase(java.util.Locale.ROOT) + ", sent " + stats.sent() + ", received "
            + stats.received() + ", unreadable " + stats.malformed() + ", events waiting " + stats.eventsWaiting()
            + ", results taken " + stats.resultsTaken();
    }

    /** Leave any match, tell the relay, close the socket and stop the thread. Waits one second at most. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        onWorker(link::shutdown);
        worker.shutdown();
        try {
            if (!worker.awaitTermination(CLOSE_WAIT_MS, TimeUnit.MILLISECONDS)) {
                LOGGER.warn("[DungeonTrain] Live room: the link did not close within {} ms, stopping it", CLOSE_WAIT_MS);
                worker.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            worker.shutdownNow();
        }
        results.clear();
    }

    private void queue(Runnable result, boolean mayDrop) {
        if (mayDrop && waiting.get() >= MAX_WAITING_RESULTS) return;
        waiting.incrementAndGet();
        results.add(result);
    }

    private void onWorker(Runnable work) {
        try {
            worker.execute(() -> guarded(work));
        } catch (RejectedExecutionException afterClose) {
            // Closed: there is nobody left to tell.
        }
    }

    /** Nothing thrown may stop the worker's timer. */
    private static void guarded(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] Live room: the link hit an error; the room stays a normal one", e);
        }
    }
}
