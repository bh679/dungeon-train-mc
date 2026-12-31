package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.liveroom.LiveRoomLookup.State;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;
import games.brennan.dungeontrain.liveroom.wire.Pose;
import games.brennan.dungeontrain.liveroom.wire.RoomResult;
import java.io.IOException;
import java.net.InetSocketAddress;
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
    private static final int LOOK_ID = 0x1234_5678;
    private static final String TICKET = "dtr1.body.signature";
    private static final InetSocketAddress LOBBY = new InetSocketAddress("127.0.0.1", 47311);
    private static final Pose HERE = new Pose(0, 128, 0, 256, 0, 0, 0, Pose.ON_GROUND, 0);
    private static final LiveRoomWire.Peer OTHER = new LiveRoomWire.Peer(new UUID(7, 9), "Other");
    private static final RoomResult RESULT = new RoomResult(60, 3, 1, RoomResult.ME, RoomResult.NOBODY, 42, 2, 0, false, false);

    /** Records what was sent and where; the test plays the relay. */
    private static final class FakeTransport implements LiveRoomTransport {
        boolean open;
        boolean failOpen;
        boolean failSend;
        int opens;
        InetSocketAddress alsoHearing;
        final List<ByteBuffer> sent = new ArrayList<>();
        final List<InetSocketAddress> sentTo = new ArrayList<>();

        @Override public InetSocketAddress open(String host, int port, Consumer<ByteBuffer> onPacket) throws IOException {
            opens++;
            if (failOpen) throw new IOException("no route");
            open = true;
            return LOBBY;
        }

        @Override public boolean isOpen() { return open; }

        @Override public void alsoHear(InetSocketAddress relay) { alsoHearing = relay; }

        @Override public void send(ByteBuffer packet, InetSocketAddress to) throws IOException {
            if (failSend) throw new IOException("send failed");
            sent.add(packet);
            sentTo.add(to);
        }

        @Override public void close() { open = false; }

        void clear() {
            sent.clear();
            sentTo.clear();
        }

        <T extends LiveRoomWire.Message> List<T> sent(Class<T> type) {
            return sent.stream().map(LiveRoomWire::decode).filter(type::isInstance).map(type::cast).toList();
        }

        /** Where every packet of {@code type} went. */
        List<InetSocketAddress> sentTo(Class<? extends LiveRoomWire.Message> type) {
            List<InetSocketAddress> out = new ArrayList<>();
            for (int i = 0; i < sent.size(); i++) {
                if (type.isInstance(LiveRoomWire.decode(sent.get(i)))) out.add(sentTo.get(i));
            }
            return out;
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
        /** May this world still look? What the link reads before every LOOK and on MATCHED. */
        volatile boolean allowed = true;
        final FakeTransport transport = new FakeTransport();
        final ArrayDeque<Runnable> results = new ArrayDeque<>();
        final Heard heard = new Heard();
        /** The id the next lookup gets. */
        int nextLookId = LOOK_ID;
        final LiveRoomLink link = new LiveRoomLink(transport, "relay.test", 1, () -> now,
            (work, mayDrop) -> results.add(work), Runnable::run, () -> nextLookId);

        LiveRoomLookup look() {
            return look(false);
        }

        /** @param inside a player is already in the room as the look opens */
        LiveRoomLookup look(boolean inside) {
            LiveRoomLookup lookup = link.lookup(new LiveRoomRequest("garden", "v1", StubRelay.FIT, LiveRoomStrength.carriage(42),
                List.of(UUID.randomUUID(), UUID.randomUUID()), TICKET, inside, () -> allowed), heard);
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

        /** Matched by the relay, hello not yet answered. Side 0 is the host here. */
        LiveRoomLookup arriving(int side) {
            LiveRoomLookup lookup = look();
            receive(matchedPacket(side, new byte[4], 0));
            return lookup;
        }

        /** Matched, and the relay has said both worlds are there. */
        LiveRoomLookup matched(int side) {
            LiveRoomLookup lookup = arriving(side);
            receive(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION, side, true)));
            return lookup;
        }
    }

    private static byte[] grant() {
        byte[] grant = new byte[LiveRoomWire.GRANT_BYTES];
        for (int i = 0; i < grant.length; i++) grant[i] = (byte) (i + 1);
        return grant;
    }

    /** What a LEAVE or RESULT of this world must end with: the last 16 bytes of its grant. */
    private static byte[] sideKey() {
        return java.util.Arrays.copyOfRange(grant(), LiveRoomWire.GRANT_BYTES - LiveRoomWire.SIDE_KEY_BYTES, LiveRoomWire.GRANT_BYTES);
    }

    private static ByteBuffer matchedPacket(int side, byte[] address, int port) {
        return matchedPacket(SESSION, LOOK_ID, side, address, port);
    }

    private static ByteBuffer matchedPacket(long session, int lookId, int side, byte[] address, int port) {
        return LiveRoomWire.matched(new LiveRoomWire.Matched(session, lookId, side,
            side == 0 ? LiveRoomWire.ROLE_HOST : LiveRoomWire.ROLE_JOINER, 1, address, port, 99, grant(), List.of(OTHER)));
    }

    private static ByteBuffer peerState(int side, int counter, int ack, List<Pose> poses, List<LiveRoomWire.RawEvent> events) {
        return LiveRoomWire.state(new LiveRoomWire.State(SESSION, side, counter, 0, ack, poses, events));
    }

    private static LiveRoomWire.RawEvent chat(int number, String text) {
        return new LiveRoomWire.RawEvent(number, LiveRoomEvent.KIND_CHAT, LiveRoomEvent.encode(new LiveRoomEvent.Chat(0, text)));
    }

    @Test
    @DisplayName("looking sends LOOK at once and every second, to the lobby, with what the relay pairs on")
    void looking() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        assertEquals(State.LOOKING, lookup.state());
        assertEquals(1, world.transport.sent(LiveRoomWire.Look.class).size());
        world.pass(3_000);
        List<LiveRoomWire.Look> looks = world.transport.sent(LiveRoomWire.Look.class);
        assertEquals(4, looks.size());
        LiveRoomRequest same = new LiveRoomRequest("garden", "v1", StubRelay.FIT, LiveRoomStrength.carriage(0), List.of(), "", false, () -> true);
        LiveRoomWire.Look first = looks.get(0);
        assertEquals(LOOK_ID, first.lookId());
        assertEquals(same.buildKey(), first.build());
        assertEquals(same.roomKey(), first.room());
        assertFalse(first.inside());
        assertEquals(42, first.carriage());
        assertEquals(2, first.players());
        assertEquals(TICKET, first.ticket());
        assertTrue(world.transport.sentTo.stream().allMatch(LOBBY::equals));
        assertEquals(List.of(), world.heard.states, "nothing to report until the relay answers");
    }

    @Test
    @DisplayName("stepping inside the room shows in the next LOOK")
    void insideFlag() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        lookup.inside(true);
        world.pass(1_000);
        List<LiveRoomWire.Look> looks = world.transport.sent(LiveRoomWire.Look.class);
        assertFalse(looks.get(0).inside());
        assertTrue(looks.get(1).inside());
    }

    @Test
    @DisplayName("a ticket too long for one packet ends the lookup solo and sends nothing")
    void ticketTooLong() {
        World world = new World();
        Heard heard = new Heard();
        LiveRoomLookup lookup = world.link.lookup(
            new LiveRoomRequest("garden", "v1", StubRelay.FIT, LiveRoomStrength.carriage(1), List.of(UUID.randomUUID()), "x".repeat(700), false, () -> true), heard);
        world.drain();
        assertEquals(State.SOLO, lookup.state());
        assertFalse(lookup.reason().isEmpty());
        assertEquals(0, world.transport.sent.size());
        assertEquals(State.LOOKING, world.look().state(), "and the world can look again");
    }

    @Test
    @DisplayName("REFUSED ends the lookup solo with the reason, and the LOOKs stop")
    void refused() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        world.receive(LiveRoomWire.refused(LOOK_ID + 1, LiveRoomWire.REFUSED_BAD_TICKET));
        assertEquals(State.LOOKING, lookup.state(), "another lookup's refusal is not ours");
        world.receive(LiveRoomWire.refused(LOOK_ID, LiveRoomWire.REFUSED_EXPIRED_TICKET));
        assertEquals(List.of(State.SOLO), world.heard.states);
        assertTrue(lookup.reason().contains("ticket"), lookup.reason());
        int looks = world.transport.sent(LiveRoomWire.Look.class).size();
        world.pass(3_000);
        assertEquals(looks, world.transport.sent(LiveRoomWire.Look.class).size());
        assertEquals(State.LOOKING, world.look().state());
    }

    @Test
    @DisplayName("the relay's WAITING is reported once as nobody yet; one for another lookup is ignored")
    void nobodyYet() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        world.receive(LiveRoomWire.waiting(LOOK_ID + 1));
        assertEquals(List.of(), world.heard.states);
        world.receive(LiveRoomWire.waiting(LOOK_ID));
        world.receive(LiveRoomWire.waiting(LOOK_ID));
        assertEquals(List.of(State.NOBODY_YET), world.heard.states);
        assertEquals(State.NOBODY_YET, lookup.state());
        assertNull(lookup.session());
    }

    @Test
    @DisplayName("a silent relay is asked more slowly: 2 s, 4 s, 8 s apart, and at full pace again once it answers")
    void silentRelayBacksOff() {
        World world = new World();
        world.look();
        world.pass(3_990);
        assertEquals(4, world.transport.sent(LiveRoomWire.Look.class).size(), "0 to 3000 ms, every second");
        world.pass(8_000);
        assertEquals(4 + 3, world.transport.sent(LiveRoomWire.Look.class).size(), "4000, 6000, 10000 ms");
        world.receive(LiveRoomWire.waiting(LOOK_ID));
        int before = world.transport.sent(LiveRoomWire.Look.class).size();
        world.pass(2_500);
        int after = world.transport.sent(LiveRoomWire.Look.class).size();
        assertTrue(after - before >= 2, "back to every second after an answer, got " + (after - before));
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
        assertEquals(1, world.transport.sent(LiveRoomWire.Look.class).size());
    }

    @Test
    @DisplayName("a send that fails closes the socket, which is reopened after a wait")
    void sendFailureReopens() {
        World world = new World();
        world.look();
        world.transport.failSend = true;
        world.pass(1_000);
        assertFalse(world.transport.open);
        world.transport.failSend = false;
        world.pass(990);
        assertEquals(1, world.transport.opens);
        world.pass(400);
        assertEquals(2, world.transport.opens);
        assertTrue(world.transport.open);
    }

    @Test
    @DisplayName("matched, the world says HELLO with its grant every 200 ms and tells nobody until both are there")
    void helloUntilBothThere() {
        World world = new World();
        LiveRoomLookup lookup = world.arriving(0);
        world.pass(390);
        List<LiveRoomWire.Hello> hellos = world.transport.sent(LiveRoomWire.Hello.class);
        assertEquals(2, hellos.size(), "at once and at 200 ms");
        assertEquals(SESSION, hellos.get(0).session());
        assertArrayEquals(grant(), hellos.get(0).grant());
        world.receive(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION, 0, false)));
        world.receive(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION + 1, 0, true)));
        world.pass(210);
        assertEquals(4, world.transport.sent(LiveRoomWire.Hello.class).size(), "still asking: the other is not there");
        assertEquals(0, world.transport.sent(LiveRoomWire.State.class).size());
        assertEquals(List.of(), world.heard.states);
        assertNull(lookup.session());

        world.receive(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION, 0, true)));
        assertEquals(List.of(State.MATCHED_HOST), world.heard.states);
        assertEquals(1, world.transport.sent(LiveRoomWire.State.class).size(), "state starts at once");
        int saidHello = world.transport.sent(LiveRoomWire.Hello.class).size();
        int looked = world.transport.sent(LiveRoomWire.Look.class).size();
        world.receive(peerState(1, 0, 0, List.of(), List.of()));
        world.pass(1_000);
        assertEquals(saidHello, world.transport.sent(LiveRoomWire.Hello.class).size());
        assertEquals(looked, world.transport.sent(LiveRoomWire.Look.class).size());
    }

    @Test
    @DisplayName("the other side's state arriving counts as both being there, if the relay's word was lost")
    void stateBeforeAck() {
        World world = new World();
        world.arriving(1);
        world.receive(peerState(0, 0, 0, List.of(HERE), List.of(chat(1, "early"))));
        assertEquals(List.of(State.MATCHED_JOINER), world.heard.states);
        assertEquals(List.of(List.of(HERE)), world.heard.poses);
        assertEquals(1, world.heard.events.size());
    }

    @Test
    @DisplayName("PEER_GONE while saying hello ends the match before it began")
    void goneWhileArriving() {
        World world = new World();
        LiveRoomLookup lookup = world.arriving(0);
        world.receive(LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(SESSION, LiveRoomWire.GONE_SILENT)));
        assertEquals(List.of(State.PEER_GONE), world.heard.states);
        assertTrue(lookup.reason().contains("silent"), lookup.reason());
        int hellos = world.transport.sent(LiveRoomWire.Hello.class).size();
        world.pass(1_000);
        assertEquals(hellos, world.transport.sent(LiveRoomWire.Hello.class).size());
    }

    @Test
    @DisplayName("if the other world never arrives and the relay never says so, the world gives up after 20 s")
    void neverArrives() {
        World world = new World();
        LiveRoomLookup lookup = world.arriving(0);
        world.pass(19_900);
        assertEquals(State.LOOKING, lookup.state());
        world.pass(200);
        assertEquals(List.of(State.PEER_GONE), world.heard.states);
        assertEquals(3, world.transport.sent(LiveRoomWire.Leave.class).size());
    }

    @Test
    @DisplayName("a match on another relay sends HELLO and state there, and listens to it")
    void anotherRelay() throws Exception {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        world.receive(matchedPacket(0, new byte[] {10, 1, 2, 3}, 47100));
        InetSocketAddress other = new InetSocketAddress(java.net.InetAddress.getByAddress(new byte[] {10, 1, 2, 3}), 47100);
        assertEquals(other, world.transport.alsoHearing);
        world.receive(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION, 0, true)));
        world.pass(100);
        lookup.session().leave();
        world.pass(100);
        for (Class<? extends LiveRoomWire.Message> type : List.of(LiveRoomWire.Hello.class, LiveRoomWire.State.class,
            LiveRoomWire.Leave.class)) {
            List<InetSocketAddress> to = world.transport.sentTo(type);
            assertFalse(to.isEmpty(), type.getSimpleName());
            assertTrue(to.stream().allMatch(other::equals), type.getSimpleName() + " went to " + to);
        }
        assertTrue(world.transport.sentTo(LiveRoomWire.Look.class).stream().allMatch(LOBBY::equals));
    }

    @Test
    @DisplayName("a match that names no usable relay is ignored and the world keeps looking")
    void matchWithNoRelay() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        world.receive(matchedPacket(0, new byte[] {10, 1, 2, 3}, 0));
        assertEquals(State.LOOKING, lookup.state());
        assertEquals(0, world.transport.sent(LiveRoomWire.Hello.class).size());
    }

    @Test
    @DisplayName("the role, not the side, says who hosts; the session carries the side, the seed and who the others are")
    void matchedRoles() {
        World host = new World();
        LiveRoomLookup asHost = host.matched(0);
        assertEquals(List.of(State.MATCHED_HOST), host.heard.states);
        assertTrue(asHost.session().host());
        assertEquals(0, asHost.session().side());
        assertEquals(99, asHost.session().seed());
        assertEquals(List.of(OTHER), asHost.session().peers());

        World joiner = new World();
        LiveRoomLookup asJoiner = joiner.matched(1);
        assertEquals(List.of(State.MATCHED_JOINER), joiner.heard.states);
        assertFalse(asJoiner.session().host());
        assertEquals(1, asJoiner.session().side());
        assertTrue(asJoiner.session().open());

        World sideOneHost = new World();
        LiveRoomLookup lookup = sideOneHost.look();
        sideOneHost.receive(LiveRoomWire.matched(new LiveRoomWire.Matched(SESSION, LOOK_ID, 1, LiveRoomWire.ROLE_HOST, 1,
            new byte[4], 0, 5, grant(), List.of())));
        sideOneHost.receive(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION, 1, true)));
        assertEquals(State.MATCHED_HOST, lookup.state());
        assertEquals(1, lookup.session().side());
    }

    @Test
    @DisplayName("the room's result is offered every 200 ms until the relay takes it")
    void resultUntilAcked() {
        World world = new World();
        LiveRoomSession session = world.matched(0).session();
        session.leave();
        session.sendResult(RESULT);
        world.pass(390);
        List<LiveRoomWire.Result> results = world.transport.sent(LiveRoomWire.Result.class);
        assertEquals(2, results.size(), "at once and at 200 ms");
        assertEquals(new LiveRoomWire.Result(SESSION, 0, RESULT, sideKey()), results.get(0), "it ends with this side's key");
        assertEquals(0, world.link.stats().resultsTaken());
        world.receive(LiveRoomWire.resultAck(new LiveRoomWire.ResultAck(SESSION, 0)));
        world.pass(1_000);
        assertEquals(2, world.transport.sent(LiveRoomWire.Result.class).size());
        assertEquals(1, world.link.stats().resultsTaken());
    }

    @Test
    @DisplayName("a result the relay never takes is dropped after 15 tries, and may follow a match the other side ended")
    void resultGivenUp() {
        World world = new World();
        LiveRoomSession session = world.matched(1).session();
        world.receive(LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(SESSION, LiveRoomWire.GONE_LEFT)));
        session.sendResult(RESULT);
        world.pass(10_000);
        assertEquals(LiveRoomLink.RESULT_TRIES, world.transport.sent(LiveRoomWire.Result.class).size());
    }

    @Test
    @DisplayName("a repeated MATCHED changes nothing")
    void matchedTwice() {
        World world = new World();
        world.matched(0);
        world.receive(matchedPacket(0, new byte[4], 0));
        assertEquals(List.of(State.MATCHED_HOST), world.heard.states);
        assertEquals(0, world.transport.sent(LiveRoomWire.Leave.class).size());
    }

    @Test
    @DisplayName("once matched, state goes out 20 times a second with the newest poses, and LOOK stops")
    void stateHeartbeat() {
        World world = new World();
        LiveRoomLookup lookup = world.matched(0);
        int joins = world.transport.sent(LiveRoomWire.Look.class).size();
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
        assertEquals(joins, world.transport.sent(LiveRoomWire.Look.class).size());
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
        from.transport.clear();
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
        world.transport.clear();
        world.pass(50);
        assertEquals(List.of(), world.transport.sent(LiveRoomWire.State.class).get(0).events());
    }

    @Test
    @DisplayName("our ack follows what we have taken, so the other side can stop repeating")
    void acksWhatArrived() {
        World world = new World();
        world.matched(0);
        world.receive(peerState(1, 0, 0, List.of(), List.of(chat(1, "a"), chat(2, "b"))));
        world.transport.clear();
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
        assertEquals(new LiveRoomWire.Leave(SESSION, 1, sideKey()), leaves.get(0), "it ends with this side's key");
        assertEquals(State.CANCELLED, lookup.state());
        assertEquals(List.of(State.MATCHED_JOINER), world.heard.states);
        assertFalse(session.open());
        session.leave();
        world.pass(100);
        assertEquals(3, world.transport.sent(LiveRoomWire.Leave.class).size());
    }

    @Test
    @DisplayName("cancel stops the LOOKs at once and tells the relay twice")
    void cancelStopsLooking() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        lookup.cancel();
        lookup.cancel();
        int joins = world.transport.sent(LiveRoomWire.Look.class).size();
        world.pass(2_000);
        assertEquals(joins, world.transport.sent(LiveRoomWire.Look.class).size());
        assertEquals(State.CANCELLED, lookup.state());
        assertEquals(List.of(), world.heard.states);
        assertEquals(List.of(new LiveRoomWire.Cancel(LOOK_ID), new LiveRoomWire.Cancel(LOOK_ID)),
            world.transport.sent(LiveRoomWire.Cancel.class));
    }

    @Test
    @DisplayName("leaving before both are there says HELLO and LEAVE, so the relay hears it")
    void leaveWhileArriving() {
        World world = new World();
        LiveRoomLookup lookup = world.arriving(0);
        world.transport.clear();
        lookup.cancel();
        world.pass(100);
        assertEquals(3, world.transport.sent(LiveRoomWire.Leave.class).size());
        assertEquals(3, world.transport.sent(LiveRoomWire.Hello.class).size());
        assertEquals(List.of(), world.heard.states);
    }

    @Test
    @DisplayName("a match that arrives after cancel is answered with HELLO and LEAVE and never reaches the listener")
    void lateMatchAfterCancel() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        lookup.cancel();
        world.transport.clear();
        world.receive(matchedPacket(1, new byte[4], 0));
        world.pass(100);
        assertEquals(List.of(), world.heard.states);
        assertEquals(State.CANCELLED, lookup.state());
        List<LiveRoomWire.Leave> leaves = world.transport.sent(LiveRoomWire.Leave.class);
        assertEquals(3, leaves.size());
        assertEquals(new LiveRoomWire.Leave(SESSION, 1, sideKey()), leaves.get(0), "the key comes from the match's own grant");
        assertEquals(3, world.transport.sent(LiveRoomWire.Hello.class).size());
        assertEquals(0, world.transport.sent(LiveRoomWire.State.class).size());
        world.transport.clear();
        world.receive(matchedPacket(1, new byte[4], 0));
        world.pass(100);
        assertEquals(0, world.transport.sent.size(), "a repeat of that match is not answered a second time");
    }

    @Test
    @DisplayName("one lookup at a time: a second is told solo and the first carries on")
    void secondLookupIsSolo() {
        World world = new World();
        LiveRoomLookup first = world.look();
        Heard other = new Heard();
        LiveRoomLookup second = world.link.lookup(new LiveRoomRequest("library", "v1", StubRelay.FIT, LiveRoomStrength.carriage(1), List.of(), TICKET, false, () -> true), other);
        world.drain();
        assertEquals(State.SOLO, second.state());
        assertEquals(List.of(State.SOLO), other.states);
        assertFalse(second.reason().isEmpty());
        assertEquals(State.LOOKING, first.state());
        assertTrue(world.transport.sent(LiveRoomWire.Look.class).stream().allMatch(look -> look.lookId() == LOOK_ID),
            "nothing was sent for the second: a new look id would end what the first has at the relay");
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
        world.transport.clear();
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

    @Test
    @DisplayName("a renewed ticket rides the next LOOK, and the lookup carries on")
    void renewedTicket() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        assertEquals(TICKET, world.transport.sent(LiveRoomWire.Look.class).get(0).ticket());
        world.transport.clear();

        world.link.renew(lookup, "dtr1.newer.signature");
        world.pass(LiveRoomLink.LOOK_EVERY_MS);

        assertEquals("dtr1.newer.signature", world.transport.sent(LiveRoomWire.Look.class).get(0).ticket());
        assertEquals(State.LOOKING, lookup.state());
    }

    @Test
    @DisplayName("renewing a lookup of another link changes nothing")
    void renewOfAnotherLinksLookup() {
        World world = new World();
        World other = new World();
        LiveRoomLookup lookup = world.look();
        world.transport.clear();

        other.link.renew(lookup, "dtr1.newer.signature");
        world.pass(LiveRoomLink.LOOK_EVERY_MS);

        assertEquals(TICKET, world.transport.sent(LiveRoomWire.Look.class).get(0).ticket());
    }

    @Test
    @DisplayName("only a ticket that ran out is reported as run out")
    void ticketRanOut() {
        World expired = new World();
        LiveRoomLookup ended = expired.look();
        assertFalse(expired.link.ticketRanOut(ended));
        expired.receive(LiveRoomWire.refused(LOOK_ID, LiveRoomWire.REFUSED_EXPIRED_TICKET));
        assertEquals(State.SOLO, ended.state());
        assertTrue(expired.link.ticketRanOut(ended));

        World bad = new World();
        LiveRoomLookup refused = bad.look();
        bad.receive(LiveRoomWire.refused(LOOK_ID, LiveRoomWire.REFUSED_BAD_TICKET));
        assertEquals(State.SOLO, refused.state());
        assertFalse(bad.link.ticketRanOut(refused));
        assertFalse(bad.link.ticketRanOut(ended));
    }

    @Test
    @DisplayName("a world that stops being allowed mid-look sends no more LOOKs, with any rule's old value or new")
    void notAllowedSendsNoLook() {
        World world = new World();
        world.look();
        world.pass(1_000);
        int looked = world.transport.sent(LiveRoomWire.Look.class).size();
        assertEquals(2, looked);
        world.allowed = false;
        world.pass(5_000);
        assertEquals(looked, world.transport.sent(LiveRoomWire.Look.class).size());
    }

    @Test
    @DisplayName("MATCHED for a world that may no longer share a room: it says it is not coming, and no match begins")
    void matchedWhenNotAllowed() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        world.allowed = false;
        world.transport.clear();
        world.receive(matchedPacket(0, new byte[4], 0));
        world.pass(100);
        assertEquals(LiveRoomLink.LEAVE_REPEATS, world.transport.sent(LiveRoomWire.Leave.class).size());
        assertEquals(LiveRoomLink.LEAVE_REPEATS, world.transport.sent(LiveRoomWire.Hello.class).size(),
            "only the hellos that carry the leave, never a hello of its own");
        world.receive(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION, 0, true)));
        world.pass(1_000);
        assertEquals(0, world.transport.sent(LiveRoomWire.State.class).size());
        assertNull(lookup.session());
        assertEquals(List.of(), world.heard.states, "the listener never hears of a match");
    }

    /** The world's rules and a gated lookup over the real link, ticked as the server would. */
    private static final class GatedWorld {
        final World world = new World();
        LiveRoomGates.Verdict verdict = LiveRoomGates.Verdict.ALLOWED;
        final List<State> heard = new ArrayList<>();
        final List<String> order = new ArrayList<>();
        final LiveRoomGatedLookup gated = new LiveRoomGatedLookup("garden", () -> verdict, new LiveRoomListener() {
            @Override public void onLookup(LiveRoomLookup lookup) {
                heard.add(lookup.state());
                order.add("state " + lookup.state());
            }

            @Override public void onGateClosed(LiveRoomLookup lookup, LiveRoomSession session, LiveRoomGates.Verdict why) {
                order.add("gate closed " + why + " open=" + session.open());
            }
        });

        GatedWorld() {
            gated.start((allowed, to) -> world.link.lookup(new LiveRoomRequest("garden", "v1", StubRelay.FIT, LiveRoomStrength.carriage(42),
                List.of(UUID.randomUUID()), TICKET, false, allowed), to));
            world.drain();
        }

        /** One server tick: results first, then the gate, as {@code LiveRooms} does. */
        void serverTick() {
            world.drain();
            gated.tick();
            world.drain();
        }
    }

    @Test
    @DisplayName("a world that turns Free Play mid-look: the look is cancelled on the next tick and nothing more is sent")
    void freePlayMidLook() {
        GatedWorld g = new GatedWorld();
        g.world.receive(LiveRoomWire.waiting(LOOK_ID));
        g.world.pass(1_000);
        g.serverTick();
        assertEquals(State.NOBODY_YET, g.gated.state());

        g.verdict = LiveRoomGates.Verdict.FREE_PLAY;
        g.serverTick();
        assertEquals(State.GATE_CLOSED, g.gated.state());
        assertEquals(LiveRoomGates.Verdict.FREE_PLAY.why(), g.gated.reason());
        assertFalse(g.gated.allowed());
        assertTrue(g.gated.over());
        assertEquals(List.of(State.NOBODY_YET, State.GATE_CLOSED), g.heard);
        int looked = g.world.transport.sent(LiveRoomWire.Look.class).size();
        g.world.pass(5_000);
        g.serverTick();
        assertEquals(looked, g.world.transport.sent(LiveRoomWire.Look.class).size(), "no LOOK after the flip");
        assertEquals(LiveRoomLink.CANCEL_REPEATS, g.world.transport.sent(LiveRoomWire.Cancel.class).size());
        assertEquals(List.of(State.NOBODY_YET, State.GATE_CLOSED), g.heard, "told once");

        g.verdict = LiveRoomGates.Verdict.ALLOWED;
        g.serverTick();
        assertEquals(State.GATE_CLOSED, g.gated.state(), "closed for good: the caller looks again");
    }

    @Test
    @DisplayName("a Kid mode rider joining mid-look cancels it")
    void kidJoinsMidLook() {
        GatedWorld g = new GatedWorld();
        g.world.pass(500);
        g.verdict = LiveRoomGates.Verdict.KID_MODE;
        g.serverTick();
        assertEquals(State.GATE_CLOSED, g.gated.state());
        assertEquals(LiveRoomGates.Verdict.KID_MODE.why(), g.gated.reason());
        g.world.pass(50);
        assertEquals(LiveRoomLink.CANCEL_REPEATS, g.world.transport.sent(LiveRoomWire.Cancel.class).size());
    }

    @Test
    @DisplayName("the gate closing in the tick a match arrives: the match is left, and the listener never hears of it")
    void gateClosedAsMatchArrives() {
        GatedWorld g = new GatedWorld();
        // The link's thread still saw the old answer: it took the match and both worlds said hello.
        g.world.link.onPacket(matchedPacket(0, new byte[4], 0));
        g.world.link.onPacket(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION, 0, true)));
        g.verdict = LiveRoomGates.Verdict.FREE_PLAY;
        g.world.drain();   // MATCHED reaches the server thread
        assertEquals(State.GATE_CLOSED, g.gated.state());
        assertNull(g.gated.session());
        assertEquals(List.of("state GATE_CLOSED"), g.order, "no match was passed on, so no match-end hook either");
        g.world.pass(100);
        assertEquals(LiveRoomLink.LEAVE_REPEATS, g.world.transport.sent(LiveRoomWire.Leave.class).size());
    }

    @Test
    @DisplayName("the gate closing during a match: the hook hears it first with the session still open, then the match is left at once")
    void gateClosedDuringMatch() {
        GatedWorld g = new GatedWorld();
        g.world.receive(matchedPacket(1, new byte[4], 0));
        g.world.receive(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION, 1, true)));
        assertEquals(State.MATCHED_JOINER, g.gated.state());
        LiveRoomSession session = g.gated.session();
        g.world.receive(peerState(0, 0, 0, List.of(), List.of()));
        g.world.pass(200);
        g.serverTick();
        assertTrue(session.open());

        g.verdict = LiveRoomGates.Verdict.NO_CONSENT;
        g.world.transport.clear();
        g.serverTick();
        assertEquals(List.of("state MATCHED_JOINER", "gate closed NO_CONSENT open=true", "state GATE_CLOSED"), g.order);
        assertEquals(State.GATE_CLOSED, g.gated.state());
        assertEquals(LiveRoomGates.Verdict.NO_CONSENT.why(), g.gated.reason());
        assertNull(g.gated.session());
        assertFalse(session.sendEvent(new LiveRoomEvent.Chat(0, "late")), "the session is closed");
        g.world.pass(100);
        assertEquals(LiveRoomLink.LEAVE_REPEATS, g.world.transport.sent(LiveRoomWire.Leave.class).size());
        assertEquals(0, g.world.transport.sent(LiveRoomWire.State.class).size(), "no state after the gate closed");

        // The other side's packets and a late PEER_GONE change nothing, and the result can still be handed in.
        g.world.receive(peerState(0, 1, 0, List.of(), List.of(chat(1, "hi"))));
        g.serverTick();
        assertEquals(3, g.order.size());
        session.sendResult(new RoomResult(1, 0, 0, RoomResult.NOBODY, RoomResult.NOBODY, 1, 0, 0, false, false));
        g.world.pass(10);
        assertEquals(1, g.world.transport.sent(LiveRoomWire.Result.class).size());
    }

    @Test
    @DisplayName("a second lookup while a match is live sends no LOOK: the relay would end the room")
    void noLookupDuringAMatch() {
        World world = new World();
        world.matched(0);
        world.transport.clear();
        world.nextLookId = LOOK_ID + 1;
        Heard other = new Heard();
        LiveRoomLookup second = world.link.lookup(new LiveRoomRequest("garden", "v1", StubRelay.FIT, LiveRoomStrength.carriage(1),
            List.of(), TICKET, true, () -> true), other);
        world.pass(2_000);
        assertEquals(State.SOLO, second.state());
        assertEquals(0, world.transport.sent(LiveRoomWire.Look.class).size());
        assertEquals("live", world.link.stats().phase().toLowerCase());
    }

    @Test
    @DisplayName("a look that opens with a player inside says so in its very first LOOK")
    void insideFromTheFirstLook() {
        World world = new World();
        world.look(true);
        assertTrue(world.transport.sent(LiveRoomWire.Look.class).get(0).inside());
    }

    @Test
    @DisplayName("the relay says not Ranked: solo with the reason, the LOOKs stop, and the ticket is not called run out")
    void refusedNotRanked() {
        World world = new World();
        LiveRoomLookup lookup = world.look();
        world.receive(LiveRoomWire.refused(LOOK_ID, LiveRoomWire.REFUSED_NOT_RANKED));
        assertEquals(State.SOLO, lookup.state());
        assertTrue(lookup.reason().contains("not Ranked"), lookup.reason());
        assertEquals(List.of(State.SOLO), world.heard.states);
        assertFalse(world.link.ticketRanOut(lookup), "so no fresh ticket is fetched to ask again");
        int looks = world.transport.sent(LiveRoomWire.Look.class).size();
        world.pass(5_000);
        assertEquals(looks, world.transport.sent(LiveRoomWire.Look.class).size());
    }

    @Test
    @DisplayName("after PEER_GONE with a player still inside: a new look, new look id, inside, and the next match is hosted")
    void lookAgainStillInside() {
        World world = new World();
        LiveRoomLookup first = world.matched(0);
        world.receive(LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(SESSION, LiveRoomWire.GONE_LEFT)));
        assertEquals(State.PEER_GONE, first.state());
        world.transport.clear();

        world.nextLookId = LOOK_ID + 1;
        LiveRoomLookup again = world.look(true);
        LiveRoomWire.Look look = world.transport.sent(LiveRoomWire.Look.class).get(0);
        assertEquals(LOOK_ID + 1, look.lookId(), "a fresh look id");
        assertTrue(look.inside());
        assertEquals(0, world.transport.sent(LiveRoomWire.Hello.class).size(), "the old room's grant is never shown again");

        world.receive(matchedPacket(SESSION + 1, LOOK_ID + 1, 0, new byte[4], 0));
        world.receive(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION + 1, 0, true)));
        assertEquals(State.MATCHED_HOST, again.state());
        assertTrue(again.session().host());
        assertEquals(State.PEER_GONE, first.state(), "the ended lookup stays ended");
    }

    @Test
    @DisplayName("a repeated MATCHED for a room that has already ended is ignored: its grant is spent")
    void matchedAgainAfterTheRoomEnded() {
        World world = new World();
        world.matched(0);
        world.receive(LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(SESSION, LiveRoomWire.GONE_LEFT)));
        world.transport.clear();
        world.receive(matchedPacket(0, new byte[4], 0));
        world.pass(1_000);
        assertEquals(0, world.transport.sent.size(), "no HELLO, no LEAVE");

        // Nor while the next look is out, under the same look id or another.
        world.look(true);
        world.transport.clear();
        world.receive(matchedPacket(0, new byte[4], 0));
        world.pass(100);
        assertEquals(0, world.transport.sent(LiveRoomWire.Hello.class).size());
        assertEquals("looking", world.link.stats().phase().toLowerCase());
    }

    @Test
    @DisplayName("a grant is shown only to the relay the match names")
    void grantOnlyToTheNamedRelay() {
        World world = new World();
        world.look();
        world.transport.clear();
        world.receive(matchedPacket(0, new byte[] {10, 0, 0, 7}, 47_200));
        world.pass(1_000);
        InetSocketAddress named = new InetSocketAddress("10.0.0.7", 47_200);
        assertFalse(world.transport.sentTo(LiveRoomWire.Hello.class).isEmpty());
        assertTrue(world.transport.sentTo(LiveRoomWire.Hello.class).stream().allMatch(named::equals));
    }

    @Test
    @DisplayName("the gate ending a match leaves with the side key, so the relay takes it")
    void gateClosedLeaveCarriesTheKey() {
        World world = new World();
        LiveRoomLookup lookup = world.matched(1);
        world.transport.clear();
        lookup.cancel();
        world.pass(100);
        assertEquals(List.of(new LiveRoomWire.Leave(SESSION, 1, sideKey()), new LiveRoomWire.Leave(SESSION, 1, sideKey()),
            new LiveRoomWire.Leave(SESSION, 1, sideKey())), world.transport.sent(LiveRoomWire.Leave.class));
    }
}
