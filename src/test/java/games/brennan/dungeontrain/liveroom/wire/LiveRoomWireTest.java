package games.brennan.dungeontrain.liveroom.wire;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LiveRoomWireTest {

    private static final Pose POSE = new Pose(1, -300, 64, 3200, -16384, 127, -127, Pose.SNEAK | Pose.BLOCKING, 0x38);

    @Test
    @DisplayName("ping and pong come back with their nonce")
    void pingPong() {
        assertEquals(new LiveRoomWire.Ping(0x1122334455667788L), LiveRoomWire.decode(LiveRoomWire.ping(0x1122334455667788L)));
        assertEquals(new LiveRoomWire.Pong(-5L), LiveRoomWire.decode(LiveRoomWire.pong(-5L)));
    }

    @Test
    @DisplayName("join comes back whole, in the prototype's layout")
    void join() {
        byte[] ticket = new byte[LiveRoomWire.TICKET_BYTES];
        for (int i = 0; i < ticket.length; i++) ticket[i] = (byte) (i * 7);
        LiveRoomWire.Join sent = new LiveRoomWire.Join(ticket, 0xCAFEBABE, -42,
            List.of(new LiveRoomWire.RegionPing(2, 65535), new LiveRoomWire.RegionPing(0, 12)), List.of(-3, 120));
        ByteBuffer packet = LiveRoomWire.join(sent);
        // header 12 + ticket 32 + build 4 + room set 4 + count 1 + 2 pings of 3 + count 1 + 2 keys of 2
        assertEquals(12 + 32 + 4 + 4 + 1 + 6 + 1 + 4, packet.remaining());
        assertEquals(LiveRoomWire.TYPE_JOIN, packet.get(0));
        assertEquals(0xCAFEBABE, packet.getInt(12 + 32));

        LiveRoomWire.Join back = assertInstanceOf(LiveRoomWire.Join.class, LiveRoomWire.decode(packet));
        assertArrayEquals(ticket, back.ticket());
        assertEquals(sent.build(), back.build());
        assertEquals(sent.roomSet(), back.roomSet());
        assertEquals(sent.pings(), back.pings());
        assertEquals(sent.keys(), back.keys());
    }

    @Test
    @DisplayName("join refuses a ticket of the wrong length")
    void joinTicketLength() {
        assertThrows(IllegalArgumentException.class,
            () -> LiveRoomWire.join(new LiveRoomWire.Join(new byte[8], 1, 2, List.of(), List.of())));
    }

    @Test
    @DisplayName("queued, matched, leave and peer gone come back whole")
    void smallPackets() {
        assertEquals(new LiveRoomWire.Queued(), LiveRoomWire.decode(LiveRoomWire.queued()));
        LiveRoomWire.Matched matched = new LiveRoomWire.Matched(0xFEDCBA9876543210L, 1, 65535, -77);
        assertEquals(matched, LiveRoomWire.decode(LiveRoomWire.matched(matched)));
        assertEquals(25, LiveRoomWire.matched(matched).remaining() + 6, "the design's 25 bytes counts the relay address");
        LiveRoomWire.Leave leave = new LiveRoomWire.Leave(99, 1);
        assertEquals(leave, LiveRoomWire.decode(LiveRoomWire.leave(leave)));
        assertEquals(12, LiveRoomWire.leave(leave).remaining());
        LiveRoomWire.PeerGone gone = new LiveRoomWire.PeerGone(99, 2);
        assertEquals(gone, LiveRoomWire.decode(LiveRoomWire.peerGone(gone)));
    }

    @Test
    @DisplayName("the prototype's peer gone has no body and still reads")
    void peerGoneWithoutReason() {
        ByteBuffer bare = ByteBuffer.allocate(12).put((byte) LiveRoomWire.TYPE_PEER_GONE).put((byte) 0)
            .putShort((short) 0).putLong(42).flip();
        assertEquals(new LiveRoomWire.PeerGone(42, 0), LiveRoomWire.decode(bare));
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
    @DisplayName("the event budget is what is left of 600 bytes")
    void eventBudget() {
        assertEquals(600 - 12 - 8, LiveRoomWire.eventBudget(0));
        assertEquals(600 - 12 - 8 - 26, LiveRoomWire.eventBudget(2));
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
        ByteBuffer cutMatched = LiveRoomWire.matched(new LiveRoomWire.Matched(1, 0, 1, 1)).limit(15);
        assertNull(LiveRoomWire.decode(cutMatched));
    }

    @Test
    @DisplayName("decoding leaves the packet where it was")
    void decodeDoesNotConsume() {
        ByteBuffer packet = LiveRoomWire.queued();
        LiveRoomWire.decode(packet);
        assertEquals(12, packet.remaining());
        assertEquals(LiveRoomWire.TYPE_QUEUED, LiveRoomWire.typeOf(packet));
        assertEquals(-1, LiveRoomWire.typeOf(ByteBuffer.allocate(3)));
    }
}
