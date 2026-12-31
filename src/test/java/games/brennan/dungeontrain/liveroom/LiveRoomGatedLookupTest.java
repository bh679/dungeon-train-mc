package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.liveroom.LiveRoomGates.Rider;
import games.brennan.dungeontrain.liveroom.LiveRoomGates.Verdict;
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

/**
 * The gate kept true for the whole life of a lookup: the real gate table over riders who come and go,
 * and a lookup that fetches its own ticket underneath, with the fetch and the link played by hand.
 */
class LiveRoomGatedLookupTest {

    private static final Rider RANKED = new Rider(false, true, false);
    private static final Rider FREE_PLAY = new Rider(false, true, true);
    private static final Rider KID = new Rider(true, true, false);
    private static final Rider NO_CONSENT = new Rider(false, false, false);
    private static final long LIFE_MS = 300_000;

    /** The link's lookup, as it would be handed back. */
    private static final class Inner implements LiveRoomLookup {
        final LiveRoomListener listener;
        State state = State.LOOKING;
        boolean cancelled;
        String renewedWith;

        Inner(LiveRoomListener listener) {
            this.listener = listener;
        }

        @Override public State state() { return state; }

        @Override public String reason() { return ""; }

        @Override public LiveRoomSession session() { return null; }

        @Override public void inside(boolean now) { }

        @Override public void cancel() {
            cancelled = true;
            state = State.CANCELLED;
        }
    }

    /** A world: its riders, whether it is off-record, a ticket fetch and a link, all turned by hand. */
    private static final class Rig implements LiveRoomTicketedLookup.Link {
        long now = 1_798_623_168_000L;
        boolean offRecord;
        final List<Rider> riders = new ArrayList<>(List.of(RANKED));
        int gateAsked;
        final List<CompletableFuture<Outcome>> fetches = new ArrayList<>();
        final List<BooleanSupplier> wanted = new ArrayList<>();
        final List<Inner> opened = new ArrayList<>();
        final ArrayDeque<Runnable> server = new ArrayDeque<>();
        final List<State> heard = new ArrayList<>();
        BooleanSupplier allowedForLink;
        LiveRoomTicketedLookup ticketed;
        final LiveRoomGatedLookup gated = new LiveRoomGatedLookup("garden", () -> {
            gateAsked++;
            return LiveRoomGates.check(offRecord, true, List.copyOf(riders));
        }, changed -> heard.add(changed.state()));

        Rig() {
            gated.start((allowed, to) -> {
                allowedForLink = allowed;
                ticketed = new LiveRoomTicketedLookup("garden", stillWanted -> {
                    wanted.add(stillWanted);
                    CompletableFuture<Outcome> fetch = new CompletableFuture<>();
                    fetches.add(fetch);
                    return fetch;
                }, gated::refusal, this, server::add, () -> now, to);
                return ticketed.start();
            });
        }

        @Override public LiveRoomLookup open(String ticket, LiveRoomListener listener) {
            Inner inner = new Inner(listener);
            opened.add(inner);
            return inner;
        }

        @Override public void renew(LiveRoomLookup open, String ticket) {
            ((Inner) open).renewedWith = ticket;
        }

        @Override public boolean ticketRanOut(LiveRoomLookup ended) {
            return false;
        }

        void ticket(String text) {
            fetches.get(fetches.size() - 1).complete(Outcome.of(new Ticket(text, now + LIFE_MS)));
            drain();
        }

        void drain() {
            Runnable work;
            while ((work = server.poll()) != null) work.run();
        }

        /** One server tick, {@code ms} later: results, the gate, then ticket renewal, as the game does. */
        void tick(long ms) {
            now += ms;
            drain();
            gated.tick();
            if (!ticketed.over()) ticketed.tick();
            drain();
        }

        Inner inner() {
            return opened.get(opened.size() - 1);
        }

        void becomes(State next) {
            inner().state = next;
            inner().listener.onLookup(inner());
        }
    }

    @Test
    @DisplayName("a Ranked party looks; the gate is asked on every tick while the lookup is open, and not after it is over")
    void askedEveryTick() {
        Rig rig = new Rig();
        rig.riders.add(RANKED);
        int before = rig.gateAsked;
        rig.tick(50);
        rig.tick(50);
        rig.tick(50);
        assertEquals(before + 3, rig.gateAsked);
        assertEquals(State.LOOKING, rig.gated.state());
        assertTrue(rig.allowedForLink.getAsBoolean());

        rig.gated.cancel();
        int after = rig.gateAsked;
        rig.tick(50);
        assertEquals(after, rig.gateAsked);
        assertEquals(State.CANCELLED, rig.gated.state());
        assertEquals(List.of(), rig.heard, "cancel is never reported");
    }

    @Test
    @DisplayName("the gate closing while the first ticket is on its way: the fetch is told to stop, nothing opens, GATE_CLOSED once")
    void closedDuringTicketFetch() {
        Rig rig = new Rig();
        assertEquals(1, rig.fetches.size());
        assertTrue(rig.wanted.get(0).getAsBoolean());

        rig.riders.set(0, FREE_PLAY);
        rig.tick(50);
        assertEquals(State.GATE_CLOSED, rig.gated.state());
        assertEquals(Verdict.FREE_PLAY.why(), rig.gated.reason());
        assertFalse(rig.wanted.get(0).getAsBoolean(), "the fetch makes no further relay call");
        assertFalse(rig.allowedForLink.getAsBoolean());

        rig.ticket("dtr1.late");
        rig.tick(50);
        assertTrue(rig.opened.isEmpty(), "a ticket that still lands is never used");
        assertEquals(1, rig.fetches.size());
        assertEquals(List.of(State.GATE_CLOSED), rig.heard);
        assertTrue(rig.gated.over());
    }

    @Test
    @DisplayName("the gate is asked again as the ticket lands, before any look goes out")
    void askedWhenTheTicketLands() {
        Rig rig = new Rig();
        rig.riders.add(KID);   // joined since the last tick
        rig.ticket("dtr1.first");
        assertTrue(rig.opened.isEmpty());
        assertEquals(State.GATE_CLOSED, rig.gated.state());
        assertEquals(Verdict.KID_MODE.why(), rig.gated.reason());
        assertEquals(List.of(State.GATE_CLOSED), rig.heard);
    }

    @Test
    @DisplayName("a rider joining the train mid-look is seen by the same tick: Kid mode, Free Play or no consent each close it")
    void riderJoinsMidLook() {
        for (Rider joiner : List.of(KID, FREE_PLAY, NO_CONSENT)) {
            Rig rig = new Rig();
            rig.ticket("dtr1.first");
            rig.becomes(State.NOBODY_YET);
            rig.tick(50);
            assertEquals(State.NOBODY_YET, rig.gated.state());

            rig.riders.add(joiner);
            rig.tick(50);
            assertEquals(State.GATE_CLOSED, rig.gated.state(), joiner.toString());
            assertTrue(rig.inner().cancelled, "the look is dropped");
            assertEquals(List.of(State.NOBODY_YET, State.GATE_CLOSED), rig.heard);
        }
    }

    @Test
    @DisplayName("a Ranked rider joining changes nothing; the last rider leaving the train closes it")
    void ridersComeAndGo() {
        Rig rig = new Rig();
        rig.ticket("dtr1.first");
        rig.riders.add(RANKED);
        rig.tick(50);
        assertEquals(State.LOOKING, rig.gated.state());
        rig.riders.clear();
        rig.tick(50);
        assertEquals(State.GATE_CLOSED, rig.gated.state());
        assertEquals(Verdict.NO_RIDERS.why(), rig.gated.reason());
    }

    @Test
    @DisplayName("the world going off-record mid-look closes it")
    void offRecordMidLook() {
        Rig rig = new Rig();
        rig.ticket("dtr1.first");
        rig.offRecord = true;
        rig.tick(50);
        assertEquals(State.GATE_CLOSED, rig.gated.state());
        assertEquals(Verdict.OFF_RECORD_WORLD.why(), rig.gated.reason());
        assertTrue(rig.inner().cancelled);
    }

    @Test
    @DisplayName("the gate closing before a renewal: no ticket is fetched and the look is dropped")
    void closedBeforeRenewal() {
        Rig rig = new Rig();
        rig.ticket("dtr1.first");
        rig.becomes(State.NOBODY_YET);
        rig.riders.set(0, FREE_PLAY);
        rig.tick(LIFE_MS);   // the renewal is long due in this very tick
        assertEquals(1, rig.fetches.size());
        assertEquals(State.GATE_CLOSED, rig.gated.state());
        assertTrue(rig.inner().cancelled);
    }

    @Test
    @DisplayName("the gate closing while a renewal is on its way: the fresh ticket is never handed to the link")
    void closedWhileRenewing() {
        Rig rig = new Rig();
        rig.ticket("dtr1.first");
        rig.becomes(State.NOBODY_YET);
        rig.tick(LIFE_MS - 60_000);
        assertEquals(2, rig.fetches.size());
        rig.riders.add(KID);
        rig.ticket("dtr1.second");   // lands before the next tick
        assertNull(rig.inner().renewedWith);
        assertEquals(State.GATE_CLOSED, rig.gated.state());
        assertEquals(List.of(State.NOBODY_YET, State.GATE_CLOSED), rig.heard);
    }

    @Test
    @DisplayName("a match reported by the link is never passed on once the gate has closed")
    void matchNotPassedOn() {
        Rig rig = new Rig();
        rig.ticket("dtr1.first");
        rig.riders.set(0, FREE_PLAY);
        rig.becomes(State.MATCHED_HOST);
        assertEquals(State.GATE_CLOSED, rig.gated.state());
        assertNull(rig.gated.session());
        assertTrue(rig.inner().cancelled, "the match is left");
        assertEquals(List.of(State.GATE_CLOSED), rig.heard);
    }

    @Test
    @DisplayName("rules that cannot be read count as a no")
    void unreadableRules() {
        List<State> heard = new ArrayList<>();
        boolean[] broken = {false};
        LiveRoomGatedLookup gated = new LiveRoomGatedLookup("garden", () -> {
            if (broken[0]) throw new IllegalStateException("no server");
            return Verdict.ALLOWED;
        }, changed -> heard.add(changed.state()));
        Inner[] inner = new Inner[1];
        gated.start((allowed, to) -> inner[0] = new Inner(to));
        gated.tick();
        assertEquals(State.LOOKING, gated.state());
        broken[0] = true;
        gated.tick();
        assertEquals(State.GATE_CLOSED, gated.state());
        assertEquals(Verdict.UNKNOWN.why(), gated.reason());
        assertTrue(inner[0].cancelled);
        assertEquals(List.of(State.GATE_CLOSED), heard);
    }

    @Test
    @DisplayName("an ending the link reports (solo, peer gone) is passed on as it is, without asking")
    void endingsPassThrough() {
        Rig rig = new Rig();
        rig.ticket("dtr1.first");
        int asked = rig.gateAsked;
        rig.becomes(State.PEER_GONE);
        assertEquals(asked, rig.gateAsked);
        assertEquals(State.PEER_GONE, rig.gated.state());
        assertTrue(rig.gated.over());
        assertEquals(List.of(State.PEER_GONE), rig.heard);
    }

    /** A gated lookup over a hand-turned inner one, with a restart that counts its calls. */
    private static final class AgainRig {
        final List<LiveRoomLookup> restarted = new ArrayList<>();
        final List<State> heard = new ArrayList<>();
        Inner inner;
        final LiveRoomGatedLookup gated = new LiveRoomGatedLookup("garden", () -> LiveRoomGates.Verdict.ALLOWED,
            changed -> heard.add(changed.state()), () -> {
                LiveRoomLookup next = new Inner(changed -> { });
                restarted.add(next);
                return next;
            });

        AgainRig() {
            gated.start((allowed, to) -> inner = new Inner(to));
        }

        void becomes(State next) {
            inner.state = next;
            inner.listener.onLookup(inner);
        }
    }

    @Test
    @DisplayName("look again: only after PEER_GONE, once, and the same new lookup comes back each time")
    void againAfterPeerGone() {
        AgainRig rig = new AgainRig();
        rig.becomes(State.MATCHED_HOST);
        rig.becomes(State.PEER_GONE);
        LiveRoomLookup next = rig.gated.again();
        assertEquals(1, rig.restarted.size());
        assertSame(rig.restarted.get(0), next);
        assertSame(next, rig.gated.again(), "asked twice, the same one");
        assertEquals(1, rig.restarted.size());
        assertEquals(State.PEER_GONE, rig.gated.state(), "the ended lookup stays ended");
    }

    @Test
    @DisplayName("look again does nothing while a lookup or a match is still open, or after any other ending")
    void againOnlyAfterPeerGone() {
        for (State open : List.of(State.LOOKING, State.NOBODY_YET, State.MATCHED_HOST, State.MATCHED_JOINER, State.SOLO)) {
            AgainRig rig = new AgainRig();
            if (open != State.LOOKING) rig.becomes(open);
            assertSame(rig.gated, rig.gated.again(), "in " + open);
            assertEquals(0, rig.restarted.size(), "nothing is opened in " + open);
            assertFalse(rig.inner.cancelled, "and the open one is left alone in " + open);
        }
        AgainRig cancelled = new AgainRig();
        cancelled.gated.cancel();
        assertSame(cancelled.gated, cancelled.gated.again());
        assertEquals(0, cancelled.restarted.size());

        LiveRoomGates.Verdict[] verdict = {LiveRoomGates.Verdict.ALLOWED};
        List<LiveRoomLookup> restarted = new ArrayList<>();
        LiveRoomGatedLookup closed = new LiveRoomGatedLookup("garden", () -> verdict[0], changed -> { }, () -> {
            restarted.add(null);
            return null;
        });
        closed.start((allowed, to) -> new Inner(to));
        verdict[0] = LiveRoomGates.Verdict.FREE_PLAY;
        closed.tick();
        assertEquals(State.GATE_CLOSED, closed.state());
        assertSame(closed, closed.again(), "a world that may no longer share a room does not look again");
        assertEquals(0, restarted.size());

        LiveRoomGatedLookup noRestart = new LiveRoomGatedLookup("garden", () -> LiveRoomGates.Verdict.ALLOWED, changed -> { });
        Inner[] inner = {null};
        noRestart.start((allowed, to) -> inner[0] = new Inner(to));
        inner[0].state = State.PEER_GONE;
        assertSame(noRestart, noRestart.again(), "with no way to restart, it is itself");
    }

    @Test
    @DisplayName("a lookup told a player is inside before it starts hands that on, and says so when asked")
    void insideBeforeStart() {
        LiveRoomGatedLookup gated = new LiveRoomGatedLookup("garden", () -> LiveRoomGates.Verdict.ALLOWED, changed -> { });
        assertFalse(gated.isInside());
        gated.inside(true);
        boolean[] atOpen = {false};
        gated.start((allowed, to) -> {
            atOpen[0] = gated.isInside();
            return new Inner(to);
        });
        assertTrue(atOpen[0], "the request made as it opens can already say inside");
    }
}
