package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.Pose;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * A lookup that gets its own room ticket. It is handed back at once, in {@link State#LOOKING}; the
 * ticket is fetched meanwhile, and the real lookup starts when it lands. If no ticket comes, it ends
 * {@link State#SOLO} and the room is a normal one.
 *
 * <p>The world's rules are asked again ({@code refusal}) before a ticket is renewed and before any
 * ticket, first or renewed, is used: a world that may no longer look fetches nothing and sends nothing.</p>
 *
 * <p>While the lookup is open and unmatched it also keeps the ticket fresh: a new one is fetched a
 * minute before the old one runs out. If the relay still says the ticket ran out, one fresh ticket is
 * fetched and the look starts once more; a second time ends it solo.</p>
 *
 * <p>Everything here runs on the server thread: its own methods, {@link #tick} once a server tick, and
 * the fetch results, which come back through {@code toServer}. Nothing waits.</p>
 */
public final class LiveRoomTicketedLookup implements LiveRoomLookup {

    private static final Logger LOGGER = LoggerFactory.getLogger(LiveRoomTicketedLookup.class);

    /** A fetch that has said nothing for this long is given up on. Its own retries end well inside it. */
    static final long FETCH_WAIT_MS = 120_000;
    private static final long NEVER = Long.MAX_VALUE;

    /** The part of the link to the live room relay this needs. */
    public interface Link {
        /** Start the real lookup with this ticket. */
        LiveRoomLookup open(String ticket, LiveRoomListener listener);

        /** Carry on an open lookup with a newer ticket. */
        void renew(LiveRoomLookup open, String ticket);

        /** Did the relay stop this lookup because its ticket ran out? */
        boolean ticketRanOut(LiveRoomLookup ended);
    }

    private final String room;
    private final Function<BooleanSupplier, CompletableFuture<LiveRoomTicketFetcher.Outcome>> fetch;
    private final Supplier<String> refusal;
    private final Link link;
    private final Consumer<Runnable> toServer;
    private final LongSupplier clockMs;
    private final LiveRoomListener listener;
    private final LiveRoomListener forwarding = new Forwarding();

    private State state = State.LOOKING;
    private String reason = "";
    private LiveRoomLookup inner;
    private boolean inside;
    /** Read from the fetch's threads, to stop its retries. */
    private volatile boolean cancelled;
    private boolean fetching;
    private long fetchStartedAt;
    /** Goes up with every fetch started or given up on, so a late answer is not taken for a newer one. */
    private int fetchNumber;
    private long renewAt = NEVER;
    private boolean lookedAgain;

    /**
     * @param room     the room's name, for logs
     * @param fetch    start fetching a ticket; it is handed a "still wanted?" question to stop its retries
     * @param refusal  asked before a renewal and whenever a ticket lands: a few words when the world may no
     *                 longer look, else null
     * @param toServer run this on the server thread, soon
     * @param clockMs  the wall clock (unix ms): a ticket's end is a date
     */
    public LiveRoomTicketedLookup(String room,
                                  Function<BooleanSupplier, CompletableFuture<LiveRoomTicketFetcher.Outcome>> fetch,
                                  Supplier<String> refusal, Link link, Consumer<Runnable> toServer, LongSupplier clockMs,
                                  LiveRoomListener listener) {
        this.room = room;
        this.fetch = fetch;
        this.refusal = refusal;
        this.link = link;
        this.toServer = toServer;
        this.clockMs = clockMs;
        this.listener = listener;
    }

    /** Begin: ask for the first ticket. Call once, right after making it. */
    public LiveRoomTicketedLookup start() {
        beginFetch();
        return this;
    }

    /** Once a server tick: renew the ticket when it is due, and give up on a fetch that never answered. */
    public void tick() {
        if (over()) return;
        long now = clockMs.getAsLong();
        if (fetching) {
            if (now - fetchStartedAt >= FETCH_WAIT_MS) {
                fetchNumber++;
                fetching = false;
                landed(LiveRoomTicketFetcher.Outcome.none("no room ticket came in time"));
            }
            return;
        }
        if (inner != null && now >= renewAt && !inner.state().matched() && stillAllowed()) beginFetch();
    }

    /** True once this lookup can never be answered: the caller may look again. */
    public boolean over() {
        if (cancelled) return true;
        if (inner == null) return state == State.SOLO;
        State now = inner.state();
        return now == State.SOLO || now == State.PEER_GONE || now == State.CANCELLED;
    }

    @Override public State state() {
        if (cancelled) return State.CANCELLED;
        return inner != null ? inner.state() : state;
    }

    @Override public String reason() {
        return inner != null ? inner.reason() : reason;
    }

    @Override public LiveRoomSession session() {
        return cancelled || inner == null ? null : inner.session();
    }

    @Override public void inside(boolean now) {
        inside = now;
        if (inner != null) inner.inside(now);
    }

    @Override public void cancel() {
        if (cancelled) return;
        cancelled = true;
        if (inner != null) inner.cancel();
    }

    private void beginFetch() {
        fetching = true;
        fetchStartedAt = clockMs.getAsLong();
        int number = ++fetchNumber;
        CompletableFuture<LiveRoomTicketFetcher.Outcome> asked;
        try {
            asked = fetch.apply(() -> !cancelled);
        } catch (RuntimeException e) {
            asked = null;
        }
        if (asked == null) asked = CompletableFuture.completedFuture(LiveRoomTicketFetcher.Outcome.none("the ticket request could not start"));
        asked.whenComplete((outcome, error) -> toServer.accept(() -> {
            if (number != fetchNumber || !fetching) return;
            fetching = false;
            landed(error != null || outcome == null ? LiveRoomTicketFetcher.Outcome.none("the ticket request failed") : outcome);
        }));
    }

    private void landed(LiveRoomTicketFetcher.Outcome outcome) {
        if (cancelled) return;
        if (inner != null) {
            renewed(outcome);
            return;
        }
        if (!outcome.issued()) {
            solo(outcome.why());
            return;
        }
        if (!stillAllowed()) return;
        renewAt = clockMs.getAsLong() + LiveRoomTicketRoute.renewAfterMs(clockMs.getAsLong(), outcome.ticket().expiresAtMs());
        inner = link.open(outcome.ticket().text(), forwarding);
        inner.inside(inside);
    }

    private void renewed(LiveRoomTicketFetcher.Outcome outcome) {
        if (!outcome.issued()) {
            // The ticket in use still has about a minute. If it runs out first, the relay says so and one fresh look follows.
            renewAt = NEVER;
            LOGGER.info("[DungeonTrain] Live room: could not renew the room ticket for room '{}', {}", room, outcome.why());
            return;
        }
        if (!stillAllowed()) return;
        renewAt = clockMs.getAsLong() + LiveRoomTicketRoute.renewAfterMs(clockMs.getAsLong(), outcome.ticket().expiresAtMs());
        link.renew(inner, outcome.ticket().text());
    }

    /**
     * Ask the world's rules again. On a no the lookup is over: the open look, if any, is cancelled, no
     * ticket is fetched or used, and it ends solo with the rule's words.
     */
    private boolean stillAllowed() {
        String no = refusal.get();
        if (no == null) return true;
        if (cancelled) return false;   // whoever said no has already stopped this lookup
        if (inner != null) {
            inner.cancel();
            inner = null;
        }
        renewAt = NEVER;
        solo(no);
        return false;
    }

    private void solo(String why) {
        state = State.SOLO;
        reason = why;
        LOGGER.info("[DungeonTrain] Live room: not looking for room '{}', {}. The room stays a normal one.", room, why);
        listener.onLookup(this);
    }

    /** Hears the real lookup and passes it on as this one. */
    private final class Forwarding implements LiveRoomListener {
        @Override public void onLookup(LiveRoomLookup changed) {
            if (cancelled || changed != inner) return;
            if (changed.state() == State.SOLO && !lookedAgain && link.ticketRanOut(changed)) {
                lookedAgain = true;
                inner = null;
                renewAt = NEVER;
                beginFetch();
                return;
            }
            listener.onLookup(LiveRoomTicketedLookup.this);
        }

        @Override public void onPeerPoses(LiveRoomSession session, List<Pose> poses, long peerClock) {
            if (!cancelled) listener.onPeerPoses(session, poses, peerClock);
        }

        @Override public void onPeerEvent(LiveRoomSession session, LiveRoomEvent event, int number) {
            if (!cancelled) listener.onPeerEvent(session, event, number);
        }
    }
}
