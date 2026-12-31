package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.EventInbox;
import games.brennan.dungeontrain.liveroom.wire.EventOutbox;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;
import games.brennan.dungeontrain.liveroom.wire.Pose;
import games.brennan.dungeontrain.liveroom.wire.RoomResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/**
 * The live room logic for one world: look, get matched, say hello to the relay the match names,
 * trade state, notice the other side going, hand in the result.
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

    /** The relay's own figure: a LOOK is repeated this often. Five seconds without one and it forgets us. */
    static final long LOOK_EVERY_MS = 1_000;
    /** Once matched, HELLO is repeated this often until the relay says both worlds are there. */
    static final long HELLO_EVERY_MS = 200;
    /** The relay gives the second world 15 s to arrive and then says so. This is only the backstop. */
    static final long ARRIVE_WAIT_MS = 20_000;
    /** 20 state packets a second. */
    static final long STATE_EVERY_MS = 50;
    /** The relay takes 60 packets a second from a side: never two state packets closer than this. */
    static final long STATE_GAP_MS = 17;
    /** No answer for this long while looking: the relay is treated as down and asked more slowly. */
    static final long RELAY_SILENT_MS = 3_500;
    /** No packet from the other side for this long: it is gone. The relay uses the same 3 s. */
    static final long PEER_SILENT_MS = 3_000;
    static final int LEAVE_REPEATS = 3;
    static final int CANCEL_REPEATS = 2;
    static final long RESULT_EVERY_MS = 200;
    /** A result is offered for three seconds, then dropped: the relay keeps an ended room for 30 s. */
    static final int RESULT_TRIES = 15;
    /** Rooms that are over, remembered so a late repeat of their MATCHED is not answered with their grant again. */
    static final int ENDED_REMEMBERED = 16;

    /** Where results go, to be run later on the server thread. */
    interface Deliveries {
        /** @param mayDrop true for work that a newer one replaces (poses), so a full queue may drop it */
        void toServer(Runnable work, boolean mayDrop);
    }

    /** What the link has done, for the debug command and tests. */
    record Stats(String phase, long sent, long received, long malformed, int eventsWaiting, long resultsTaken) {}

    private enum Phase { IDLE, LOOKING, ARRIVING, LIVE }

    private final LiveRoomTransport transport;
    private final String host;
    private final int port;
    private final LongSupplier clockMs;
    private final Deliveries deliveries;
    private final Executor worker;
    private final IntSupplier lookIds;
    private final LiveRoomBackoff openBackoff = new LiveRoomBackoff();
    private final LiveRoomBackoff lookBackoff = new LiveRoomBackoff(2 * LOOK_EVERY_MS, LiveRoomBackoff.MOST_MS);
    private final List<Repeat> repeats = new ArrayList<>();
    private final List<PendingResult> results = new ArrayList<>();
    /** Session ids of rooms this link has finished with, oldest first. */
    private final ArrayDeque<Long> ended = new ArrayDeque<>();

    private Phase phase = Phase.IDLE;
    private Lookup lookup;
    private InetSocketAddress lobby;
    private boolean wasOpen;
    private long nextOpenAt;
    private long nextLookAt;
    private long relayHeardAt;
    private boolean silenceLogged;

    private Session session;
    private EventOutbox outbox;
    private EventInbox inbox;
    private int counter;
    private int peerCounter = -1;
    private long matchedAt;
    private long nextHelloAt;
    private long peerHeardAt;
    private long stateSentAt;

    private volatile long sent;
    private volatile long received;
    private volatile long malformed;
    private volatile String phaseName = Phase.IDLE.name();
    private volatile int eventsWaiting;
    private volatile long resultsTaken;

    /**
     * @param worker  runs work on the one thread that owns this link
     * @param lookIds a fresh random number for each lookup
     */
    LiveRoomLink(LiveRoomTransport transport, String host, int port, LongSupplier clockMs, Deliveries deliveries,
                 Executor worker, IntSupplier lookIds) {
        this.transport = transport;
        this.host = host;
        this.port = port;
        this.clockMs = clockMs;
        this.deliveries = deliveries;
        this.worker = worker;
        this.lookIds = lookIds;
    }

    // ---- any thread ----

    /** Start looking. Returns at once; the listener hears the rest on the server thread. */
    LiveRoomLookup lookup(LiveRoomRequest request, LiveRoomListener listener) {
        Lookup started = new Lookup(request, listener, lookIds.getAsInt());
        worker.execute(() -> start(started));
        return started;
    }

    /**
     * Carry on an open lookup with a newer room ticket: the next look goes out with it. Nothing happens
     * for a lookup that is not this link's, or one that is over.
     */
    void renew(LiveRoomLookup open, String ticket) {
        if (open instanceof Lookup mine && mine.link() == this) mine.ticket = ticket;
    }

    /** True when {@code ended} is a lookup of this link that the relay stopped because its ticket ran out. */
    boolean ticketRanOut(LiveRoomLookup ended) {
        return ended instanceof Lookup mine && mine.link() == this && mine.ticketRanOut;
    }

    Stats stats() {
        return new Stats(phaseName, sent, received, malformed, eventsWaiting, resultsTaken);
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
        nextLookAt = now;
        relayHeardAt = now;
        silenceLogged = false;
        lookBackoff.reset();
        tick();
    }

    private void cancel(Lookup cancelled) {
        if (cancelled != lookup) return;
        if (phase == Phase.ARRIVING || phase == Phase.LIVE) {
            endSession(true);
        } else {
            repeat(0, lobby, CANCEL_REPEATS, List.of(LiveRoomWire.cancel(cancelled.id)));
            lookup = null;
            setPhase(Phase.IDLE);
        }
    }

    /** Called every few milliseconds by the owner. */
    void tick() {
        long now = clockMs.getAsLong();
        repeatPending();
        repeatResults(now);
        switch (phase) {
            case LOOKING -> {
                if (ensureOpen(now) && now >= nextLookAt) {
                    // A world that may no longer look sends nothing; the server thread cancels this lookup on its next tick.
                    if (lookup.request.allowed().getAsBoolean()) sendLook(now);
                    else nextLookAt = now + LOOK_EVERY_MS;
                }
            }
            case ARRIVING -> {
                if (!transport.isOpen()) {
                    peerGone("the link to the relay closed", false);
                } else if (now - matchedAt >= ARRIVE_WAIT_MS) {
                    peerGone("the other world never arrived", true);
                } else if (now >= nextHelloAt) {
                    sendHello(now);
                }
            }
            case LIVE -> {
                if (!transport.isOpen()) {
                    peerGone("the link to the relay closed", false);
                } else if (now - peerHeardAt >= PEER_SILENT_MS) {
                    peerGone("no word from the other side for " + PEER_SILENT_MS + " ms", false);
                } else if (now - stateSentAt >= STATE_EVERY_MS) {
                    sendState(now);
                }
            }
            case IDLE -> { }
        }
    }

    /** A new event is waiting: send it now when the rate allows, else it rides the next packet. */
    private void flush() {
        long now = clockMs.getAsLong();
        if (phase == Phase.LIVE && now - stateSentAt >= STATE_GAP_MS) sendState(now);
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
            lobby = transport.open(host, port, packet -> worker.execute(() -> onPacket(packet)));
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

    private void sendLook(long now) {
        LiveRoomRequest request = lookup.request;
        ByteBuffer packet;
        try {
            packet = LiveRoomWire.look(new LiveRoomWire.Look(lookup.id, request.buildKey(), request.roomKey(),
                lookup.inside, lookup.carriage, request.partySize(), List.of(), lookup.ticket));
        } catch (IllegalArgumentException tooBig) {
            stopLooking("the room ticket is too long to send");
            return;
        }
        send(packet, lobby);
        boolean silent = now - relayHeardAt >= RELAY_SILENT_MS;
        nextLookAt = now + (silent ? lookBackoff.next() : LOOK_EVERY_MS);
        if (silent && !silenceLogged) {
            silenceLogged = true;
            LOGGER.warn("[DungeonTrain] Live room: the relay has not answered for {} ms, asking more slowly. "
                + "The room stays a normal one meanwhile.", RELAY_SILENT_MS);
        }
    }

    /** The lookup is over without a match, for a reason that asking again will not change. */
    private void stopLooking(String why) {
        Lookup stopped = lookup;
        lookup = null;
        setPhase(Phase.IDLE);
        LOGGER.warn("[DungeonTrain] Live room: not looking any more, {}. The room stays a normal one.", why);
        tell(stopped, LiveRoomLookup.State.SOLO, why);
    }

    private void sendHello(long now) {
        nextHelloAt = now + HELLO_EVERY_MS;
        send(session.hello(), session.relay);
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
            inbox.ack(), poses, riding)), session.relay);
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
            case LiveRoomWire.Waiting waiting -> {
                if (phase == Phase.LOOKING && waiting.lookId() == lookup.id) onWaiting(now);
            }
            case LiveRoomWire.Refused refused -> {
                if (phase == Phase.LOOKING && refused.lookId() == lookup.id) {
                    lookup.ticketRanOut = refused.reason() == LiveRoomWire.REFUSED_EXPIRED_TICKET;
                    stopLooking(refusedReason(refused.reason()));
                }
            }
            case LiveRoomWire.Matched matched -> onMatched(matched, now);
            case LiveRoomWire.HelloAck ack -> {
                if (phase == Phase.ARRIVING && ack.session() == session.id && ack.peerPresent()) goLive(now);
            }
            case LiveRoomWire.State state -> onState(state, now);
            case LiveRoomWire.PeerGone gone -> {
                if (session != null && gone.session() == session.id) peerGone(goneReason(gone.reason()), false);
            }
            case LiveRoomWire.ResultAck ack -> {
                if (results.removeIf(pending -> pending.session == ack.session())) resultsTaken++;
            }
            default -> { }   // packets only a relay acts on
        }
    }

    private void onWaiting(long now) {
        relayHeardAt = now;
        lookBackoff.reset();
        silenceLogged = false;
        // If the relay had gone quiet the next LOOK may be many seconds off: it is back, so ask at full pace.
        nextLookAt = Math.min(nextLookAt, now + LOOK_EVERY_MS);
        if (!lookup.toldNobodyYet) {
            lookup.toldNobodyYet = true;
            tell(lookup, LiveRoomLookup.State.NOBODY_YET, "");
        }
    }

    private void onMatched(LiveRoomWire.Matched matched, long now) {
        if (session != null && matched.session() == session.id) return;   // a repeat
        // A repeat for a room that is already over: its grant is spent, and the relay must not see it again.
        if (ended.contains(matched.session())) return;
        InetSocketAddress relay = relayOf(matched);
        if (phase != Phase.LOOKING || matched.lookId() != lookup.id || !lookup.request.allowed().getAsBoolean()) {
            // A match for a lookup that was cancelled, an older one, or a world that may no longer share
            // a room: nobody here is coming, so say so.
            if (relay != null) {
                repeat(matched.session(), relay, LEAVE_REPEATS, List.of(
                    LiveRoomWire.hello(new LiveRoomWire.Hello(matched.session(), matched.side(), matched.grant())),
                    LiveRoomWire.leave(new LiveRoomWire.Leave(matched.session(), matched.side(), matched.sideKey()))));
                remember(matched.session());
            }
            return;
        }
        if (relay == null) {
            LOGGER.warn("[DungeonTrain] Live room: a match named no usable relay, still looking");
            return;
        }
        session = new Session(matched, relay);
        outbox = new EventOutbox();
        inbox = new EventInbox();
        counter = 0;
        peerCounter = -1;
        matchedAt = now;
        transport.alsoHear(relay.equals(lobby) ? null : relay);
        setPhase(Phase.ARRIVING);
        Session matchedSession = session;
        Lookup matchedLookup = lookup;
        matchedSession.poke = () -> worker.execute(this::flush);
        matchedSession.onLeave = matchedLookup::cancel;
        matchedSession.onResult = result -> worker.execute(() -> offerResult(matchedSession, result));
        LOGGER.info("[DungeonTrain] Live room: matched as {} (relay region {}), saying hello",
            matchedSession.host() ? "host" : "joiner", matched.region());
        sendHello(now);
    }

    /** Both worlds have shown their grant: the relay now passes state packets on. */
    private void goLive(long now) {
        peerHeardAt = now;
        stateSentAt = now - STATE_EVERY_MS;
        setPhase(Phase.LIVE);
        Session liveSession = session;
        Lookup liveLookup = lookup;
        deliveries.toServer(() -> {
            if (liveLookup.cancelled) return;
            liveLookup.session = liveSession;
            liveLookup.state = liveSession.host() ? LiveRoomLookup.State.MATCHED_HOST : LiveRoomLookup.State.MATCHED_JOINER;
            liveLookup.listener.onLookup(liveLookup);
        }, false);
        sendState(now);
    }

    private void onState(LiveRoomWire.State state, long now) {
        if (session == null || state.session() != session.id || state.side() == session.side) return;
        // The other side is plainly there, even if the relay's word on it was lost.
        if (phase == Phase.ARRIVING) goLive(now);
        if (phase != Phase.LIVE) return;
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

    private void peerGone(String why, boolean sayLeave) {
        Lookup ended = lookup;
        LOGGER.info("[DungeonTrain] Live room: the match ended, {}. The room is a normal one again.", why);
        endSession(sayLeave);
        tell(ended, LiveRoomLookup.State.PEER_GONE, why);
    }

    /** Close the session. {@code sayLeave}: tell the relay this side walked out. */
    private void endSession(boolean sayLeave) {
        if (session == null) return;
        session.open = false;
        if (sayLeave) {
            ByteBuffer leave = LiveRoomWire.leave(new LiveRoomWire.Leave(session.id, session.side, session.key));
            // The relay hears LEAVE only from a world that has said hello, and ours may not have landed yet.
            repeat(session.id, session.relay, LEAVE_REPEATS,
                phase == Phase.ARRIVING ? List.of(session.hello(), leave) : List.of(leave));
        }
        remember(session.id);
        session = null;
        outbox = null;
        inbox = null;
        eventsWaiting = 0;
        lookup = null;
        setPhase(Phase.IDLE);
    }

    private void remember(long sessionId) {
        if (ended.contains(sessionId)) return;
        if (ended.size() >= ENDED_REMEMBERED) ended.removeFirst();
        ended.addLast(sessionId);
    }

    /**
     * Send {@code packets} now and again on the next ticks, {@code times} in all: they must not be
     * lost, and nothing acks them. A non-zero {@code key} already repeating is left alone.
     */
    private void repeat(long key, InetSocketAddress to, int times, List<ByteBuffer> packets) {
        if (to == null) return;
        if (key != 0) {
            for (Repeat pending : repeats) {
                if (pending.key == key) return;
            }
        }
        Repeat pending = new Repeat(key, to, times, packets);
        repeats.add(pending);
        sendRepeat(pending);
    }

    private void repeatPending() {
        for (Iterator<Repeat> it = repeats.iterator(); it.hasNext(); ) {
            Repeat pending = it.next();
            sendRepeat(pending);
            if (pending.left <= 0) it.remove();
        }
    }

    private void sendRepeat(Repeat pending) {
        pending.left--;
        for (ByteBuffer packet : pending.packets) send(packet, pending.to);
    }

    /** The world's account of a room: offered now and every {@link #RESULT_EVERY_MS} until acked. */
    private void offerResult(Session of, RoomResult result) {
        results.removeIf(pending -> pending.session == of.id);
        PendingResult pending = new PendingResult(of.id, of.relay,
            LiveRoomWire.result(new LiveRoomWire.Result(of.id, of.side, result, of.key)));
        results.add(pending);
        repeatResults(clockMs.getAsLong());
    }

    private void repeatResults(long now) {
        for (Iterator<PendingResult> it = results.iterator(); it.hasNext(); ) {
            PendingResult pending = it.next();
            if (now < pending.nextAt) continue;
            if (pending.left <= 0) {
                LOGGER.info("[DungeonTrain] Live room: the relay never took the room's result, dropped");
                it.remove();
                continue;
            }
            pending.left--;
            pending.nextAt = now + RESULT_EVERY_MS;
            send(pending.packet, pending.to);
        }
    }

    /** The server is stopping: leave, say so, close. */
    void shutdown() {
        if (lookup != null) {
            lookup.cancelled = true;
            cancel(lookup);
        }
        while (!repeats.isEmpty()) {
            repeatPending();
        }
        for (PendingResult pending : results) send(pending.packet, pending.to);
        results.clear();
        transport.close();
        setPhase(Phase.IDLE);
    }

    private void send(ByteBuffer packet, InetSocketAddress to) {
        if (to == null || !transport.isOpen()) return;
        try {
            transport.send(packet.duplicate(), to);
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

    /** The relay that carries the match: the lobby itself, or the address the match names. Null when unusable. */
    private InetSocketAddress relayOf(LiveRoomWire.Matched matched) {
        if (matched.sameRelay()) return lobby;
        if (matched.port() == 0) return null;
        try {
            return new InetSocketAddress(InetAddress.getByAddress(matched.address()), matched.port());
        } catch (UnknownHostException | RuntimeException badAddress) {
            return null;
        }
    }

    private static String refusedReason(int reason) {
        return switch (reason) {
            case LiveRoomWire.REFUSED_BAD_TICKET -> "the relay did not accept the room ticket";
            case LiveRoomWire.REFUSED_EXPIRED_TICKET -> "the room ticket has run out";
            case LiveRoomWire.REFUSED_MALFORMED -> "the relay could not read the request";
            case LiveRoomWire.REFUSED_LOBBY_FULL -> "the relay is full";
            case LiveRoomWire.REFUSED_NOT_RANKED -> "the relay says this world is not Ranked";
            default -> "the relay refused (reason " + reason + ")";
        };
    }

    private static String goneReason(int reason) {
        return switch (reason) {
            case LiveRoomWire.GONE_LEFT -> "the other side left";
            case LiveRoomWire.GONE_SILENT -> "the other side went silent";
            case LiveRoomWire.GONE_TIME_UP -> "the room's time was up";
            case LiveRoomWire.GONE_ENDED -> "the room had already ended";
            default -> "the relay ended the room";
        };
    }

    private static final class Repeat {
        final long key;
        final InetSocketAddress to;
        final List<ByteBuffer> packets;
        int left;

        Repeat(long key, InetSocketAddress to, int times, List<ByteBuffer> packets) {
            this.key = key;
            this.to = to;
            this.left = times;
            this.packets = packets;
        }
    }

    private static final class PendingResult {
        final long session;
        final InetSocketAddress to;
        final ByteBuffer packet;
        int left = RESULT_TRIES;
        long nextAt;

        PendingResult(long session, InetSocketAddress to, ByteBuffer packet) {
            this.session = session;
            this.to = to;
            this.packet = packet;
        }
    }

    /** One match. Sends are only noted here; the worker picks them up. */
    private static final class Session implements LiveRoomSession {

        record Out(int kind, byte[] body) {}

        final long id;
        final int side;
        final int role;
        final int seed;
        final InetSocketAddress relay;
        final byte[] grant;
        /** Ends this side's LEAVE and RESULT. */
        final byte[] key;
        final List<LiveRoomWire.Peer> peers;
        final AtomicReference<List<Pose>> poses = new AtomicReference<>(List.of());
        final ConcurrentLinkedQueue<Out> outgoing = new ConcurrentLinkedQueue<>();
        final AtomicInteger outgoingCount = new AtomicInteger();
        volatile boolean open = true;
        volatile Runnable poke = () -> { };
        volatile Runnable onLeave = () -> { };
        volatile Consumer<RoomResult> onResult = result -> { };

        Session(LiveRoomWire.Matched matched, InetSocketAddress relay) {
            this.id = matched.session();
            this.side = matched.side();
            this.role = matched.role();
            this.seed = matched.seed();
            this.relay = relay;
            this.grant = matched.grant();
            this.key = matched.sideKey();
            this.peers = matched.players();
        }

        ByteBuffer hello() {
            return LiveRoomWire.hello(new LiveRoomWire.Hello(id, side, grant));
        }

        @Override public boolean host() { return role == LiveRoomWire.ROLE_HOST; }

        @Override public int side() { return side; }

        @Override public List<LiveRoomWire.Peer> peers() { return peers; }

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

        @Override public void sendResult(RoomResult result) {
            onResult.accept(result);
        }
    }

    /** One lookup. Its fields are written on the server thread (in deliveries) and read there. */
    private final class Lookup implements LiveRoomLookup {
        final LiveRoomRequest request;
        final LiveRoomListener listener;
        final int id;
        /** The look's {@code carriage}: {@link LiveRoomStrength}, read once, by the thread that opened the lookup. */
        final int carriage;
        /** Starts as the request says, so the very first look is already right. */
        volatile boolean inside;
        volatile State state = State.LOOKING;
        volatile String reason = "";
        volatile Session session;
        volatile boolean cancelled;
        /** The ticket the next look carries: the request's, until {@link LiveRoomLink#renew} swaps in a newer one. */
        volatile String ticket;
        /** The relay ended this lookup because its ticket ran out. */
        volatile boolean ticketRanOut;
        /** Worker thread only. */
        boolean toldNobodyYet;

        Lookup(LiveRoomRequest request, LiveRoomListener listener, int id) {
            this.request = request;
            this.listener = listener;
            this.id = id;
            this.carriage = request.strength().now();
            this.inside = request.inside();
            this.ticket = request.ticket();
        }

        LiveRoomLink link() { return LiveRoomLink.this; }

        @Override public void inside(boolean now) { inside = now; }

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
