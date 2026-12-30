package games.brennan.dungeontrain.liveroom.wire;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The live room relay's packets: one UDP datagram each, big-endian.
 *
 * <p>Every packet starts with 12 bytes: type, flags (bit 0 = side, once matched), a per-sender
 * counter, and the session id from {@link Matched} (0 before a match). The relay reads only those
 * 12 bytes of anything that has a session and forwards the rest untouched, so the body of
 * {@link State} is this mod's own business. The layout follows the relay prototype's
 * {@code proto.js}; where it differs (several players a side, names for numbers) the hand-over note
 * beside the design says so.</p>
 *
 * <pre>
 *   JOIN      ticket[32] build:u32 roomSet:u32 nPings:u8 {region:u8 ms:u16}* nKeys:u8 {key:i16}*
 *   MATCHED   side:u8 room:u16 seed:u32
 *   STATE     time:u32 ack:u16 nPlayers:u8 {pose[13]}* nEvents:u8 {number:u16 kind:u8 len:u8 body}*
 *   PEER_GONE [reason:u8]
 *   PING/PONG nonce:u64
 *   QUEUED, LEAVE: no body
 * </pre>
 */
public final class LiveRoomWire {

    public static final int HEADER_BYTES = 12;
    /** The relay drops anything bigger. */
    public static final int MAX_PACKET_BYTES = 600;
    public static final int TICKET_BYTES = 32;
    /** Players one side may describe in one packet. */
    public static final int MAX_PLAYERS = 16;

    public static final int TYPE_PING = 1;
    public static final int TYPE_PONG = 2;
    public static final int TYPE_JOIN = 3;
    public static final int TYPE_QUEUED = 4;
    public static final int TYPE_MATCHED = 5;
    public static final int TYPE_STATE = 6;
    public static final int TYPE_LEAVE = 8;
    public static final int TYPE_PEER_GONE = 9;

    /** Side A: was waiting first, so its room is the one the other joins. */
    public static final int SIDE_HOST = 0;
    public static final int SIDE_JOINER = 1;

    /** Bytes of a {@link State} before its poses and events: time, ack, player count, event count. */
    public static final int STATE_FIXED_BYTES = 4 + 2 + 1 + 1;

    private LiveRoomWire() {}

    /** Any packet, decoded. */
    public sealed interface Message {}

    public record Ping(long nonce) implements Message {}

    public record Pong(long nonce) implements Message {}

    /** One measured relay: which region, and how many milliseconds away. */
    public record RegionPing(int region, int ms) {}

    /**
     * "This world is looking."
     *
     * @param ticket  proof of who is asking, {@link #TICKET_BYTES} bytes
     * @param build   both sides must match: a hash of the packet code version
     * @param roomSet both sides must match: a hash of the room and the mode
     * @param keys    numbers the pairing may sort by (carriage, party size)
     */
    public record Join(byte[] ticket, int build, int roomSet, List<RegionPing> pings, List<Integer> keys)
        implements Message {}

    /** "Still looking": the relay's answer to each {@link Join} while nobody fits. */
    public record Queued() implements Message {}

    public record Matched(long session, int side, int room, int seed) implements Message {}

    /**
     * One side's players and its unacked events.
     *
     * @param counter the sender's packet counter, so a late packet's poses can be told from a new one's
     * @param time    the sender's clock in 0.1 ms steps, for smoothing
     * @param ack     the last event number taken in order from the other side
     */
    public record State(long session, int side, int counter, long time, int ack, List<Pose> poses,
                        List<RawEvent> events) implements Message {}

    public record Leave(long session, int side) implements Message {}

    public record PeerGone(long session, int reason) implements Message {}

    /** An event as it rides in a packet: its number, its kind and its body. */
    public record RawEvent(int number, int kind, byte[] data) {
        @Override public boolean equals(Object o) {
            return o instanceof RawEvent e && number == e.number && kind == e.kind && Arrays.equals(data, e.data);
        }

        @Override public int hashCode() {
            return 31 * (31 * number + kind) + Arrays.hashCode(data);
        }
    }

    // ---- encode ----

    public static ByteBuffer ping(long nonce) {
        return header(TYPE_PING, 0, 0, 0, 8).putLong(nonce).flip();
    }

    public static ByteBuffer pong(long nonce) {
        return header(TYPE_PONG, 0, 0, 0, 8).putLong(nonce).flip();
    }

    public static ByteBuffer join(Join join) {
        if (join.ticket().length != TICKET_BYTES) {
            throw new IllegalArgumentException("ticket must be " + TICKET_BYTES + " bytes");
        }
        if (join.pings().size() > 255 || join.keys().size() > 255) {
            throw new IllegalArgumentException("too many pings or keys");
        }
        ByteBuffer out = header(TYPE_JOIN, 0, 0, 0,
            TICKET_BYTES + 4 + 4 + 1 + join.pings().size() * 3 + 1 + join.keys().size() * 2);
        out.put(join.ticket()).putInt(join.build()).putInt(join.roomSet());
        out.put((byte) join.pings().size());
        for (RegionPing ping : join.pings()) {
            out.put((byte) ping.region()).putShort((short) WireBytes.clampU16(ping.ms()));
        }
        out.put((byte) join.keys().size());
        for (int key : join.keys()) {
            out.putShort((short) WireBytes.clampI16(key));
        }
        return out.flip();
    }

    public static ByteBuffer queued() {
        return header(TYPE_QUEUED, 0, 0, 0, 0).flip();
    }

    public static ByteBuffer matched(Matched matched) {
        return header(TYPE_MATCHED, matched.side(), 0, matched.session(), 7)
            .put((byte) matched.side()).putShort((short) matched.room()).putInt(matched.seed()).flip();
    }

    /** @throws IllegalArgumentException when the packet would be over {@link #MAX_PACKET_BYTES} */
    public static ByteBuffer state(State state) {
        if (state.poses().size() > MAX_PLAYERS || state.events().size() > 255) {
            throw new IllegalArgumentException("too many players or events for one packet");
        }
        int body = STATE_FIXED_BYTES + state.poses().size() * Pose.BYTES;
        for (RawEvent event : state.events()) {
            if (event.data().length > LiveRoomEvent.MAX_BODY_BYTES) {
                throw new IllegalArgumentException("event body over " + LiveRoomEvent.MAX_BODY_BYTES + " bytes");
            }
            body += EventOutbox.EVENT_HEADER_BYTES + event.data().length;
        }
        if (HEADER_BYTES + body > MAX_PACKET_BYTES) {
            throw new IllegalArgumentException("state packet is " + (HEADER_BYTES + body) + " bytes, the most is " + MAX_PACKET_BYTES);
        }
        ByteBuffer out = header(TYPE_STATE, state.side(), state.counter(), state.session(), body);
        out.putInt((int) state.time()).putShort((short) state.ack());
        out.put((byte) state.poses().size());
        for (Pose pose : state.poses()) {
            pose.write(out);
        }
        out.put((byte) state.events().size());
        for (RawEvent event : state.events()) {
            out.putShort((short) event.number()).put((byte) event.kind()).put((byte) event.data().length).put(event.data());
        }
        return out.flip();
    }

    public static ByteBuffer leave(Leave leave) {
        return header(TYPE_LEAVE, leave.side(), 0, leave.session(), 0).flip();
    }

    public static ByteBuffer peerGone(PeerGone gone) {
        return header(TYPE_PEER_GONE, 0, 0, gone.session(), 1).put((byte) gone.reason()).flip();
    }

    /** How many bytes of events fit beside {@code players} poses in one state packet. */
    public static int eventBudget(int players) {
        return MAX_PACKET_BYTES - HEADER_BYTES - STATE_FIXED_BYTES - players * Pose.BYTES;
    }

    // ---- decode ----

    /** The type byte of {@code packet}, or -1 when it is too short to have one. Reads nothing. */
    public static int typeOf(ByteBuffer packet) {
        return packet.remaining() < HEADER_BYTES ? -1 : packet.get(packet.position()) & 0xff;
    }

    /**
     * The packet in {@code packet}, or null when it is not one: too short, too long, cut off, or of a
     * type this build does not know. Never throws.
     */
    public static Message decode(ByteBuffer packet) {
        if (packet.remaining() < HEADER_BYTES || packet.remaining() > MAX_PACKET_BYTES) return null;
        ByteBuffer in = packet.duplicate();
        try {
            int type = WireBytes.u8(in);
            int side = WireBytes.u8(in) & 1;
            int counter = WireBytes.u16(in);
            long session = in.getLong();
            return switch (type) {
                case TYPE_PING -> new Ping(in.getLong());
                case TYPE_PONG -> new Pong(in.getLong());
                case TYPE_JOIN -> readJoin(in);
                case TYPE_QUEUED -> new Queued();
                case TYPE_MATCHED -> new Matched(session, WireBytes.u8(in) & 1, WireBytes.u16(in), in.getInt());
                case TYPE_STATE -> readState(in, session, side, counter);
                case TYPE_LEAVE -> new Leave(session, side);
                case TYPE_PEER_GONE -> new PeerGone(session, in.hasRemaining() ? WireBytes.u8(in) : 0);
                default -> null;
            };
        } catch (RuntimeException cutOff) {
            return null;
        }
    }

    private static Join readJoin(ByteBuffer in) {
        byte[] ticket = new byte[TICKET_BYTES];
        in.get(ticket);
        int build = in.getInt();
        int roomSet = in.getInt();
        int nPings = WireBytes.u8(in);
        List<RegionPing> pings = new ArrayList<>(nPings);
        for (int i = 0; i < nPings; i++) {
            pings.add(new RegionPing(WireBytes.u8(in), WireBytes.u16(in)));
        }
        int nKeys = WireBytes.u8(in);
        List<Integer> keys = new ArrayList<>(nKeys);
        for (int i = 0; i < nKeys; i++) {
            keys.add((int) in.getShort());
        }
        return new Join(ticket, build, roomSet, List.copyOf(pings), List.copyOf(keys));
    }

    private static State readState(ByteBuffer in, long session, int side, int counter) {
        long time = in.getInt() & 0xffffffffL;
        int ack = WireBytes.u16(in);
        int nPlayers = WireBytes.u8(in);
        if (nPlayers > MAX_PLAYERS) throw new IllegalArgumentException("too many players");
        List<Pose> poses = new ArrayList<>(nPlayers);
        for (int i = 0; i < nPlayers; i++) {
            poses.add(Pose.read(in));
        }
        int nEvents = WireBytes.u8(in);
        List<RawEvent> events = new ArrayList<>(nEvents);
        for (int i = 0; i < nEvents; i++) {
            int number = WireBytes.u16(in);
            int kind = WireBytes.u8(in);
            byte[] data = new byte[WireBytes.u8(in)];
            in.get(data);
            events.add(new RawEvent(number, kind, data));
        }
        return new State(session, side, counter, time, ack, List.copyOf(poses), List.copyOf(events));
    }

    private static ByteBuffer header(int type, int side, int counter, long session, int bodyBytes) {
        return ByteBuffer.allocate(HEADER_BYTES + bodyBytes)
            .put((byte) type).put((byte) (side & 1)).putShort((short) counter).putLong(session);
    }
}
