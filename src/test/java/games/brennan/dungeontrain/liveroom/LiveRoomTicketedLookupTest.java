package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.liveroom.LiveRoomLookup.State;
import games.brennan.dungeontrain.liveroom.LiveRoomTicketFetcher.Outcome;
import games.brennan.dungeontrain.liveroom.LiveRoomTicketFetcher.Ticket;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A lookup that fetches and renews its own ticket, with the fetch and the link played by hand. */
class LiveRoomTicketedLookupTest {

    private static final long LIFE_MS = 300_000;

    /** The real lookup, as the link would hand it back. */
    private static final class Inner implements LiveRoomLookup {
        final String ticket;
        final LiveRoomListener listener;
        State state = State.LOOKING;
        String reason = "";
        boolean inside;
        boolean cancelled;
        boolean ranOut;
        String renewedWith;

        Inner(String ticket, LiveRoomListener listener) {
            this.ticket = ticket;
            this.listener = listener;
        }

        @Override public State state() { return state; }

        @Override public String reason() { return reason; }

        @Override public LiveRoomSession session() { return null; }

        @Override public void inside(boolean now) { inside = now; }

        @Override public void cancel() { cancelled = true; }

        /** The link reports a change. */
        void becomes(State next, String why) {
            state = next;
            reason = why;
            listener.onLookup(this);
        }
    }

    private static final class Rig implements LiveRoomTicketedLookup.Link {
        long now = 1_798_623_168_000L;
        String refusal;
        final List<CompletableFuture<Outcome>> fetches = new ArrayList<>();
        final List<BooleanSupplier> wanted = new ArrayList<>();
        final List<Inner> opened = new ArrayList<>();
        final ArrayDeque<Runnable> server = new ArrayDeque<>();
        final List<State> heard = new ArrayList<>();
        final List<String> reasons = new ArrayList<>();
        final LiveRoomTicketedLookup lookup = new LiveRoomTicketedLookup("garden",
            stillWanted -> {
                wanted.add(stillWanted);
                CompletableFuture<Outcome> fetch = new CompletableFuture<>();
                fetches.add(fetch);
                return fetch;
            },
            () -> refusal, this, server::add, () -> now,
            changed -> {
                heard.add(changed.state());
                reasons.add(changed.reason());
            });

        @Override public LiveRoomLookup open(String ticket, LiveRoomListener listener) {
            Inner inner = new Inner(ticket, listener);
            opened.add(inner);
            return inner;
        }

        @Override public void renew(LiveRoomLookup open, String ticket) {
            ((Inner) open).renewedWith = ticket;
        }

        @Override public boolean ticketRanOut(LiveRoomLookup ended) {
            return ((Inner) ended).ranOut;
        }

        /** The newest fetch answers; the answer reaches the server thread. */
        void ticket(String text) {
            fetches.get(fetches.size() - 1).complete(Outcome.of(new Ticket(text, now + LIFE_MS)));
            drain();
        }

        void noTicket(String why) {
            fetches.get(fetches.size() - 1).complete(Outcome.none(why));
            drain();
        }

        void drain() {
            Runnable work;
            while ((work = server.poll()) != null) work.run();
        }

        void pass(long ms) {
            now += ms;
            lookup.tick();
            drain();
        }

        Inner inner() {
            return opened.get(opened.size() - 1);
        }
    }

    @Test
    @DisplayName("it is LOOKING at once; the real lookup starts when the ticket lands, already told who is inside")
    void ticketThenLook() {
        Rig rig = new Rig();
        rig.lookup.start();
        assertEquals(State.LOOKING, rig.lookup.state());
        assertTrue(rig.opened.isEmpty());
        assertTrue(rig.heard.isEmpty(), "no listener call before the fetch answers");
        rig.lookup.inside(true);

        rig.ticket("dtr1.first.sig");

        assertEquals(1, rig.opened.size());
        assertEquals("dtr1.first.sig", rig.inner().ticket);
        assertTrue(rig.inner().inside);
        assertFalse(rig.lookup.over());
    }

    @Test
    @DisplayName("the fetch's answer waits for the server thread")
    void answerWaitsForTheServerThread() {
        Rig rig = new Rig();
        rig.lookup.start();

        rig.fetches.get(0).complete(Outcome.of(new Ticket("dtr1.first.sig", rig.now + LIFE_MS)));
        assertTrue(rig.opened.isEmpty());

        rig.drain();
        assertEquals(1, rig.opened.size());
    }

    @Test
    @DisplayName("what the real lookup reports is passed on as this lookup")
    void passesOn() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first.sig");

        rig.inner().becomes(State.NOBODY_YET, "");
        rig.inner().becomes(State.MATCHED_HOST, "");
        rig.lookup.inside(true);
        rig.inner().becomes(State.PEER_GONE, "the other side left");

        assertEquals(List.of(State.NOBODY_YET, State.MATCHED_HOST, State.PEER_GONE), rig.heard);
        assertEquals("the other side left", rig.lookup.reason());
        assertTrue(rig.inner().inside);
        assertTrue(rig.lookup.over());
    }

    @Test
    @DisplayName("no ticket: solo, told once, with the reason, and nothing is ever opened")
    void noTicket() {
        Rig rig = new Rig();
        rig.lookup.start();

        rig.noTicket("the relay did not answer");

        assertEquals(State.SOLO, rig.lookup.state());
        assertEquals(List.of(State.SOLO), rig.heard);
        assertEquals(List.of("the relay did not answer"), rig.reasons);
        assertTrue(rig.opened.isEmpty());
        assertTrue(rig.lookup.over());
        rig.pass(600_000);
        assertEquals(1, rig.fetches.size());
        assertEquals(List.of(State.SOLO), rig.heard);
    }

    @Test
    @DisplayName("a fetch that fails outright is no ticket")
    void fetchFails() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.fetches.get(0).completeExceptionally(new IllegalStateException("boom"));
        rig.drain();

        assertEquals(State.SOLO, rig.lookup.state());
        assertEquals(List.of("the ticket request failed"), rig.reasons);
    }

    @Test
    @DisplayName("a gate that closed while the ticket was on its way: solo, and the ticket is never used")
    void gateClosedMeanwhile() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.refusal = "a rider is in Kid mode";

        rig.ticket("dtr1.first.sig");

        assertEquals(State.SOLO, rig.lookup.state());
        assertEquals(List.of("a rider is in Kid mode"), rig.reasons);
        assertTrue(rig.opened.isEmpty());
    }

    @Test
    @DisplayName("cancelled while the ticket is on its way: the fetch is told, nothing opens, the listener hears nothing")
    void cancelledWhileFetching() {
        Rig rig = new Rig();
        rig.lookup.start();
        assertTrue(rig.wanted.get(0).getAsBoolean());

        rig.lookup.cancel();
        assertFalse(rig.wanted.get(0).getAsBoolean());
        rig.ticket("dtr1.first.sig");

        assertEquals(State.CANCELLED, rig.lookup.state());
        assertTrue(rig.opened.isEmpty());
        assertTrue(rig.heard.isEmpty());
        assertTrue(rig.lookup.over());
        assertNull(rig.lookup.session());
    }

    @Test
    @DisplayName("cancel reaches the real lookup, and nothing it says afterwards is passed on")
    void cancelledWhileLooking() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first.sig");

        rig.lookup.cancel();
        rig.inner().becomes(State.MATCHED_HOST, "");

        assertTrue(rig.inner().cancelled);
        assertEquals(State.CANCELLED, rig.lookup.state());
        assertTrue(rig.heard.isEmpty());
    }

    @Test
    @DisplayName("a fetch that never answers is given up on, and a late answer is ignored")
    void fetchNeverAnswers() {
        Rig rig = new Rig();
        rig.lookup.start();

        rig.pass(LiveRoomTicketedLookup.FETCH_WAIT_MS - 1);
        assertEquals(State.LOOKING, rig.lookup.state());
        rig.pass(1);

        assertEquals(State.SOLO, rig.lookup.state());
        assertEquals(List.of("no room ticket came in time"), rig.reasons);
        rig.ticket("dtr1.late.sig");
        assertTrue(rig.opened.isEmpty());
        assertEquals(List.of(State.SOLO), rig.heard);
    }

    @Test
    @DisplayName("an open lookup gets a new ticket a minute before the old one runs out")
    void renews() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first.sig");
        rig.inner().becomes(State.NOBODY_YET, "");

        rig.pass(LIFE_MS - 60_000 - 1);
        assertEquals(1, rig.fetches.size());
        rig.pass(1);
        assertEquals(2, rig.fetches.size());
        rig.pass(1_000);
        assertEquals(2, rig.fetches.size(), "one renewal at a time");

        rig.ticket("dtr1.second.sig");
        assertEquals("dtr1.second.sig", rig.inner().renewedWith);
        assertEquals(1, rig.opened.size());
        assertEquals(List.of(State.NOBODY_YET), rig.heard);

        rig.pass(LIFE_MS - 60_000);
        assertEquals(3, rig.fetches.size());
    }

    @Test
    @DisplayName("a matched lookup is not renewed: the relay no longer needs the ticket")
    void matchedIsNotRenewed() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first.sig");
        rig.inner().becomes(State.MATCHED_JOINER, "");

        rig.pass(LIFE_MS * 2);

        assertEquals(1, rig.fetches.size());
    }

    @Test
    @DisplayName("a renewal that fails leaves the lookup open on its old ticket and is not asked for again")
    void renewalFails() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first.sig");
        rig.pass(LIFE_MS - 60_000);

        rig.noTicket("the relay did not answer");
        rig.pass(LIFE_MS);

        assertEquals(State.LOOKING, rig.lookup.state());
        assertNull(rig.inner().renewedWith);
        assertEquals(2, rig.fetches.size());
        assertTrue(rig.heard.isEmpty());
    }

    @Test
    @DisplayName("the relay says the ticket ran out: one fresh ticket, one new look, and the listener is not told solo")
    void ranOutLooksAgain() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first.sig");
        rig.lookup.inside(true);
        Inner first = rig.inner();

        first.ranOut = true;
        first.becomes(State.SOLO, "the room ticket has run out");

        assertEquals(State.LOOKING, rig.lookup.state());
        assertFalse(rig.lookup.over());
        assertTrue(rig.heard.isEmpty());
        assertEquals(2, rig.fetches.size());

        rig.ticket("dtr1.second.sig");
        assertEquals(2, rig.opened.size());
        assertEquals("dtr1.second.sig", rig.inner().ticket);
        assertTrue(rig.inner().inside);
    }

    @Test
    @DisplayName("a ticket that runs out a second time ends the lookup solo")
    void ranOutTwice() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first.sig");
        rig.inner().ranOut = true;
        rig.inner().becomes(State.SOLO, "the room ticket has run out");
        rig.ticket("dtr1.second.sig");

        rig.inner().ranOut = true;
        rig.inner().becomes(State.SOLO, "the room ticket has run out");

        assertEquals(State.SOLO, rig.lookup.state());
        assertEquals(List.of(State.SOLO), rig.heard);
        assertEquals(2, rig.fetches.size());
        assertTrue(rig.lookup.over());
    }

    @Test
    @DisplayName("no fresh ticket after one ran out: solo, with the fetch's reason")
    void ranOutAndNoFreshTicket() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first.sig");
        rig.inner().ranOut = true;
        rig.inner().becomes(State.SOLO, "the room ticket has run out");

        rig.noTicket("the relay is busy");

        assertEquals(State.SOLO, rig.lookup.state());
        assertEquals(List.of("the relay is busy"), rig.reasons);
        assertEquals(1, rig.opened.size());
    }

    @Test
    @DisplayName("any other refusal by the relay is solo at once, with no second fetch")
    void refusedForAnotherReason() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first.sig");

        rig.inner().becomes(State.SOLO, "the relay did not accept the room ticket");

        assertEquals(List.of(State.SOLO), rig.heard);
        assertEquals(1, rig.fetches.size());
        assertTrue(rig.lookup.over());
    }

    @Test
    @DisplayName("a gate that closed before a renewal is due: no ticket is fetched, the look is cancelled, solo with the rule")
    void gateClosedBeforeRenewal() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first");
        rig.inner().becomes(State.NOBODY_YET, "");
        rig.refusal = "a rider is in Free Play";
        rig.pass(LIFE_MS);
        assertEquals(1, rig.fetches.size(), "no renewal was asked for");
        assertTrue(rig.inner().cancelled);
        assertNull(rig.inner().renewedWith);
        assertEquals(State.SOLO, rig.lookup.state());
        assertEquals("a rider is in Free Play", rig.lookup.reason());
        assertTrue(rig.lookup.over());
        assertEquals(State.SOLO, rig.heard.get(rig.heard.size() - 1));
    }

    @Test
    @DisplayName("a gate that closed while a renewal was on its way: the new ticket is never used and the look is cancelled")
    void gateClosedWhileRenewing() {
        Rig rig = new Rig();
        rig.lookup.start();
        rig.ticket("dtr1.first");
        rig.inner().becomes(State.NOBODY_YET, "");
        rig.pass(LIFE_MS - 60_000);
        assertEquals(2, rig.fetches.size(), "the renewal is on its way");
        rig.refusal = "a rider is in Kid mode";
        rig.ticket("dtr1.second");
        assertNull(rig.inner().renewedWith, "the fresh ticket is never handed to the link");
        assertTrue(rig.inner().cancelled);
        assertEquals(State.SOLO, rig.lookup.state());
        assertEquals("a rider is in Kid mode", rig.lookup.reason());
        rig.pass(LIFE_MS);
        assertEquals(2, rig.fetches.size(), "and nothing is fetched afterwards");
    }
}
