package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.Pose;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * A lookup that keeps asking whether its world may still share a room ({@link LiveRoomGates}), for as
 * long as the look or its match is open. Every lookup the game makes is wrapped in one.
 *
 * <p>The question is asked on every server tick ({@link #tick}), whenever the lookup underneath reports
 * a change (so a match is never passed on unasked), and by anything else that is about to make a relay
 * call ({@link #refusal}). The first no ends it for good:</p>
 * <ul>
 *   <li>while looking: the look is cancelled and nothing more is sent or fetched;</li>
 *   <li>while matched: {@link LiveRoomListener#onGateClosed} is called, then the session is left at once.</li>
 * </ul>
 * <p>Either way the state is {@link State#GATE_CLOSED}, {@link #reason} says which rule, and the
 * listener hears it once.</p>
 *
 * <p>Server thread only, except {@link #allowed}, which the link's own thread reads.</p>
 */
public final class LiveRoomGatedLookup implements LiveRoomLookup {

    private static final Logger LOGGER = LoggerFactory.getLogger(LiveRoomGatedLookup.class);

    /** Starts the lookup underneath. */
    @FunctionalInterface
    public interface Opener {
        /**
         * @param allowed  for {@link LiveRoomRequest#allowed()}: false from the moment the gate closes
         * @param listener hears the lookup underneath; pass it on in place of the caller's own
         */
        LiveRoomLookup open(BooleanSupplier allowed, LiveRoomListener listener);
    }

    private final String room;
    private final Supplier<LiveRoomGates.Verdict> gate;
    private final LiveRoomListener listener;
    /** Opens the next lookup for this room, already inside. Null: this lookup cannot look again. */
    private final Supplier<LiveRoomLookup> restart;
    private final LiveRoomListener forwarding = new Forwarding();

    private LiveRoomLookup inner;
    /** Read by the link's thread. */
    private volatile boolean allowed = true;
    private boolean closed;
    private boolean cancelled;
    private boolean inside;
    /** The listener has been told of a match, so it is owed {@link LiveRoomListener#onGateClosed} if the gate closes. */
    private boolean toldMatched;
    private String closedWhy = "";
    private LiveRoomLookup next;

    /**
     * @param room for logs
     * @param gate the world's rules, read afresh on every call: the riders with the train right now
     */
    public LiveRoomGatedLookup(String room, Supplier<LiveRoomGates.Verdict> gate, LiveRoomListener listener) {
        this(room, gate, listener, null);
    }

    /** @param restart for {@link #again}: open a new lookup for this room, same listener, already inside */
    public LiveRoomGatedLookup(String room, Supplier<LiveRoomGates.Verdict> gate, LiveRoomListener listener,
                               Supplier<LiveRoomLookup> restart) {
        this.room = room;
        this.gate = gate;
        this.listener = listener;
        this.restart = restart;
    }

    /** Is a player inside the room, as far as this lookup was told? */
    public boolean isInside() {
        return inside;
    }

    /** Begin. Call once, right after making it, having just asked the gate. */
    public LiveRoomGatedLookup start(Opener opener) {
        inner = opener.open(this::allowed, forwarding);
        if (cancelled || closed) inner.cancel();
        else inner.inside(inside);
        return this;
    }

    /** May the link still send for this lookup? Any thread. At most one server tick behind the rules. */
    public boolean allowed() {
        return allowed;
    }

    /** Once a server tick: ask the rules again. */
    public void tick() {
        if (!over()) ask();
    }

    /**
     * Ask the rules now, for something about to call a relay (a ticket fetch, a ticket about to be used).
     * A few words when the world may no longer look, and this lookup is then over; else null.
     */
    public String refusal() {
        if (closed) return closedWhy;
        return ask() ? null : closedWhy;
    }

    /** True once this lookup can never be answered: the caller may look again. */
    public boolean over() {
        if (cancelled || closed) return true;
        if (inner == null) return false;
        State now = inner.state();
        return now == State.SOLO || now == State.PEER_GONE || now == State.CANCELLED || now == State.GATE_CLOSED;
    }

    @Override public State state() {
        if (cancelled) return State.CANCELLED;
        if (closed) return State.GATE_CLOSED;
        return inner != null ? inner.state() : State.LOOKING;
    }

    @Override public String reason() {
        if (closed) return closedWhy;
        return inner != null ? inner.reason() : "";
    }

    @Override public LiveRoomSession session() {
        return cancelled || closed || inner == null ? null : inner.session();
    }

    @Override public void inside(boolean now) {
        inside = now;
        if (inner != null && !cancelled && !closed) inner.inside(now);
    }

    @Override public void cancel() {
        if (cancelled || closed) return;
        cancelled = true;
        allowed = false;
        if (inner != null) inner.cancel();
    }

    @Override public LiveRoomLookup again() {
        if (next != null) return next;
        if (restart == null || state() != State.PEER_GONE) return this;
        next = restart.get();
        return next;
    }

    /** True when the world may still look. On a no, this lookup is closed before it returns. */
    private boolean ask() {
        if (cancelled) return false;
        if (closed) return false;
        LiveRoomGates.Verdict verdict;
        try {
            verdict = gate.get();
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] Live room: the world's rules could not be read, so room '{}' is not shared", room, e);
            verdict = LiveRoomGates.Verdict.UNKNOWN;
        }
        if (verdict == null) verdict = LiveRoomGates.Verdict.UNKNOWN;
        if (verdict.allowed()) return true;
        close(verdict);
        return false;
    }

    private void close(LiveRoomGates.Verdict verdict) {
        allowed = false;
        LiveRoomSession session = inner == null ? null : inner.session();
        boolean matched = toldMatched && session != null && inner.state().matched();
        closed = true;
        closedWhy = verdict.why();
        LOGGER.info("[DungeonTrain] Live room: {} for room '{}', {}. The room is a normal one.",
            matched ? "the match was ended" : "stopped looking", room, verdict.why());
        if (matched) {
            try {
                listener.onGateClosed(this, session, verdict);
            } catch (RuntimeException e) {
                LOGGER.error("[DungeonTrain] Live room: a listener failed while a match was being ended; it is ended all the same", e);
            }
        }
        // Stops the look (CANCEL to the lobby) or leaves the match (LEAVE to the relay).
        if (inner != null) inner.cancel();
        listener.onLookup(this);
    }

    /** Hears the lookup underneath and passes it on as this one, asking the rules first. */
    private final class Forwarding implements LiveRoomListener {
        @Override public void onLookup(LiveRoomLookup changed) {
            if (cancelled || closed) return;
            State now = changed.state();
            boolean ended = now == State.SOLO || now == State.PEER_GONE || now == State.CANCELLED || now == State.GATE_CLOSED;
            // A match, or any other step forward, is never passed on to a world that may no longer share a room.
            if (!ended && !ask()) return;
            if (now.matched()) toldMatched = true;
            listener.onLookup(LiveRoomGatedLookup.this);
        }

        @Override public void onGateClosed(LiveRoomLookup lookup, LiveRoomSession session, LiveRoomGates.Verdict why) {
            // Only this class closes a gate; nothing underneath calls this.
        }

        @Override public void onPeerPoses(LiveRoomSession session, List<Pose> poses, long peerClock) {
            if (!cancelled && !closed) listener.onPeerPoses(session, poses, peerClock);
        }

        @Override public void onPeerEvent(LiveRoomSession session, LiveRoomEvent event, int number) {
            if (!cancelled && !closed) listener.onPeerEvent(session, event, number);
        }
    }
}
