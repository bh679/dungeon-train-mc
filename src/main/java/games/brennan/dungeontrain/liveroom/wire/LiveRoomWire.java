package games.brennan.dungeontrain.liveroom.wire;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * The live room relay's packets: one UDP datagram each, big-endian. This is the relay's protocol
 * version 2 (its {@code PROTOCOL.md} and {@code src/wire.js}); the relay's files win where the two
 * ever differ.
 *
 * <p>Every packet starts with 12 bytes: type, flags (bit 0 = side, once matched), a per-sender
 * counter, and the session id (0 before a match). The relay reads only those 12 bytes of a
 * {@link State} and forwards the rest untouched, so the body of a state packet is this mod's own.</p>
 *
 * <pre>
 *   PING/PONG  nonce:u64                              (a PONG carries the relay's region in flags)
 *   LOOK       lookId:u32 build:u32 room:u32 mode:u8 inside:u8 carriage:u16 nPlayers:u8
 *              nPings:u8 {region:u8 ms:u16}* ticketLen:u16 ticket
 *   WAITING    lookId:u32
 *   REFUSED    lookId:u32 reason:u8
 *   CANCEL     lookId:u32
 *   MATCHED    lookId:u32 side:u8 role:u8 region:u8 ip[4] port:u16 seed:u32 grant[45]
 *              nPlayers:u8 {uuid[16] nameLen:u8 name}*
 *   HELLO      grant[45]
 *   HELLO_ACK  no body                                (flags bit 1 = the other world is here too)
 *   STATE      time:u32 ack:u16 nPoses:u8 {pose[13]}* nEvents:u8 {number:u16 kind:u8 len:u8 body}*
 *   LEAVE      sideKey[16]
 *   PEER_GONE  reason:u8
 *   RESULT     {@link RoomResult}, 15 bytes, then sideKey[16]
 *   RESULT_ACK no body
 * </pre>
 *
 * <p>The side key is the last {@link #SIDE_KEY_BYTES} bytes of this world's grant. The other world
 * never sees it, so it cannot end the room or hand in a result in this world's name. The relay drops
 * a LEAVE or RESULT without the right one, with no reply.</p>
 */
public final class LiveRoomWire {

    public static final int HEADER_BYTES = 12;
    /** The relay drops anything bigger. */
    public static final int MAX_PACKET_BYTES = 600;
    /** A session grant: opaque to a world, which only hands it back in {@link Hello}. */
    public static final int GRANT_BYTES = 45;
    /** The end of a grant, sent back with {@link Leave} and {@link Result}. Never log it. */
    public static final int SIDE_KEY_BYTES = 16;
    /** Players one side may describe in one packet. */
    public static final int MAX_PLAYERS = 16;

    public static final int TYPE_PING = 1;
    public static final int TYPE_PONG = 2;
    public static final int TYPE_LOOK = 3;
    public static final int TYPE_WAITING = 4;
    public static final int TYPE_MATCHED = 5;
    public static final int TYPE_STATE = 6;
    public static final int TYPE_LEAVE = 8;
    public static final int TYPE_PEER_GONE = 9;
    public static final int TYPE_CANCEL = 10;
    public static final int TYPE_RESULT = 11;
    public static final int TYPE_REFUSED = 12;
    public static final int TYPE_RESULT_ACK = 13;
    public static final int TYPE_HELLO = 14;
    public static final int TYPE_HELLO_ACK = 15;

    /**
     * What every look carries in its mode byte. Shared rooms are for Ranked worlds only, and a world
     * that is not Ranked never sends a look at all, so there is no other value.
     */
    public static final int MODE_RANKED = 0;

    /** The host's room is the one the other joins: it may already be inside. */
    public static final int ROLE_HOST = 0;
    public static final int ROLE_JOINER = 1;

    public static final int REFUSED_BAD_TICKET = 1;
    public static final int REFUSED_EXPIRED_TICKET = 2;
    public static final int REFUSED_MALFORMED = 3;
    public static final int REFUSED_LOBBY_FULL = 4;
    /** Asking again changes nothing: stop looking. */
    public static final int REFUSED_NOT_RANKED = 5;

    public static final int GONE_LEFT = 1;
    public static final int GONE_SILENT = 2;
    public static final int GONE_TIME_UP = 3;
    public static final int GONE_ENDED = 4;

    private static final int FLAG_SIDE = 1;
    private static final int FLAG_PEER_PRESENT = 2;

    /** Bytes of a {@link State} before its poses and events: time, ack, pose count, event count. */
    public static final int STATE_FIXED_BYTES = 4 + 2 + 1 + 1;
    /** The relay's figure: a state packet carries events only up to about this many bytes in all. */
    public static final int STATE_EVENT_PACKET_BYTES = 480;

    private LiveRoomWire() {}

    /** Any packet, decoded. */
    public sealed interface Message {}

    public record Ping(long nonce) implements Message {}

    public record Pong(long nonce, int region) implements Message {}

    /** One measured relay: which region, and how many milliseconds away. */
    public record RegionPing(int region, int ms) {}

    /**
     * "This world is looking." Sent about once a second; it is the heartbeat too.
     *
     * @param lookId  one per room visit, picked by the world
     * @param build   both sides must match: the packet code version's low 32 bits
     * @param room    both sides must match: the size key, equal when a room copy from one world fits the other
     * @param inside  a player is already in the room
     * @param players players on this side
     * @param ticket  proof of who is asking, signed elsewhere. Never log it.
     */
    public record Look(int lookId, int build, int room, boolean inside, int carriage, int players,
                       List<RegionPing> pings, String ticket) implements Message {
        @Override public String toString() {
            return "Look[lookId=" + lookId + ", room=" + room + ", inside=" + inside + "]";
        }
    }

    /** "Still looking": the relay's answer to each {@link Look} while nobody fits. */
    public record Waiting(int lookId) implements Message {}

    public record Refused(int lookId, int reason) implements Message {}

    public record Cancel(int lookId) implements Message {}

    /** One of the other side's players, for the skin. */
    public record Peer(UUID id, String name) {}

    /**
     * @param address IPv4 of the relay that carries the room; all zero means the one {@link Look} went to
     * @param seed    the same number on both sides, for anything the two must roll alike
     * @param grant   {@link #GRANT_BYTES} bytes to hand back in {@link Hello}. Never log it.
     * @param players the OTHER side's players
     */
    public record Matched(long session, int lookId, int side, int role, int region, byte[] address, int port,
                          int seed, byte[] grant, List<Peer> players) implements Message {
        public boolean sameRelay() {
            return (address[0] | address[1] | address[2] | address[3]) == 0;
        }

        /** What {@link Leave} and {@link Result} must end with: the last bytes of the grant. */
        public byte[] sideKey() {
            return Arrays.copyOfRange(grant, GRANT_BYTES - SIDE_KEY_BYTES, GRANT_BYTES);
        }

        @Override public String toString() {
            return "Matched[session=" + Long.toHexString(session) + ", side=" + side + ", role=" + role + "]";
        }
    }

    public record Hello(long session, int side, byte[] grant) implements Message {
        @Override public String toString() {
            return "Hello[session=" + Long.toHexString(session) + ", side=" + side + "]";
        }
    }

    /** @param peerPresent the other world has said hello too, so state packets are now passed on */
    public record HelloAck(long session, int side, boolean peerPresent) implements Message {}

    /**
     * One side's players and its unacked events.
     *
     * @param counter the sender's packet counter, so a late packet's poses can be told from a new one's
     * @param time    the sender's clock in 0.1 ms steps, for smoothing
     * @param ack     the last event number taken in order from the other side
     */
    public record State(long session, int side, int counter, long time, int ack, List<Pose> poses,
                        List<RawEvent> events) implements Message {}

    /** @param key this side's {@link Matched#sideKey()}. Never log it. */
    public record Leave(long session, int side, byte[] key) implements Message {
        @Override public boolean equals(Object o) {
            return o instanceof Leave l && session == l.session && side == l.side && Arrays.equals(key, l.key);
        }

        @Override public int hashCode() {
            return 31 * (31 * Long.hashCode(session) + side) + Arrays.hashCode(key);
        }

        @Override public String toString() {
            return "Leave[session=" + Long.toHexString(session) + ", side=" + side + "]";
        }
    }

    public record PeerGone(long session, int reason) implements Message {}

    /** @param key this side's {@link Matched#sideKey()}. Never log it. */
    public record Result(long session, int side, RoomResult result, byte[] key) implements Message {
        @Override public boolean equals(Object o) {
            return o instanceof Result r && session == r.session && side == r.side && result.equals(r.result)
                && Arrays.equals(key, r.key);
        }

        @Override public int hashCode() {
            return 31 * (31 * (31 * Long.hashCode(session) + side) + result.hashCode()) + Arrays.hashCode(key);
        }

        @Override public String toString() {
            return "Result[session=" + Long.toHexString(session) + ", side=" + side + ", " + result + "]";
        }
    }

    public record ResultAck(long session, int side) implements Message {}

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

    public static ByteBuffer pong(long nonce, int region) {
        return header(TYPE_PONG, region, 0, 0, 8).putLong(nonce).flip();
    }

    /** @throws IllegalArgumentException when the ticket makes the packet over {@link #MAX_PACKET_BYTES} */
    public static ByteBuffer look(Look look) {
        byte[] ticket = look.ticket().getBytes(StandardCharsets.ISO_8859_1);
        if (look.pings().size() > 255) throw new IllegalArgumentException("too many pings");
        int body = 4 + 4 + 4 + 1 + 1 + 2 + 1 + 1 + look.pings().size() * 3 + 2 + ticket.length;
        if (HEADER_BYTES + body > MAX_PACKET_BYTES) {
            throw new IllegalArgumentException("look packet is " + (HEADER_BYTES + body) + " bytes, the most is " + MAX_PACKET_BYTES);
        }
        ByteBuffer out = header(TYPE_LOOK, 0, 0, 0, body);
        out.putInt(look.lookId()).putInt(look.build()).putInt(look.room());
        out.put((byte) MODE_RANKED);
        WireBytes.putFlag(out, look.inside());
        out.putShort((short) WireBytes.clampU16(look.carriage()));
        out.put((byte) Math.max(1, Math.min(255, look.players())));
        out.put((byte) look.pings().size());
        for (RegionPing ping : look.pings()) {
            out.put((byte) ping.region()).putShort((short) WireBytes.clampU16(ping.ms()));
        }
        out.putShort((short) ticket.length).put(ticket);
        return out.flip();
    }

    public static ByteBuffer waiting(int lookId) {
        return header(TYPE_WAITING, 0, 0, 0, 4).putInt(lookId).flip();
    }

    public static ByteBuffer refused(int lookId, int reason) {
        return header(TYPE_REFUSED, 0, 0, 0, 5).putInt(lookId).put((byte) reason).flip();
    }

    public static ByteBuffer cancel(int lookId) {
        return header(TYPE_CANCEL, 0, 0, 0, 4).putInt(lookId).flip();
    }

    public static ByteBuffer matched(Matched matched) {
        if (matched.address().length != 4) throw new IllegalArgumentException("address must be 4 bytes");
        requireGrant(matched.grant());
        if (matched.players().size() > 255) throw new IllegalArgumentException("too many players");
        ByteBuffer out = ByteBuffer.allocate(MAX_PACKET_BYTES * 2);
        putHeader(out, TYPE_MATCHED, matched.side(), 0, matched.session());
        out.putInt(matched.lookId()).put((byte) matched.side()).put((byte) matched.role()).put((byte) matched.region());
        out.put(matched.address()).putShort((short) matched.port()).putInt(matched.seed()).put(matched.grant());
        out.put((byte) matched.players().size());
        for (Peer peer : matched.players()) {
            byte[] name = peer.name().getBytes(StandardCharsets.ISO_8859_1);
            if (name.length > 255) throw new IllegalArgumentException("name too long");
            out.putLong(peer.id().getMostSignificantBits()).putLong(peer.id().getLeastSignificantBits());
            out.put((byte) name.length).put(name);
        }
        return out.flip();
    }

    public static ByteBuffer hello(Hello hello) {
        requireGrant(hello.grant());
        return header(TYPE_HELLO, hello.side(), 0, hello.session(), GRANT_BYTES).put(hello.grant()).flip();
    }

    public static ByteBuffer helloAck(HelloAck ack) {
        int flags = (ack.side() & FLAG_SIDE) | (ack.peerPresent() ? FLAG_PEER_PRESENT : 0);
        return header(TYPE_HELLO_ACK, flags, 0, ack.session(), 0).flip();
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
        ByteBuffer out = header(TYPE_STATE, state.side() & FLAG_SIDE, state.counter(), state.session(), body);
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
        requireSideKey(leave.key());
        return header(TYPE_LEAVE, leave.side() & FLAG_SIDE, 0, leave.session(), SIDE_KEY_BYTES).put(leave.key()).flip();
    }

    public static ByteBuffer peerGone(PeerGone gone) {
        return header(TYPE_PEER_GONE, 0, 0, gone.session(), 1).put((byte) gone.reason()).flip();
    }

    public static ByteBuffer result(Result result) {
        requireSideKey(result.key());
        ByteBuffer out = header(TYPE_RESULT, result.side() & FLAG_SIDE, 0, result.session(), RoomResult.BYTES + SIDE_KEY_BYTES);
        result.result().write(out);
        return out.put(result.key()).flip();
    }

    public static ByteBuffer resultAck(ResultAck ack) {
        return header(TYPE_RESULT_ACK, ack.side() & FLAG_SIDE, 0, ack.session(), 0).flip();
    }

    /**
     * How many bytes of events ride beside {@code players} poses in one state packet: the relay's
     * {@link #STATE_EVENT_PACKET_BYTES} rule, and always room for one event of the longest size.
     */
    public static int eventBudget(int players) {
        int fixed = HEADER_BYTES + STATE_FIXED_BYTES + players * Pose.BYTES;
        int oneLongest = EventOutbox.EVENT_HEADER_BYTES + LiveRoomEvent.MAX_BODY_BYTES;
        return Math.min(MAX_PACKET_BYTES - fixed, Math.max(STATE_EVENT_PACKET_BYTES - fixed, oneLongest));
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
            int flags = WireBytes.u8(in);
            int side = flags & FLAG_SIDE;
            int counter = WireBytes.u16(in);
            long session = in.getLong();
            return switch (type) {
                case TYPE_PING -> new Ping(in.getLong());
                case TYPE_PONG -> new Pong(in.getLong(), flags);
                case TYPE_LOOK -> readLook(in);
                case TYPE_WAITING -> new Waiting(in.getInt());
                case TYPE_REFUSED -> new Refused(in.getInt(), in.hasRemaining() ? WireBytes.u8(in) : 0);
                case TYPE_CANCEL -> new Cancel(in.getInt());
                case TYPE_MATCHED -> readMatched(in, session);
                case TYPE_HELLO -> new Hello(session, side, bytes(in, GRANT_BYTES));
                case TYPE_HELLO_ACK -> new HelloAck(session, side, (flags & FLAG_PEER_PRESENT) != 0);
                case TYPE_STATE -> readState(in, session, side, counter);
                case TYPE_LEAVE -> new Leave(session, side, bytes(in, SIDE_KEY_BYTES));
                case TYPE_PEER_GONE -> new PeerGone(session, in.hasRemaining() ? WireBytes.u8(in) : 0);
                case TYPE_RESULT -> new Result(session, side, RoomResult.read(in), bytes(in, SIDE_KEY_BYTES));
                case TYPE_RESULT_ACK -> new ResultAck(session, side);
                default -> null;
            };
        } catch (RuntimeException cutOff) {
            return null;
        }
    }

    private static Look readLook(ByteBuffer in) {
        int lookId = in.getInt();
        int build = in.getInt();
        int room = in.getInt();
        if (WireBytes.u8(in) != MODE_RANKED) return null;   // no other mode exists
        boolean inside = WireBytes.u8(in) == 1;
        int carriage = WireBytes.u16(in);
        int players = WireBytes.u8(in);
        int nPings = WireBytes.u8(in);
        List<RegionPing> pings = new ArrayList<>(nPings);
        for (int i = 0; i < nPings; i++) {
            pings.add(new RegionPing(WireBytes.u8(in), WireBytes.u16(in)));
        }
        String ticket = new String(bytes(in, WireBytes.u16(in)), StandardCharsets.ISO_8859_1);
        return new Look(lookId, build, room, inside, carriage, players, List.copyOf(pings), ticket);
    }

    private static Matched readMatched(ByteBuffer in, long session) {
        int lookId = in.getInt();
        int side = WireBytes.u8(in) & FLAG_SIDE;
        int role = WireBytes.u8(in);
        int region = WireBytes.u8(in);
        byte[] address = bytes(in, 4);
        int port = WireBytes.u16(in);
        int seed = in.getInt();
        byte[] grant = bytes(in, GRANT_BYTES);
        int nPlayers = WireBytes.u8(in);
        List<Peer> players = new ArrayList<>(nPlayers);
        for (int i = 0; i < nPlayers; i++) {
            UUID id = new UUID(in.getLong(), in.getLong());
            players.add(new Peer(id, new String(bytes(in, WireBytes.u8(in)), StandardCharsets.ISO_8859_1)));
        }
        if (role != ROLE_HOST && role != ROLE_JOINER) throw new IllegalArgumentException("unknown role");
        return new Matched(session, lookId, side, role, region, address, port, seed, grant, List.copyOf(players));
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
            events.add(new RawEvent(number, kind, bytes(in, WireBytes.u8(in))));
        }
        return new State(session, side, counter, time, ack, List.copyOf(poses), List.copyOf(events));
    }

    private static byte[] bytes(ByteBuffer in, int count) {
        byte[] out = new byte[count];
        in.get(out);
        return out;
    }

    private static void requireGrant(byte[] grant) {
        if (grant.length != GRANT_BYTES) throw new IllegalArgumentException("grant must be " + GRANT_BYTES + " bytes");
    }

    private static void requireSideKey(byte[] key) {
        if (key.length != SIDE_KEY_BYTES) throw new IllegalArgumentException("side key must be " + SIDE_KEY_BYTES + " bytes");
    }

    private static ByteBuffer header(int type, int flags, int counter, long session, int bodyBytes) {
        return putHeader(ByteBuffer.allocate(HEADER_BYTES + bodyBytes), type, flags, counter, session);
    }

    private static ByteBuffer putHeader(ByteBuffer out, int type, int flags, int counter, long session) {
        return out.put((byte) type).put((byte) flags).putShort((short) counter).putLong(session);
    }
}
