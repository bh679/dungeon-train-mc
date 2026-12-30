package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.liveroom.LiveRoomLookup.State;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;
import games.brennan.dungeontrain.liveroom.wire.Pose;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The link's logic with a hand-turned clock and no socket. */
class LiveRoomLinkTest {

    private static final long SESSION = 0x0102030405060708L;
    private static final Pose HERE = new Pose(0, 128, 0, 256, 0, 0, 0, Pose.ON_GROUND, 0);

    /** Records what was sent; the test plays the relay. */
    private static final class FakeTransport implements LiveRoomTransport {
        boolean open;
        boolean failOpen;
        boolean failSend;
        int opens;
        final List<ByteBuffer> sent = new ArrayList<>();

        @Override public void open(String host, int port, Consumer<ByteBuffer> onPacket) throws IOException {
            opens++;
            if (failOpen) throw new IOException("no route");
            open = true;
        }

        @Override public boolean isOpen() { return open; }

        @Override public void send(ByteBuffer packet) throws IOException {
            if (failSend) throw new IOException("send failed");
            sent.add(packet);
        }

        @Override public void close() { open = false; }

        <T extends LiveRoomWire.Message> List<T> sent(Class<T> type) {
            return sent.stream().map(LiveRoomWire::decode).filter(type::isInstance).map(type::cast).toList();
        }
    }

    private static final class Heard implements LiveRoomListener {
        final List<State> states = new ArrayList<>();
        final List<LiveRoomEvent> events = new ArrayList<>();
        final List<Integer> numbers = new ArrayList<>();
        final List<List<Pose>> poses = new ArrayList<>();

        @Override public void onLookup(LiveRoomLookup lookup) { states.add(lookup.state()); }

        @Override public void onPeerPoses(LiveRoomSession session, List<Pose> now, long peerClock) { poses.add(now); }

        @Override public void onPeerEvent(LiveRoomSession session, LiveRoomEvent event, int number) {
            events.add(event);
            numbers.add(number);
        }
    }

    /** One world: a link, its fake socket, its clock and what its listener heard. */
    private static final class World {
        long now = 10_000;
        final FakeTransport transport = new FakeTransport();
        final ArrayDeque<Runnable> results = new ArrayDeque<>();
        final Heard heard = new Heard();
        final LiveRoomLink link = new LiveRoomLink(transport, "relay.test", 1, () -> now,
            (work, mayDrop) -> results.add(work), Runnable::run, new byte[LiveRoomWire.TICKET_BYTES]);

        LiveRoomLookup look() {
            LiveRoomLookup lookup = link.lookup(new LiveRoomRequest("garden", "v1", false, 42,
                List.of(UUID.randomUUID(), UUID.randomUUID())), heard);
            drain();
            return lookup;
        }

        /** Let {@code ms} pass, ticking every 10 ms as the real worker does. */
        void pass(long ms) {
            for (long end = now + ms; now < end; ) {
                now += 10;
                link.tick();
            }
            drain();
        }

        void receive(ByteBuffer packet) {
            link.onPacket(packet);
            drain();
        }

        void drain() {
            Runnable result;
            while ((result = results.poll()) != null) result.run();
        }

        LiveRoomLookup matched(int side) {
            LiveRoomLookup lookup = look();
            receive(LiveRoomWire.matched(new LiveRoomWire.Matched(SESSION, side, 1, 99)));
            return lookup;
        }
    }

    private static ByteBuffer peerState(int side, int counter, int ack, List<Pose> poses, List<LiveRoomWire.RawEvent> events) {
        return LiveRoomWire.state(new LiveRoomWire.State(SESSION, side, counter, 0, ack, poses, events));
    }

    private static LiveRoomWire.RawEvent chat(int number, String text) {
        return new LiveRoomWire.RawEvent(number, LiveRoomEvent.KIND_CHAT, LiveRoomEvent.encode(new LiveRoomEvent.Chat(0, text)));
    }

    @Test
    @DisplayName("looking sends JOIN at once and every 300 ms, with the keys the relay pairs on")
    void looking() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        assertEquals(State.LOOKING, lookup.state());
        assertEquals(1, world.transport.sent(LiveRoomWire.Join.class).size());
        world.pass(900);
        List<LiveRoomWire.Join> joins = world.transport.sent(LiveRoomWire.Join.class);
        assertEquals(4, joins.size());
        LiveRoomRequest same = new LiveRoomRequest("garden", "v1", false, 0, List.of());
        assertEquals(same.buildKey(), joins.get(0).build());
        assertEquals(same.roomSetKey(), joins.get(0).roomSet());
        assertEquals(List.of(42, 2), joins.get(0).keys(), "carriage, then party size");
        assertEquals(List.of(), world.heard.states, "nothing to report until the relay answers");
    }

    @Test
    @DisplayName("the relay's QUEUED is reported once as nobody yet")
    void nobodyYet() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        world.receive(LiveRoomWire.queued());
        world.receive(LiveRoomWire.queued());
        assertEquals(List.of(State.NOBODY_YET), world.heard.states);
        assertEquals(State.NOBODY_YET, lookup.state());
        assertNull(lookup.session());
    }

    @Test
    @DisplayName("a silent relay is asked more slowly: 1 s, 2 s, 4 s apart, and at full pace again once it answers")
    void silentRelayBacksOff() {
        World world = new World();
        world.look();
        world.pass(1_990);
        assertEquals(7, world.transport.sent(LiveRoomWire.Join.class).size(), "0 to 1800 ms, every 300");
        world.pass(8_000);
        assertEquals(7 + 4, world.transport.sent(LiveRoomWire.Join.class).size(), "2100, 3100, 5100, 9100 ms");
        world.receive(LiveRoomWire.queued());
        int before = world.transport.sent(LiveRoomWire.Join.class).size();
        world.pass(1_500);
        int after = world.transport.sent(LiveRoomWire.Join.class).size();
        assertTrue(after - before >= 4, "back to every 300 ms after an answer, got " + (after - before));
    }

    @Test
    @DisplayName("a socket that will not open is retried at 1 s, 2 s, 4 s and the lookup stays open")
    void openFailureBacksOff() {
        World world = new World();
        world.transport.failOpen = true;
        LiveRoomLookup lookup = world.look();
        world.pass(6_990);
        assertEquals(3, world.transport.opens, "at 0, 1 s and 3 s; the next is at 7 s");
        assertEquals(0, world.transport.sent.size());
        assertEquals(State.LOOKING, lookup.state());
        world.transport.failOpen = false;
        world.pass(20);
        assertEquals(4, world.transport.opens);
        assertEquals(1, world.transport.sent(LiveRoomWire.Join.class).size());
    }

    @Test
    @DisplayName("a send that fails closes the socket, which is reopened after a wait")
    void sendFailureReopens() {
        World world = new World();
        world.look();
        world.transport.failSend = true;
        world.pass(300);
        assertFalse(world.transport.open);
        world.transport.failSend = false;
        world.pass(990);
        assertEquals(1, world.transport.opens);
        world.pass(400);
        assertEquals(2, world.transport.opens);
        assertTrue(world.transport.open);
    }

    @Test
    @DisplayName("side A is the host, side B the joiner")
    void matchedRoles() {
        World host = new World();
        LiveRoomLookup asHost = host.matched(LiveRoomWire.SIDE_HOST);
        assertEquals(List.of(State.MATCHED_HOST), host.heard.states);
        assertTrue(asHost.session().host());
        assertEquals(1, asHost.session().room());
        assertEquals(99, asHost.session().seed());

        World joiner = new World();
        LiveRoomLookup asJoiner = joiner.matched(LiveRoomWire.SIDE_JOINER);
        assertEquals(List.of(State.MATCHED_JOINER), joiner.heard.states);
        assertFalse(asJoiner.session().host());
        assertTrue(asJoiner.session().open());
    }

    @Test
    @DisplayName("a repeated MATCHED changes nothing")
    void matchedTwice() {
        World world = new World();
        world.matched(0);
        world.receive(LiveRoomWire.matched(new LiveRoomWire.Matched(SESSION, 0, 1, 99)));
        assertEquals(List.of(State.MATCHED_HOST), world.heard.states);
        assertEquals(0, world.transport.sent(LiveRoomWire.Leave.class).size());
    }

    @Test
    @DisplayName("once matched, state goes out 20 times a second with the newest poses, and JOIN stops")
    void stateHeartbeat() {
        World world = new World();
        LiveRoomLookup lookup = world.matched(0);
        int joins = world.transport.sent(LiveRoomWire.Join.class).size();
        lookup.session().sendPoses(List.of(HERE));
        for (int i = 0; i < 10; i++) {
            world.receive(peerState(1, i, 0, List.of(), List.of()));
            world.pass(100);
        }
        List<LiveRoomWire.State> states = world.transport.sent(LiveRoomWire.State.class);
        assertTrue(states.size() >= 20 && states.size() <= 22, "about 20 in a second, got " + states.size());
        LiveRoomWire.State last = states.get(states.size() - 1);
        assertEquals(SESSION, last.session());
        assertEquals(0, last.side());
        assertEquals(List.of(HERE), last.poses());
        assertEquals(states.size() - 1, last.counter(), "each packet counts up by one");
        assertEquals(joins, world.transport.sent(LiveRoomWire.Join.class).size());
    }

    @Test
    @DisplayName("an event crosses once and in order, however often it is repeated, and stops riding when acked")
    void eventsCrossOnce() {
        World a = new World();
        World b = new World();
        LiveRoomSession fromA = a.matched(0).session();
        b.matched(1);

        assertTrue(fromA.sendEvent(new LiveRoomEvent.Chat(0, "one")));
        assertTrue(fromA.sendEvent(new LiveRoomEvent.Swing(0, true)));
        for (int round = 0; round < 5; round++) {
            a.pass(50);
            b.pass(50);
            carry(a, b);
            carry(b, a);
        }
        assertEquals(List.of(new LiveRoomEvent.Chat(0, "one"), new LiveRoomEvent.Swing(0, true)), b.heard.events);
        assertEquals(List.of(1, 2), b.heard.numbers);
        assertEquals(0, a.link.stats().eventsWaiting(), "acked, so no longer waiting");
        a.pass(50);
        assertEquals(List.of(), a.transport.sent(LiveRoomWire.State.class).get(0).events(), "acked, so no longer riding");
    }

    /** Hand every packet {@code from} has sent since the last carry to {@code to}. */
    private static void carry(World from, World to) {
        List<ByteBuffer> packets = new ArrayList<>(from.transport.sent);
        from.transport.sent.clear();
        for (ByteBuffer packet : packets) to.receive(packet.duplicate());
    }

    @Test
    @DisplayName("an unacked event rides every packet until the ack arrives")
    void unackedEventKeepsRiding() {
        World world = new World();
        LiveRoomSession session = world.matched(0).session();
        session.sendEvent(new LiveRoomEvent.Chat(0, "still here?"));
        for (int i = 0; i < 4; i++) {
            world.receive(peerState(1, i, 0, List.of(), List.of()));
            world.pass(50);
        }
        List<LiveRoomWire.State> states = world.transport.sent(LiveRoomWire.State.class);
        long carrying = states.stream().filter(s -> s.events().size() == 1 && s.events().get(0).number() == 1).count();
        assertTrue(carrying >= 4, "rode " + carrying + " packets");
        world.receive(peerState(1, 9, 1, List.of(), List.of()));
        world.transport.sent.clear();
        world.pass(50);
        assertEquals(List.of(), world.transport.sent(LiveRoomWire.State.class).get(0).events());
    }

    @Test
    @DisplayName("our ack follows what we have taken, so the other side can stop repeating")
    void acksWhatArrived() {
        World world = new World();
        world.matched(0);
        world.receive(peerState(1, 0, 0, List.of(), List.of(chat(1, "a"), chat(2, "b"))));
        world.transport.sent.clear();
        world.pass(50);
        assertEquals(2, world.transport.sent(LiveRoomWire.State.class).get(0).ack());
        assertEquals(2, world.heard.events.size());
    }

    @Test
    @DisplayName("a late packet's poses are never shown after a newer one's, but its events still count")
    void latePosesDropped() {
        World world = new World();
        world.matched(0);
        Pose newer = new Pose(0, 500, 0, 0, 0, 0, 0, 0, 0);
        world.receive(peerState(1, 5, 0, List.of(newer), List.of()));
        world.receive(peerState(1, 3, 0, List.of(HERE), List.of(chat(1, "late but whole"))));
        world.receive(peerState(1, 5, 0, List.of(HERE), List.of()));
        assertEquals(List.of(List.of(newer)), world.heard.poses);
        assertEquals(1, world.heard.events.size());
    }

    @Test
    @DisplayName("packets for another session, or echoing our own side, are ignored")
    void wrongSessionIgnored() {
        World world = new World();
        world.matched(0);
        world.receive(LiveRoomWire.state(new LiveRoomWire.State(SESSION + 1, 1, 0, 0, 0, List.of(HERE), List.of(chat(1, "x")))));
        world.receive(peerState(0, 0, 0, List.of(HERE), List.of(chat(1, "x"))));
        world.receive(LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(SESSION + 1, 0)));
        assertEquals(List.of(), world.heard.poses);
        assertEquals(List.of(), world.heard.events);
        assertEquals(List.of(State.MATCHED_HOST), world.heard.states);
    }

    @Test
    @DisplayName("an event that cannot be read is skipped and acked, and the next one still arrives")
    void unreadableEventSkipped() {
        World world = new World();
        world.matched(0);
        LiveRoomWire.RawEvent broken = new LiveRoomWire.RawEvent(1, LiveRoomEvent.KIND_LOOK, new byte[] {1, 2});
        world.receive(peerState(1, 0, 0, List.of(), List.of(broken, chat(2, "after"))));
        assertEquals(List.of(new LiveRoomEvent.Chat(0, "after")), world.heard.events);
        assertEquals(1, world.link.stats().malformed());
    }

    @Test
    @DisplayName("three seconds without a word and the other side is gone: reported once, session closed")
    void peerTimesOut() {
        World world = new World();
        LiveRoomLookup lookup = world.matched(0);
        LiveRoomSession session = lookup.session();
        world.pass(2_900);
        assertEquals(State.MATCHED_HOST, lookup.state());
        world.pass(200);
        assertEquals(List.of(State.MATCHED_HOST, State.PEER_GONE), world.heard.states);
        assertFalse(lookup.reason().isEmpty());
        assertNull(lookup.session());
        assertFalse(session.open());
        assertFalse(session.sendEvent(new LiveRoomEvent.Swing(0, false)));
        int states = world.transport.sent(LiveRoomWire.State.class).size();
        world.pass(1_000);
        assertEquals(states, world.transport.sent(LiveRoomWire.State.class).size(), "nothing more is sent");
        assertEquals(0, world.transport.sent(LiveRoomWire.Leave.class).size(), "the relay already knows");
    }

    @Test
    @DisplayName("the relay's PEER_GONE ends the match at once")
    void peerGonePacket() {
        World world = new World();
        LiveRoomLookup lookup = world.matched(1);
        world.receive(LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(SESSION, 0)));
        assertEquals(State.PEER_GONE, lookup.state());
        assertEquals("idle", world.link.stats().phase().toLowerCase());
    }

    @Test
    @DisplayName("after a match ends the world can look again")
    void lookAgain() {
        World world = new World();
        world.matched(0);
        world.receive(LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(SESSION, 0)));
        LiveRoomLookup again = world.look();
        assertEquals(State.LOOKING, again.state());
    }

    @Test
    @DisplayName("leaving says LEAVE three times and tells no listener")
    void leave() {
        World world = new World();
        LiveRoomLookup lookup = world.matched(1);
        LiveRoomSession session = lookup.session();
        session.leave();
        world.pass(100);
        List<LiveRoomWire.Leave> leaves = world.transport.sent(LiveRoomWire.Leave.class);
        assertEquals(3, leaves.size());
        assertEquals(new LiveRoomWire.Leave(SESSION, 1), leaves.get(0));
        assertEquals(State.CANCELLED, lookup.state());
        assertEquals(List.of(State.MATCHED_JOINER), world.heard.states);
        assertFalse(session.open());
        session.leave();
        world.pass(100);
        assertEquals(3, world.transport.sent(LiveRoomWire.Leave.class).size());
    }

    @Test
    @DisplayName("cancel stops the JOINs at once")
    void cancelStopsLooking() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        lookup.cancel();
        lookup.cancel();
        int joins = world.transport.sent(LiveRoomWire.Join.class).size();
        world.pass(2_000);
        assertEquals(joins, world.transport.sent(LiveRoomWire.Join.class).size());
        assertEquals(State.CANCELLED, lookup.state());
        assertEquals(List.of(), world.heard.states);
    }

    @Test
    @DisplayName("a match that arrives after cancel is answered with LEAVE and never reaches the listener")
    void lateMatchAfterCancel() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        lookup.cancel();
        world.transport.sent.clear();
        world.receive(LiveRoomWire.matched(new LiveRoomWire.Matched(SESSION, 1, 1, 5)));
        world.pass(100);
        assertEquals(List.of(), world.heard.states);
        assertEquals(State.CANCELLED, lookup.state());
        List<LiveRoomWire.Leave> leaves = world.transport.sent(LiveRoomWire.Leave.class);
        assertEquals(3, leaves.size());
        assertEquals(new LiveRoomWire.Leave(SESSION, 1), leaves.get(0));
        assertEquals(0, world.transport.sent(LiveRoomWire.State.class).size());
    }

    @Test
    @DisplayName("one lookup at a time: a second is told solo and the first carries on")
    void secondLookupIsSolo() {
        World world = new World();
        LiveRoomLookup first = world.look();
        Heard other = new Heard();
        LiveRoomLookup second = world.link.lookup(new LiveRoomRequest("library", "v1", false, 1, List.of()), other);
        world.drain();
        assertEquals(State.SOLO, second.state());
        assertEquals(List.of(State.SOLO), other.states);
        assertFalse(second.reason().isEmpty());
        assertEquals(State.LOOKING, first.state());
    }

    @Test
    @DisplayName("junk from the network is counted and nothing breaks")
    void junk() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        world.receive(ByteBuffer.allocate(3));
        world.receive(ByteBuffer.allocate(700));
        world.receive(ByteBuffer.wrap(new byte[] {99, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0}));
        world.receive(peerState(1, 0, 0, List.of(HERE), List.of()));
        assertEquals(3, world.link.stats().malformed());
        assertEquals(4, world.link.stats().received());
        assertEquals(State.LOOKING, lookup.state());
        assertEquals(List.of(), world.heard.poses);
    }

    @Test
    @DisplayName("an event too big to send is refused and the session carries on")
    void oversizedEventRefused() {
        World world = new World();
        LiveRoomSession session = world.matched(0).session();
        assertFalse(session.sendEvent(new LiveRoomEvent.Chat(0, "x".repeat(300))));
        assertTrue(session.sendEvent(new LiveRoomEvent.Chat(0, "fine")));
    }

    @Test
    @DisplayName("more than 16 players are cut to the 16 a packet holds")
    void posesCapped() {
        World world = new World();
        LiveRoomSession session = world.matched(0).session();
        List<Pose> crowd = new ArrayList<>();
        for (int i = 0; i < 20; i++) crowd.add(new Pose(i, 0, 0, 0, 0, 0, 0, 0, 0));
        session.sendPoses(crowd);
        world.transport.sent.clear();
        world.pass(60);
        assertEquals(16, world.transport.sent(LiveRoomWire.State.class).get(0).poses().size());
    }

    @Test
    @DisplayName("events too many for one packet go out over several, none lost, in order")
    void manyEventsSpill() {
        World a = new World();
        World b = new World();
        LiveRoomSession fromA = a.matched(0).session();
        b.matched(1);
        List<LiveRoomEvent> sent = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            LiveRoomEvent event = new LiveRoomEvent.Chat(0, i + ":" + "y".repeat(180));
            sent.add(event);
            assertTrue(fromA.sendEvent(event));
        }
        for (int round = 0; round < 20; round++) {
            a.pass(50);
            b.pass(50);
            carry(a, b);
            carry(b, a);
        }
        assertEquals(sent, b.heard.events);
    }

    @Test
    @DisplayName("shutdown leaves the match, says so three times and closes the socket")
    void shutdown() {
        World world = new World();
        LiveRoomLookup lookup = world.matched(0);
        assertNotNull(lookup.session());
        world.link.shutdown();
        world.drain();
        assertEquals(3, world.transport.sent(LiveRoomWire.Leave.class).size());
        assertFalse(world.transport.open);
        assertEquals(List.of(State.MATCHED_HOST), world.heard.states);
    }

    @Test
    @DisplayName("shutdown with nothing open is harmless")
    void shutdownIdle() {
        World world = new World();
        world.link.shutdown();
        assertEquals(0, world.transport.sent.size());
    }
}
