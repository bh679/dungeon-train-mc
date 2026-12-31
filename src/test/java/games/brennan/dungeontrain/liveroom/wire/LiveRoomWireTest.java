package games.brennan.dungeontrain.liveroom.wire;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LiveRoomWireTest {

    private static final Pose POSE = new Pose(1, -300, 64, 3200, -16384, 127, -127, Pose.SNEAK | Pose.BLOCKING, 0x38);

    private static final long SESSION = 0x0102030405060708L;

    private static byte[] grant() {
        byte[] grant = new byte[LiveRoomWire.GRANT_BYTES];
        for (int i = 0; i < grant.length; i++) grant[i] = (byte) (i + 1);
        return grant;
    }

    /** A side key of 00..0f, as the relay's own tests use. */
    private static byte[] key() {
        byte[] key = new byte[LiveRoomWire.SIDE_KEY_BYTES];
        for (int i = 0; i < key.length; i++) key[i] = (byte) i;
        return key;
    }

    private static String hex(ByteBuffer packet) {
        return HexFormat.of().formatHex(packet.array(), packet.position(), packet.limit());
    }

    private static ByteBuffer packet(String hex) {
        return ByteBuffer.wrap(HexFormat.of().parseHex(hex));
    }

    // The hex in these tests was printed by the relay's own src/wire.js, so a pass means the two agree byte for byte.

    @Test
    @DisplayName("LOOK is byte for byte what the relay's own code writes, and reads back whole")
    void look() {
        LiveRoomWire.Look sent = new LiveRoomWire.Look(0x12345678, 0xCAFEBABE, 0x0BADF00D,
            true, 300, 2, List.of(new LiveRoomWire.RegionPing(2, 65535), new LiveRoomWire.RegionPing(1, 12)), "dtr1.abc.def");
        ByteBuffer packet = LiveRoomWire.look(sent);
        assertEquals("03000000000000000000000012345678cafebabe0badf00d0001012c020202ffff01000c000c647472312e6162632e646566",
            hex(packet));
        assertEquals(sent, LiveRoomWire.decode(packet));
    }

    @Test
    @DisplayName("a LOOK whose ticket would not fit in 600 bytes is refused, and its text form never shows the ticket")
    void lookLimits() {
        LiveRoomWire.Look fits = new LiveRoomWire.Look(1, 2, 3, false, 4, 1, List.of(), "t".repeat(600 - 12 - 20));
        assertEquals(600, LiveRoomWire.look(fits).remaining());
        LiveRoomWire.Look over = new LiveRoomWire.Look(1, 2, 3, false, 4, 1, List.of(), "t".repeat(600 - 12 - 19));
        assertThrows(IllegalArgumentException.class, () -> LiveRoomWire.look(over));
        assertFalse(new LiveRoomWire.Look(1, 2, 3, false, 4, 1, List.of(), "dtr1.secret").toString().contains("secret"));
    }

    @Test
    @DisplayName("WAITING, REFUSED and CANCEL carry the look they are about")
    void lookAnswers() {
        assertEquals(new LiveRoomWire.Waiting(-7), LiveRoomWire.decode(LiveRoomWire.waiting(-7)));
        assertEquals(new LiveRoomWire.Refused(9, LiveRoomWire.REFUSED_LOBBY_FULL),
            LiveRoomWire.decode(LiveRoomWire.refused(9, LiveRoomWire.REFUSED_LOBBY_FULL)));
        assertEquals("0a000000000000000000000012345678", hex(LiveRoomWire.cancel(0x12345678)));
        assertEquals(new LiveRoomWire.Cancel(0x12345678), LiveRoomWire.decode(LiveRoomWire.cancel(0x12345678)));
    }

    @Test
    @DisplayName("the relay's MATCHED reads whole: session, role, relay address, seed, grant and the other side's players")
    void matched() {
        String fromRelay = "05010000fedcba9876543210123456780100030a010203b7fcdeadbeef"
            + "0102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d"
            + "01069a79f444e94726a5befca90e38aaf5054e6f746368";
        LiveRoomWire.Matched matched = assertInstanceOf(LiveRoomWire.Matched.class, LiveRoomWire.decode(packet(fromRelay)));
        assertEquals(0xFEDCBA9876543210L, matched.session());
        assertEquals(0x12345678, matched.lookId());
        assertEquals(1, matched.side());
        assertEquals(LiveRoomWire.ROLE_HOST, matched.role());
        assertEquals(3, matched.region());
        assertArrayEquals(new byte[] {10, 1, 2, 3}, matched.address());
        assertFalse(matched.sameRelay());
        assertEquals(47100, matched.port());
        assertEquals(0xDEADBEEF, matched.seed());
        assertArrayEquals(grant(), matched.grant());
        assertEquals(List.of(new LiveRoomWire.Peer(UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"), "Notch")),
            matched.players());
        assertEquals(fromRelay, hex(LiveRoomWire.matched(matched)));
        assertFalse(matched.toString().contains("45"), "the grant is not in its text form");

        LiveRoomWire.Matched here = new LiveRoomWire.Matched(1, 2, 0, LiveRoomWire.ROLE_JOINER, 1, new byte[4], 0, 3,
            grant(), List.of());
        assertTrue(assertInstanceOf(LiveRoomWire.Matched.class, LiveRoomWire.decode(LiveRoomWire.matched(here))).sameRelay());
    }

    @Test
    @DisplayName("HELLO hands the grant back; HELLO_ACK says whether the other world is there")
    void hello() {
        ByteBuffer hello = LiveRoomWire.hello(new LiveRoomWire.Hello(SESSION, 1, grant()));
        assertEquals("0e0100000102030405060708"
            + "0102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d", hex(hello));
        LiveRoomWire.Hello back = assertInstanceOf(LiveRoomWire.Hello.class, LiveRoomWire.decode(hello));
        assertArrayEquals(grant(), back.grant());
        assertThrows(IllegalArgumentException.class, () -> LiveRoomWire.hello(new LiveRoomWire.Hello(SESSION, 1, new byte[8])));

        assertEquals(new LiveRoomWire.HelloAck(SESSION, 1, true), LiveRoomWire.decode(packet("0f0300000102030405060708")));
        assertEquals("0f0300000102030405060708", hex(LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(SESSION, 1, true))));
        LiveRoomWire.HelloAck alone = new LiveRoomWire.HelloAck(SESSION, 0, false);
        assertEquals(alone, LiveRoomWire.decode(LiveRoomWire.helloAck(alone)));
    }

    @Test
    @DisplayName("RESULT is the relay's 43 bytes: the account, the order byte, the side key; and RESULT_ACK reads")
    void result() {
        // The relay's own bytes (its test/wire.test.js): session 0x99, side 0, both order bits, key 00..0f.
        RoomResult pinned = new RoomResult(1, 2, 3, RoomResult.ME, RoomResult.THEM, 4, 5, 6, true, true);
        ByteBuffer relays = LiveRoomWire.result(new LiveRoomWire.Result(0x99, 0, pinned, key()));
        assertEquals("0b0000000000000000000099" + "0001" + "0002" + "0003" + "01" + "02" + "0004" + "0005" + "0006" + "03"
            + "000102030405060708090a0b0c0d0e0f", hex(relays));
        assertEquals(43, relays.remaining());
        assertEquals(new LiveRoomWire.Result(0x99, 0, pinned, key()), LiveRoomWire.decode(relays));

        RoomResult account = new RoomResult(60, 3, 1, RoomResult.ME, RoomResult.NOBODY, 42, 0, 0, false, false);
        ByteBuffer packet = LiveRoomWire.result(new LiveRoomWire.Result(SESSION, 1, account, key()));
        assertEquals("0b0100000102030405060708003c000300010100002a0000000000" + "000102030405060708090a0b0c0d0e0f", hex(packet));
        assertEquals(new LiveRoomWire.Result(SESSION, 1, account, key()), LiveRoomWire.decode(packet));
        RoomResult full = new RoomResult(70_000, 65_535, 2, RoomResult.THEM, RoomResult.ME, 9, 7, 8, false, true);
        RoomResult back = assertInstanceOf(LiveRoomWire.Result.class,
            LiveRoomWire.decode(LiveRoomWire.result(new LiveRoomWire.Result(SESSION, 0, full, key())))).result();
        assertEquals(new RoomResult(65_535, 65_535, 2, RoomResult.THEM, RoomResult.ME, 9, 7, 8, false, true), back);
        RoomResult mineOnly = new RoomResult(1, 1, 1, RoomResult.ME, RoomResult.NOBODY, 1, 0, 0, true, false);
        assertEquals("01", hex(LiveRoomWire.result(new LiveRoomWire.Result(SESSION, 0, mineOnly, key()))).substring(52, 54),
            "bit 0 is this side's own gift-first");
        assertEquals(mineOnly, assertInstanceOf(LiveRoomWire.Result.class,
            LiveRoomWire.decode(LiveRoomWire.result(new LiveRoomWire.Result(SESSION, 0, mineOnly, key())))).result());

        // The relay drops a result with any other order bit, a missing order byte, or a short key.
        assertNull(LiveRoomWire.decode(packet("0b0000000000000000000099" + "0001000200030102000400050006" + "04"
            + "000102030405060708090a0b0c0d0e0f")), "an unknown order bit");
        assertNull(LiveRoomWire.decode(packet("0b0000000000000000000099" + "0001000200030102000400050006"
            + "000102030405060708090a0b0c0d0e0f")), "the 42 bytes of relay v0.04, with no order byte");
        assertNull(LiveRoomWire.decode(packet("0b0000000000000000000099" + "0001000200030102000400050006" + "03")), "no side key");
        assertThrows(IllegalArgumentException.class,
            () -> LiveRoomWire.result(new LiveRoomWire.Result(SESSION, 0, account, new byte[15])));
        assertThrows(IllegalArgumentException.class, () -> new RoomResult(1, 0, 0, 3, 0, 0, 0, 0, false, false));
        LiveRoomWire.ResultAck ack = new LiveRoomWire.ResultAck(SESSION, 1);
        assertEquals(ack, LiveRoomWire.decode(LiveRoomWire.resultAck(ack)));
    }

    @Test
    @DisplayName("ping, pong, leave and peer gone come back whole")
    void smallPackets() {
        assertEquals(new LiveRoomWire.Ping(0x1122334455667788L), LiveRoomWire.decode(LiveRoomWire.ping(0x1122334455667788L)));
        assertEquals(new LiveRoomWire.Pong(-5L, 3), LiveRoomWire.decode(LiveRoomWire.pong(-5L, 3)));
        // The relay's own bytes (its test/wire.test.js): session 0x99, side 1, key 00..0f.
        LiveRoomWire.Leave leave = new LiveRoomWire.Leave(0x99, 1, key());
        assertEquals("080100000000000000000099" + "000102030405060708090a0b0c0d0e0f", hex(LiveRoomWire.leave(leave)));
        assertEquals(leave, LiveRoomWire.decode(LiveRoomWire.leave(leave)));
        assertEquals(28, LiveRoomWire.leave(leave).remaining());
        assertNull(LiveRoomWire.decode(packet("080100000000000000000099")), "version 1's bare LEAVE is not one any more");
        assertThrows(IllegalArgumentException.class, () -> LiveRoomWire.leave(new LiveRoomWire.Leave(0x99, 1, new byte[4])));
        LiveRoomWire.PeerGone gone = new LiveRoomWire.PeerGone(99, LiveRoomWire.GONE_SILENT);
        assertEquals(gone, LiveRoomWire.decode(LiveRoomWire.peerGone(gone)));
    }

    @Test
    @DisplayName("STATE is byte for byte what the relay's own code writes")
    void stateBytes() {
        LiveRoomWire.State sent = new LiveRoomWire.State(SESSION, 1, 7, 123456, 9,
            List.of(new Pose(1, -300, 64, 3200, -16384, 127, -127, 0x41, 0x38)),
            List.of(new LiveRoomWire.RawEvent(10, LiveRoomEvent.KIND_SWING, new byte[] {0, 1})));
        assertEquals("0601000701020304050607080001e24000090101fed400400c80c0007f81413801000a02020001",
            hex(LiveRoomWire.state(sent)));
    }

    @Test
    @DisplayName("state comes back whole: several players, several events")
    void state() {
        LiveRoomWire.State sent = new LiveRoomWire.State(123456789012345L, 1, 65535, 0xFFFFFFFFL, 65534,
            List.of(POSE, new Pose(0, 0, 0, 0, 0, 0, 0, 0, 0)),
            List.of(new LiveRoomWire.RawEvent(65535, 7, new byte[] {0, 2, 'h', 'i'}), new LiveRoomWire.RawEvent(0, 1, new byte[] {0, 1})));
        assertEquals(sent, LiveRoomWire.decode(LiveRoomWire.state(sent)));
    }

    @Test
    @DisplayName("an empty state is 20 bytes: the heartbeat")
    void emptyState() {
        LiveRoomWire.State sent = new LiveRoomWire.State(1, 0, 0, 0, 0, List.of(), List.of());
        assertEquals(20, LiveRoomWire.state(sent).remaining());
        assertEquals(sent, LiveRoomWire.decode(LiveRoomWire.state(sent)));
    }

    @Test
    @DisplayName("a state over 600 bytes or 16 players is refused before it is sent")
    void stateLimits() {
        List<LiveRoomWire.RawEvent> big = new ArrayList<>();
        for (int i = 0; i < 3; i++) big.add(new LiveRoomWire.RawEvent(i, 7, new byte[255]));
        assertThrows(IllegalArgumentException.class,
            () -> LiveRoomWire.state(new LiveRoomWire.State(1, 0, 0, 0, 0, List.of(), big)));
        List<Pose> crowd = new ArrayList<>();
        for (int i = 0; i < 17; i++) crowd.add(POSE);
        assertThrows(IllegalArgumentException.class,
            () -> LiveRoomWire.state(new LiveRoomWire.State(1, 0, 0, 0, 0, crowd, List.of())));
    }

    @Test
    @DisplayName("events fill a packet to about 480 bytes, and one of the longest always fits")
    void eventBudget() {
        assertEquals(480 - 12 - 8, LiveRoomWire.eventBudget(0));
        assertEquals(480 - 12 - 8 - 26, LiveRoomWire.eventBudget(2));
        assertEquals(4 + 255, LiveRoomWire.eventBudget(16), "16 poses leave under 259 of the 480, so the longest event sets it");
        LiveRoomWire.RawEvent longest = new LiveRoomWire.RawEvent(1, 7, new byte[255]);
        List<Pose> crowd = new ArrayList<>();
        for (int i = 0; i < 16; i++) crowd.add(POSE);
        assertTrue(LiveRoomWire.state(new LiveRoomWire.State(1, 0, 0, 0, 0, crowd, List.of(longest))).remaining() <= 600);
    }

    @Test
    @DisplayName("short, cut off, oversized and unknown packets read as nothing and never throw")
    void malformed() {
        assertNull(LiveRoomWire.decode(ByteBuffer.allocate(0)));
        assertNull(LiveRoomWire.decode(ByteBuffer.allocate(11)));
        assertNull(LiveRoomWire.decode(ByteBuffer.allocate(601)));
        ByteBuffer unknown = ByteBuffer.allocate(12).put(0, (byte) 77);
        assertNull(LiveRoomWire.decode(unknown));

        ByteBuffer whole = LiveRoomWire.state(new LiveRoomWire.State(5, 0, 1, 2, 3, List.of(POSE),
            List.of(new LiveRoomWire.RawEvent(1, 7, new byte[] {0, 1, 'x'}))));
        for (int cut = 12; cut < whole.limit(); cut++) {
            ByteBuffer shortened = whole.duplicate().limit(cut);
            assertNull(LiveRoomWire.decode(shortened), "cut at " + cut);
        }
        ByteBuffer matched = LiveRoomWire.matched(new LiveRoomWire.Matched(1, 2, 0, 0, 1, new byte[4], 0, 3, grant(),
            List.of(new LiveRoomWire.Peer(new UUID(1, 2), "Steve"))));
        for (int cut = 12; cut < matched.limit(); cut++) {
            assertNull(LiveRoomWire.decode(matched.duplicate().limit(cut)), "matched cut at " + cut);
        }
        ByteBuffer badRole = matched.duplicate().put(12 + 5, (byte) 9);
        assertNull(LiveRoomWire.decode(badRole));
        assertNull(LiveRoomWire.decode(LiveRoomWire.hello(new LiveRoomWire.Hello(1, 0, grant())).limit(30)));
        assertNull(LiveRoomWire.decode(LiveRoomWire.waiting(1).limit(14)));
    }

    @Test
    @DisplayName("decoding leaves the packet where it was")
    void decodeDoesNotConsume() {
        ByteBuffer packet = LiveRoomWire.waiting(5);
        LiveRoomWire.decode(packet);
        assertEquals(16, packet.remaining());
        assertEquals(LiveRoomWire.TYPE_WAITING, LiveRoomWire.typeOf(packet));
        assertEquals(-1, LiveRoomWire.typeOf(ByteBuffer.allocate(3)));
    }

    @Test
    @DisplayName("the side key is the last 16 bytes of the 45-byte grant")
    void sideKeyIsTheGrantsEnd() {
        byte[] grant = grant();
        LiveRoomWire.Matched matched = new LiveRoomWire.Matched(SESSION, 1, 0, LiveRoomWire.ROLE_HOST, 1, new byte[4], 0, 0,
            grant, List.of());
        assertEquals(16, matched.sideKey().length);
        assertArrayEquals(java.util.Arrays.copyOfRange(grant, 29, 45), matched.sideKey());
        assertEquals("Leave[session=102030405060708, side=0]", new LiveRoomWire.Leave(SESSION, 0, matched.sideKey()).toString(),
            "a key is never printed");
    }
}
