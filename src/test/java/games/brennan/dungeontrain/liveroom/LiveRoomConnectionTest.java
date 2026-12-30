package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.liveroom.LiveRoomLookup.State;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.Pose;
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

    private static LiveRoomRequest request(String room, boolean freePlay) {
        return new LiveRoomRequest(room, "test-build", freePlay, 10, List.of(UUID.randomUUID()));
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
            LiveRoomLookup first = a.lookup(request("garden", false), heardA);
            assertTrue(until(() -> heardA.states.contains(State.NOBODY_YET), a),
                "the first world is told nobody yet; link: " + a.status() + ", loopback " + InetAddress.getLoopbackAddress());
            LiveRoomLookup second = b.lookup(request("garden", false), heardB);
            assertTrue(until(() -> first.state().matched() && second.state().matched(), a, b), "both are matched");
            assertEquals(State.MATCHED_HOST, first.state(), "the one that waited is the host");
            assertEquals(State.MATCHED_JOINER, second.state());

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

            second.session().leave();
            assertTrue(until(() -> first.state() == State.PEER_GONE, a, b), "the host is told the joiner left");
            assertFalse(first.reason().isEmpty());
        }
    }

    @Test
    @DisplayName("Ranked and Free Play worlds stamping the same room are not matched")
    void modesNeverMeet() throws Exception {
        try (StubRelay relay = new StubRelay();
             LiveRoomConnection ranked = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()));
             LiveRoomConnection freePlay = new LiveRoomConnection(new LiveRoomRelayAddress("127.0.0.1", relay.port()))) {
            Heard heardRanked = new Heard();
            Heard heardFree = new Heard();
            LiveRoomLookup one = ranked.lookup(request("garden", false), heardRanked);
            LiveRoomLookup two = freePlay.lookup(request("garden", true), heardFree);
            assertTrue(until(() -> one.state() == State.NOBODY_YET && two.state() == State.NOBODY_YET, ranked, freePlay));
            Thread.sleep(700);
            ranked.drain();
            freePlay.drain();
            assertEquals(State.NOBODY_YET, one.state());
            assertEquals(State.NOBODY_YET, two.state());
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
        LiveRoomLookup lookup = connection.lookup(request("garden", false), heard);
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
            LiveRoomLookup lookup = connection.lookup(request("garden", false), l -> {
                seen.add(l.state());
                throw new IllegalStateException("listener bug");
            });
            assertTrue(until(() -> seen.contains(State.NOBODY_YET), connection));
            assertEquals(State.NOBODY_YET, lookup.state());
        }
    }
}
