package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.EventInbox;
import games.brennan.dungeontrain.liveroom.wire.EventOutbox;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;
import games.brennan.dungeontrain.liveroom.wire.Pose;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * The live room logic for one world: look, get matched, trade state, notice the other side going.
 *
 * <p>One worker thread owns it. {@link #lookup} and the lookup's and session's own methods may be
 * called from the server thread: they only hand work to the worker. Nothing here waits on the
 * network. What it has to report goes to {@link Deliveries}, which the server thread empties once a
 * tick. Time and the socket are passed in, so tests drive it by hand.</p>
 *
 * <p>One lookup at a time. A second while one is open is answered {@code SOLO}.</p>
 */
final class LiveRoomLink {

    private static final Logger LOGGER = LoggerFactory.getLogger(LiveRoomLink.class);

    /** The relay's own figure: a JOIN is repeated this often until answered, and while queued. */
    static final long JOIN_EVERY_MS = 300;
    /** 20 state packets a second. */
    static final long STATE_EVERY_MS = 50;
    /** The relay takes 60 packets a second from a side: never two state packets closer than this. */
    static final long STATE_GAP_MS = 17;
    /** No answer for this long while looking: the relay is treated as down and asked more slowly. */
    static final long RELAY_SILENT_MS = 2_000;
    /** No packet from the other side for this long: it is gone. The relay uses the same 3 s. */
    static final long PEER_SILENT_MS = 3_000;
    static final int LEAVE_REPEATS = 3;

    /** Where results go, to be run later on the server thread. */
    interface Deliveries {
        /** @param mayDrop true for work that a newer one replaces (poses), so a full queue may drop it */
        void toServer(Runnable work, boolean mayDrop);
    }

    /** What the link has done, for the debug command and tests. */
    record Stats(String phase, long sent, long received, long malformed, int eventsWaiting) {}

    private enum Phase { IDLE, LOOKING, MATCHED }

    private final LiveRoomTransport transport;
    private final String host;
    private final int port;
    private final LongSupplier clockMs;
    private final Deliveries deliveries;
    private final Executor worker;
    private final byte[] ticket;
    private final LiveRoomBackoff openBackoff = new LiveRoomBackoff();
    private final LiveRoomBackoff joinBackoff = new LiveRoomBackoff();
    private final List<PendingLeave> leaves = new ArrayList<>();

    private Phase phase = Phase.IDLE;
    private Lookup lookup;
    private boolean wasOpen;
    private long nextOpenAt;
    private long nextJoinAt;
    private long relayHeardAt;
    private boolean silenceLogged;

    private Session session;
    private EventOutbox outbox;
    private EventInbox inbox;
    private int counter;
    private int peerCounter = -1;
    private long peerHeardAt;
    private long stateSentAt;

    private volatile long sent;
    private volatile long received;
    private volatile long malformed;
    private volatile String phaseName = Phase.IDLE.name();
    private volatile int eventsWaiting;

    /**
     * @param worker runs work on the one thread that owns this link
     * @param ticket proof of who is asking, {@link LiveRoomWire#TICKET_BYTES} bytes
     */
    LiveRoomLink(LiveRoomTransport transport, String host, int port, LongSupplier clockMs, Deliveries deliveries,
                 Executor worker, byte[] ticket) {
        this.transport = transport;
        this.host = host;
        this.port = port;
        this.clockMs = clockMs;
        this.deliveries = deliveries;
        this.worker = worker;
        this.ticket = ticket.clone();
    }

    // ---- any thread ----

    /** Start looking. Returns at once; the listener hears the rest on the server thread. */
    LiveRoomLookup lookup(LiveRoomRequest request, LiveRoomListener listener) {
        Lookup started = new Lookup(request, listener);
        worker.execute(() -> start(started));
        return started;
    }

    Stats stats() {
        return new Stats(phaseName, sent, received, malformed, eventsWaiting);
    }

    // ---- worker thread ----

    private void start(Lookup started) {
        if (started.cancelled) return;
        if (phase != Phase.IDLE) {
            tell(started, LiveRoomLookup.State.SOLO, "another lookup is already open");
            return;
        }
        lookup = started;
        setPhase(Phase.LOOKING);
        long now = clockMs.getAsLong();
        nextJoinAt = now;
        relayHeardAt = now;
        silenceLogged = false;
        joinBackoff.reset();
        tick();
    }

    private void cancel(Lookup cancelled) {
        if (cancelled != lookup) return;
        if (phase == Phase.MATCHED) {
            endSession(true);
        } else {
            // The relay prototype has no "stop looking". Session 0 is the hint for the real one; a
            // match that still arrives is answered with LEAVE in onMatched.
            send(LiveRoomWire.leave(new LiveRoomWire.Leave(0, 0)));
            lookup = null;
            setPhase(Phase.IDLE);
        }
    }

    /** Called every few milliseconds by the owner. */
    void tick() {
        long now = clockMs.getAsLong();
        repeatLeaves();
        if (phase == Phase.LOOKING) {
            if (ensureOpen(now) && now >= nextJoinAt) sendJoin(now);
        } else if (phase == Phase.MATCHED) {
            if (!transport.isOpen()) {
                peerGone("the link to the relay closed");
            } else if (now - peerHeardAt >= PEER_SILENT_MS) {
                peerGone("no word from the other side for " + PEER_SILENT_MS + " ms");
            } else if (now - stateSentAt >= STATE_EVERY_MS) {
                sendState(now);
            }
        }
    }

    /** A new event is waiting: send it now when the rate allows, else it rides the next packet. */
    private void flush() {
        long now = clockMs.getAsLong();
        if (phase == Phase.MATCHED && now - stateSentAt >= STATE_GAP_MS) sendState(now);
    }

    private boolean ensureOpen(long now) {
        if (transport.isOpen()) return true;
        if (wasOpen) {
            // It was open and is not now: the socket failed. Wait before the next try.
            wasOpen = false;
            nextOpenAt = now + openBackoff.next();
        }
        if (now < nextOpenAt) return false;
        try {
            transport.open(host, port, packet -> worker.execute(() -> onPacket(packet)));
            wasOpen = true;
            openBackoff.reset();
            return true;
        } catch (IOException | RuntimeException e) {
            long wait = openBackoff.next();
            nextOpenAt = now + wait;
            LOGGER.warn("[DungeonTrain] Live room: could not open the link to the relay, trying again in {} ms: {}",
                wait, e.toString());
            return false;
        }
    }

    private void sendJoin(long now) {
        LiveRoomRequest request = lookup.request;
        send(LiveRoomWire.join(new LiveRoomWire.Join(ticket, request.buildKey(), request.roomSetKey(), List.of(),
            List.of(request.carriage(), request.partySize()))));
        boolean silent = now - relayHeardAt >= RELAY_SILENT_MS;
        nextJoinAt = now + (silent ? joinBackoff.next() : JOIN_EVERY_MS);
        if (silent && !silenceLogged) {
            silenceLogged = true;
            LOGGER.warn("[DungeonTrain] Live room: the relay has not answered for {} ms, asking more slowly. "
                + "The room stays a normal one meanwhile.", RELAY_SILENT_MS);
        }
    }

    private void sendState(long now) {
        Session.Out waiting;
        while ((waiting = session.outgoing.poll()) != null) {
            session.outgoingCount.decrementAndGet();
            if (!outbox.add(waiting.kind(), waiting.body())) {
                LOGGER.warn("[DungeonTrain] Live room: dropped an event, {} are already waiting on the other side",
                    EventOutbox.MAX_WAITING);
            }
        }
        List<Pose> poses = session.poses.get();
        List<LiveRoomWire.RawEvent> riding = outbox.riding(LiveRoomWire.eventBudget(poses.size()));
        eventsWaiting = outbox.waiting();
        stateSentAt = now;
        send(LiveRoomWire.state(new LiveRoomWire.State(session.id, session.side, counter, (now * 10) & 0xffffffffL,
            inbox.ack(), poses, riding)));
        counter = (counter + 1) & 0xffff;
    }

    void onPacket(ByteBuffer packet) {
        received++;
        LiveRoomWire.Message message = LiveRoomWire.decode(packet);
        if (message == null) {
            malformed++;
            return;
        }
        long now = clockMs.getAsLong();
        switch (message) {
            case LiveRoomWire.Queued queued -> onQueued(now);
            case LiveRoomWire.Matched matched -> onMatched(matched, now);
            case LiveRoomWire.State state -> onState(state, now);
            case LiveRoomWire.PeerGone gone -> {
                if (phase == Phase.MATCHED && gone.session() == session.id) peerGone("the other side left");
            }
            default -> { }   // PING, PONG, JOIN, LEAVE: nothing a world acts on
        }
    }

    private void onQueued(long now) {
        if (phase != Phase.LOOKING) return;
        relayHeardAt = now;
        joinBackoff.reset();
        silenceLogged = false;
        // If the relay had gone quiet the next JOIN may be many seconds off: it is back, so ask at full pace.
        nextJoinAt = Math.min(nextJoinAt, now + JOIN_EVERY_MS);
        if (!lookup.toldNobodyYet) {
            lookup.toldNobodyYet = true;
            tell(lookup, LiveRoomLookup.State.NOBODY_YET, "");
        }
    }

    private void onMatched(LiveRoomWire.Matched matched, long now) {
        if (phase == Phase.MATCHED && matched.session() == session.id) return;   // a repeat
        if (phase != Phase.LOOKING) {
            // A match for a lookup that was cancelled, or a second one: nobody here is coming.
            leave(matched.session(), matched.side());
            return;
        }
        session = new Session(matched.session(), matched.side(), matched.room(), matched.seed());
        outbox = new EventOutbox();
        inbox = new EventInbox();
        counter = 0;
        peerCounter = -1;
        peerHeardAt = now;
        stateSentAt = now - STATE_EVERY_MS;
        setPhase(Phase.MATCHED);
        Session matchedSession = session;
        Lookup matchedLookup = lookup;
        matchedSession.poke = () -> worker.execute(this::flush);
        matchedSession.onLeave = matchedLookup::cancel;
        LOGGER.info("[DungeonTrain] Live room: matched as {} (room {})", matchedSession.host() ? "host" : "joiner",
            matched.room());
        deliveries.toServer(() -> {
            if (matchedLookup.cancelled) return;
            matchedLookup.session = matchedSession;
            matchedLookup.state = matchedSession.host() ? LiveRoomLookup.State.MATCHED_HOST : LiveRoomLookup.State.MATCHED_JOINER;
            matchedLookup.listener.onLookup(matchedLookup);
        }, false);
        sendState(now);
    }

    private void onState(LiveRoomWire.State state, long now) {
        if (phase != Phase.MATCHED || state.session() != session.id || state.side() == session.side) return;
        peerHeardAt = now;
        outbox.acked(state.ack());
        eventsWaiting = outbox.waiting();
        Session current = session;
        Lookup current0 = lookup;
        for (LiveRoomWire.RawEvent raw : inbox.take(state.events())) {
            LiveRoomEvent event;
            try {
                event = LiveRoomEvent.decode(raw.kind(), raw.data());
            } catch (RuntimeException cutOff) {
                // Taken and acked all the same: asking again would only bring the same bytes.
                malformed++;
                LOGGER.debug("[DungeonTrain] Live room: event {} of kind {} could not be read, skipped", raw.number(), raw.kind());
                continue;
            }
            deliveries.toServer(() -> {
                if (!current0.cancelled) current0.listener.onPeerEvent(current, event, raw.number());
            }, false);
        }
        boolean newer = peerCounter < 0
            || (state.counter() != peerCounter && EventOutbox.atOrBefore(peerCounter, state.counter()));
        if (newer) {
            peerCounter = state.counter();
            deliveries.toServer(() -> {
                if (!current0.cancelled && current.open) current0.listener.onPeerPoses(current, state.poses(), state.time());
            }, true);
        }
    }

    private void peerGone(String why) {
        Lookup ended = lookup;
        LOGGER.info("[DungeonTrain] Live room: the match ended, {}. The room is a normal one again.", why);
        endSession(false);
        tell(ended, LiveRoomLookup.State.PEER_GONE, why);
    }

    /** Close the session. {@code sayLeave}: tell the relay this side walked out. */
    private void endSession(boolean sayLeave) {
        if (session == null) return;
        session.open = false;
        if (sayLeave) leave(session.id, session.side);
        session = null;
        outbox = null;
        inbox = null;
        eventsWaiting = 0;
        lookup = null;
        setPhase(Phase.IDLE);
    }

    /** Say LEAVE now, and again on the next ticks: it must not be lost, and nothing acks it. */
    private void leave(long sessionId, int side) {
        for (PendingLeave pending : leaves) {
            if (pending.session == sessionId) return;
        }
        PendingLeave pending = new PendingLeave(sessionId, side);
        leaves.add(pending);
        sendLeave(pending);
    }

    private void repeatLeaves() {
        for (Iterator<PendingLeave> it = leaves.iterator(); it.hasNext(); ) {
            PendingLeave pending = it.next();
            sendLeave(pending);
            if (pending.left <= 0) it.remove();
        }
    }

    private void sendLeave(PendingLeave pending) {
        pending.left--;
        send(LiveRoomWire.leave(new LiveRoomWire.Leave(pending.session, pending.side)));
    }

    /** The server is stopping: leave, say so, close. */
    void shutdown() {
        if (lookup != null) {
            lookup.cancelled = true;
            cancel(lookup);
        }
        while (!leaves.isEmpty()) {
            repeatLeaves();
        }
        transport.close();
        setPhase(Phase.IDLE);
    }

    private void send(ByteBuffer packet) {
        if (!transport.isOpen()) return;
        try {
            transport.send(packet);
            sent++;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Live room: a packet could not be sent, closing the link: {}", e.toString());
            transport.close();
        }
    }

    private void tell(Lookup target, LiveRoomLookup.State state, String reason) {
        deliveries.toServer(() -> {
            if (target.cancelled) return;
            target.state = state;
            target.reason = reason;
            if (!state.matched()) target.session = null;
            target.listener.onLookup(target);
        }, false);
    }

    private void setPhase(Phase next) {
        phase = next;
        phaseName = next.name();
    }

    private static final class PendingLeave {
        final long session;
        final int side;
        int left = LEAVE_REPEATS;

        PendingLeave(long session, int side) {
            this.session = session;
            this.side = side;
        }
    }

    /** One match. Sends are only noted here; the worker picks them up. */
    private static final class Session implements LiveRoomSession {

        record Out(int kind, byte[] body) {}

        final long id;
        final int side;
        final int room;
        final int seed;
        final AtomicReference<List<Pose>> poses = new AtomicReference<>(List.of());
        final ConcurrentLinkedQueue<Out> outgoing = new ConcurrentLinkedQueue<>();
        final AtomicInteger outgoingCount = new AtomicInteger();
        volatile boolean open = true;
        volatile Runnable poke = () -> { };
        volatile Runnable onLeave = () -> { };

        Session(long id, int side, int room, int seed) {
            this.id = id;
            this.side = side;
            this.room = room;
            this.seed = seed;
        }

        @Override public boolean host() { return side == LiveRoomWire.SIDE_HOST; }

        @Override public int room() { return room; }

        @Override public int seed() { return seed; }

        @Override public boolean open() { return open; }

        @Override public void sendPoses(List<Pose> now) {
            if (!open) return;
            poses.set(List.copyOf(now.size() > LiveRoomWire.MAX_PLAYERS ? now.subList(0, LiveRoomWire.MAX_PLAYERS) : now));
        }

        @Override public boolean sendEvent(LiveRoomEvent event) {
            if (!open) return false;
            byte[] body;
            try {
                body = LiveRoomEvent.encode(event);
            } catch (RuntimeException tooBig) {
                LOGGER.warn("[DungeonTrain] Live room: an event of kind {} was not sent: {}", event.kind(), tooBig.getMessage());
                return false;
            }
            if (outgoingCount.get() >= EventOutbox.MAX_WAITING) return false;
            outgoingCount.incrementAndGet();
            outgoing.add(new Out(event.kind(), body));
            poke.run();
            return true;
        }

        @Override public void leave() {
            if (!open) return;
            open = false;
            onLeave.run();
        }
    }

    /** One lookup. Its fields are written on the server thread (in deliveries) and read there. */
    private final class Lookup implements LiveRoomLookup {
        final LiveRoomRequest request;
        final LiveRoomListener listener;
        volatile State state = State.LOOKING;
        volatile String reason = "";
        volatile Session session;
        volatile boolean cancelled;
        /** Worker thread only. */
        boolean toldNobodyYet;

        Lookup(LiveRoomRequest request, LiveRoomListener listener) {
            this.request = request;
            this.listener = listener;
        }

        @Override public State state() { return state; }

        @Override public String reason() { return reason; }

        @Override public LiveRoomSession session() { return session; }

        @Override public void cancel() {
            if (cancelled) return;
            cancelled = true;
            state = State.CANCELLED;
            session = null;
            worker.execute(() -> LiveRoomLink.this.cancel(this));
        }
    }
}
