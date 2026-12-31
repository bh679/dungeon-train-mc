package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.liveroom.LiveRoomLookup.State;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.Pose;
import games.brennan.dungeontrain.liveroom.wire.RoomResult;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Two real links over real UDP on loopback, through a stub relay in this process. */
@Timeout(30)
class LiveRoomConnectionTest {

    private static final class Heard implements LiveRoomListener {
        final List<State> states = new CopyOnWriteArrayList<>();
        final List<LiveRoomEvent> events = new CopyOnWriteArrayList<>();
        final List<List<Pose>> poses = new CopyOnWriteArrayList<>();
        final List<String> threads = new CopyOnWriteArrayList<>();

        @Override public void onLookup(LiveRoomLookup lookup) {
            states.add(lookup.state());
            threads.add(Thread.currentThread().getName());
        }

        @Override public void onPeerPoses(LiveRoomSession session, List<Pose> now, long peerClock) { poses.add(now); }

        @Override public void onPeerEvent(LiveRoomSession session, LiveRoomEvent event, int number) {
            events.add(event);
            threads.add(Thread.currentThread().getName());
        }
    }

    /** Each call is a different player: the relay never pairs a ticket with itself. */
    private static LiveRoomRequest request(String room, boolean allowed) {
        return request(room, allowed, "dtr1.player-" + UUID.randomUUID());
    }

    private static LiveRoomRequest request(String room, boolean allowed, String ticket) {
        return request(room, StubRelay.FIT, false, allowed, ticket);
    }

    /** A Ranked world, each call a different player. */
    private static LiveRoomRequest request(String room, LiveRoomFit fit, boolean inside) {
        return request(room, fit, inside, true, "dtr1.player-" + UUID.randomUUID());
    }

    private static LiveRoomRequest request(String room, LiveRoomFit fit, boolean inside, boolean allowed, String ticket) {
        return new LiveRoomRequest(room, "test-build", fit, LiveRoomStrength.carriage(10), List.of(UUID.randomUUID()), ticket,
            inside, () -> allowed);
    }

    /** Drain both, as two server threads would each tick, until {@code done} or 10 s. */
    private static boolean until(BooleanSupplier done, LiveRoomConnection... connections) throws InterruptedException {
        long end = System.nanoTime() + 10_000_000_000L;
        while (System.nanoTime() < end) {
            for (LiveRoomConnection connection : connections) connection.drain();
            if (done.getAsBoolean()) return true;
            Thread.sleep(5);
        }
        return false;
    }

    @Test
    @DisplayName("two worlds are matched as host and joiner and trade poses and a message, all heard on the draining thread")
    void twoWorldsMeet() throws Exception {
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection a = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()));
             LiveRoomConnection b = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            Heard heardA = new Heard();
            Heard heardB = new Heard();
            LiveRoomLookup first = a.lookup(request("garden", true), heardA);
            first.inside(true);
            assertTrue(until(() -> heardA.states.contains(State.NOBODY_YET), a),
                "the first world is told nobody yet; link: " + a.status() + ", loopback " + InetAddress.getLoopbackAddress());
            // A different room: any room can be joined, as long as a copy of it fits.
            LiveRoomLookup second = b.lookup(request("library", true), heardB);
            assertTrue(until(() -> first.state().matched() && second.state().matched(), a, b), "both are matched");
            assertEquals(State.MATCHED_HOST, first.state(), "the world that is inside its room is the host");
            assertEquals(State.MATCHED_JOINER, second.state());
            assertEquals(1, first.session().peers().size(), "each is told who the other is");
            assertEquals(0, first.session().side());
            assertEquals(1, second.session().side());

            Pose pose = Pose.of(0, 3.5, 1, 7.25, 45f, 0f, 0f, Pose.ON_GROUND, 2, 0);
            first.session().sendPoses(List.of(pose));
            assertTrue(first.session().sendEvent(new LiveRoomEvent.Chat(0, "hello from the host")));
            assertTrue(second.session().sendEvent(new LiveRoomEvent.Chat(0, "hello from the joiner")));
            assertTrue(until(() -> heardA.events.size() == 1 && heardB.events.size() == 1
                && heardB.poses.contains(List.of(pose)), a, b), "each hears the other");
            assertEquals(List.of(new LiveRoomEvent.Chat(0, "hello from the joiner")), heardA.events);
            assertEquals(List.of(new LiveRoomEvent.Chat(0, "hello from the host")), heardB.events);

            List<String> threads = new ArrayList<>(heardA.threads);
            threads.addAll(heardB.threads);
            assertTrue(threads.stream().allMatch(Thread.currentThread().getName()::equals),
                "listeners only ever run on the thread that drains: " + threads);

            LiveRoomSession hostSession = first.session();
            LiveRoomSession joinerSession = second.session();
            joinerSession.leave();
            assertTrue(until(() -> first.state() == State.PEER_GONE, a, b), "the host is told the joiner left");
            assertEquals("the other side left", first.reason(), "the relay took the LEAVE: it ended with the joiner's side key");

            RoomResult hostAccount = new RoomResult(30, 2, 0, RoomResult.ME, RoomResult.NOBODY, 10, 1, 0, false, false);
            RoomResult joinerAccount = new RoomResult(30, 1, 0, RoomResult.THEM, RoomResult.NOBODY, 12, 2, 0, false, false);
            hostSession.sendResult(hostAccount);
            joinerSession.sendResult(joinerAccount);
            assertTrue(until(() -> relay.results.size() >= 2, a, b), "both hand in their account of the room");
            assertTrue(relay.results.contains(hostAccount) && relay.results.contains(joinerAccount));
            assertEquals(0, relay.dropped.get(), "every LEAVE and RESULT ended with its own side's key");
            assertTrue(until(() -> a.status().contains("results taken 1") && b.status().contains("results taken 1"), a, b),
                "each world heard the relay take its result: " + a.status() + " / " + b.status());
        }
    }

    @Test
    @DisplayName("a ticket the relay refuses leaves the room solo, with the reason")
    void refusedTicket() throws Exception {
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection connection = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            Heard heard = new Heard();
            LiveRoomLookup lookup = connection.lookup(request("garden", true, StubRelay.BAD_TICKET), heard);
            assertTrue(until(() -> lookup.state() == State.SOLO, connection));
            assertTrue(lookup.reason().contains("ticket"), lookup.reason());
        }
    }

    @Test
    @DisplayName("the same player in two worlds is never matched with themself")
    void sameTicketNeverMeets() throws Exception {
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection a = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()));
             LiveRoomConnection b = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            LiveRoomLookup one = a.lookup(request("garden", true, "dtr1.same"), new Heard());
            LiveRoomLookup two = b.lookup(request("garden", true, "dtr1.same"), new Heard());
            assertTrue(until(() -> one.state() == State.NOBODY_YET && two.state() == State.NOBODY_YET, a, b));
            Thread.sleep(1_500);
            a.drain();
            b.drain();
            assertEquals(State.NOBODY_YET, one.state());
            assertEquals(State.NOBODY_YET, two.state());
        }
    }

    @Test
    @DisplayName("a world that may no longer look sends nothing, so a world at the same room is never matched with it")
    void notAllowedNeverMeets() throws Exception {
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection ranked = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()));
             LiveRoomConnection freePlay = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            Heard heardRanked = new Heard();
            Heard heardFree = new Heard();
            LiveRoomLookup one = ranked.lookup(request("garden", true), heardRanked);
            LiveRoomLookup two = freePlay.lookup(request("garden", false), heardFree);
            assertTrue(until(() -> one.state() == State.NOBODY_YET, ranked, freePlay));
            Thread.sleep(1_500);
            ranked.drain();
            freePlay.drain();
            assertEquals(State.NOBODY_YET, one.state());
            assertEquals(State.LOOKING, two.state(), "the relay never heard from it");
            assertTrue(freePlay.status().contains("sent 0"), freePlay.status());
        }
    }

    @Test
    @DisplayName("with no relay listening, lookup and close return at once and the room stays solo")
    void relayDown() throws Exception {
        int deadPort;
        try (DatagramSocket probe = new DatagramSocket(0, InetAddress.getByAddress(new byte[] {127, 0, 0, 1}))) {
            deadPort = probe.getLocalPort();
        }
        Heard heard = new Heard();
        long start = System.nanoTime();
        LiveRoomConnection connection = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", deadPort));
        LiveRoomLookup lookup = connection.lookup(request("garden", true), heard);
        long lookupMs = (System.nanoTime() - start) / 1_000_000;
        Thread.sleep(800);
        connection.drain();
        assertEquals(State.LOOKING, lookup.state());
        assertEquals(List.of(), heard.states);
        start = System.nanoTime();
        connection.close();
        long closeMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue(lookupMs < 500, "lookup took " + lookupMs + " ms");
        assertTrue(closeMs < 1_500, "close took " + closeMs + " ms");
        connection.close();
    }

    @Test
    @DisplayName("a listener that throws does not stop the next result")
    void listenerFailureContained() throws Exception {
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection connection = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            List<State> seen = new CopyOnWriteArrayList<>();
            LiveRoomLookup lookup = connection.lookup(request("garden", true), l -> {
                seen.add(l.state());
                throw new IllegalStateException("listener bug");
            });
            assertTrue(until(() -> seen.contains(State.NOBODY_YET), connection));
            assertEquals(State.NOBODY_YET, lookup.state());
        }
    }

    /** Both keep looking for a while and neither is matched. */
    private static void assertNeverMeet(LiveRoomConnection a, LiveRoomLookup one, LiveRoomConnection b, LiveRoomLookup two)
        throws InterruptedException {
        assertTrue(until(() -> one.state() == State.NOBODY_YET && two.state() == State.NOBODY_YET, a, b));
        Thread.sleep(1_500);
        a.drain();
        b.drain();
        assertEquals(State.NOBODY_YET, one.state());
        assertEquals(State.NOBODY_YET, two.state());
    }

    @Test
    @DisplayName("two worlds both outside their rooms are never matched, nor two both inside")
    void oneInsideOneOutside() throws Exception {
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection a = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()));
             LiveRoomConnection b = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            LiveRoomLookup one = a.lookup(request("garden", StubRelay.FIT, false), new Heard());
            LiveRoomLookup two = b.lookup(request("garden", StubRelay.FIT, false), new Heard());
            assertNeverMeet(a, one, b, two);
            one.inside(true);
            assertTrue(until(() -> one.state() == State.MATCHED_HOST && two.state() == State.MATCHED_JOINER, a, b),
                "one steps inside: its next LOOK says so, and they meet");
        }
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection a = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()));
             LiveRoomConnection b = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            // Inside from the very first LOOK, so there is no moment when only one of them is.
            LiveRoomLookup one = a.lookup(request("garden", StubRelay.FIT, true), new Heard());
            LiveRoomLookup two = b.lookup(request("garden", StubRelay.FIT, true), new Heard());
            assertNeverMeet(a, one, b, two);
        }
    }

    @Test
    @DisplayName("worlds whose carriage size or block list differ are never matched")
    void differentFitNeverMeets() throws Exception {
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection a = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()));
             LiveRoomConnection b = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()));
             LiveRoomConnection c = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            LiveRoomLookup host = a.lookup(request("garden", new LiveRoomFit(9, 7, 7, 1), true), new Heard());
            LiveRoomLookup wider = b.lookup(request("garden", new LiveRoomFit(9, 9, 7, 1), false), new Heard());
            assertNeverMeet(a, host, b, wider);
            LiveRoomLookup otherBlocks = c.lookup(request("garden", new LiveRoomFit(9, 7, 7, 2), false), new Heard());
            assertNeverMeet(a, host, c, otherBlocks);
            assertEquals(State.NOBODY_YET, wider.state());
        }
    }

    @Test
    @DisplayName("the relay says this world is not Ranked: solo, and it stops asking")
    void notRankedStopsLooking() throws Exception {
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection connection = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            Heard heard = new Heard();
            LiveRoomLookup lookup = connection.lookup(request("garden", true, StubRelay.NOT_RANKED_TICKET), heard);
            assertTrue(until(() -> lookup.state() == State.SOLO, connection));
            assertTrue(lookup.reason().contains("not Ranked"), lookup.reason());
            String then = connection.status();
            Thread.sleep(1_500);
            assertEquals(then, connection.status(), "nothing more is sent");
        }
    }

    @Test
    @DisplayName("after the other side leaves, a host still inside looks again and a third world joins it")
    void hostIsJoinedAgain() throws Exception {
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection a = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()));
             LiveRoomConnection b = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()));
             LiveRoomConnection c = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            LiveRoomRequest hostRequest = request("garden", StubRelay.FIT, true);
            LiveRoomLookup host = a.lookup(hostRequest, new Heard());
            LiveRoomLookup firstGuest = b.lookup(request("library", StubRelay.FIT, false), new Heard());
            assertTrue(until(() -> host.state() == State.MATCHED_HOST && firstGuest.state() == State.MATCHED_JOINER, a, b));
            firstGuest.session().leave();
            assertTrue(until(() -> host.state() == State.PEER_GONE, a, b));

            LiveRoomLookup again = a.lookup(hostRequest, new Heard());
            LiveRoomLookup secondGuest = c.lookup(request("cellar", StubRelay.FIT, false), new Heard());
            assertTrue(until(() -> again.state() == State.MATCHED_HOST && secondGuest.state() == State.MATCHED_JOINER, a, c),
                "the new look went out already inside, so the host hosts again");
            assertEquals(State.PEER_GONE, host.state(), "the ended lookup stays ended");
            assertEquals(0, relay.dropped.get());
        }
    }
}
