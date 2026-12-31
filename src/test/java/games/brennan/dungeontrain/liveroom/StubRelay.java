package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;
import games.brennan.dungeontrain.liveroom.wire.RoomResult;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The real relay's rules (its protocol version 2), cut to what the tests need, in Java: pair two LOOKs
 * with the same build and size key and different tickets, one of them inside its room and one not,
 * the inside one as host; take a HELLO with the right grant from each; then forward state blind, pass
 * on LEAVE as PEER_GONE, and ack a RESULT. A LEAVE or RESULT that does not end with its side's key is
 * dropped with no reply and counted in {@link #dropped}. Every LOOK is read in full. It checks no
 * signatures: a ticket of {@link #BAD_TICKET} or {@link #NOT_RANKED_TICKET} is refused, any other is
 * taken. Loopback only. The real thing is exercised by
 * {@code scripts/liveroom/two-world-check.sh}.
 */
final class StubRelay implements AutoCloseable {

    static final String BAD_TICKET = "dtr1.refuse.me";
    static final String NOT_RANKED_TICKET = "dtr1.not.ranked";
    /** A world of the shipped carriage size, for tests that do not care. */
    static final LiveRoomFit FIT = new LiveRoomFit(9, 7, 7, 1);

    private record Looking(SocketAddress from, int lookId, String ticket, int build, int room, boolean inside) {
        boolean fits(Looking other) {
            return build == other.build && room == other.room && inside != other.inside
                && !from.equals(other.from) && !ticket.equals(other.ticket);
        }
    }

    private static final class Room {
        final byte[][] grants = new byte[2][];
        final SocketAddress[] sides = new SocketAddress[2];
        boolean ended;
    }

    /** Every RESULT taken, for the tests to read. */
    final List<RoomResult> results = new CopyOnWriteArrayList<>();
    /** LEAVEs and RESULTs dropped for a wrong side key. */
    final AtomicInteger dropped = new AtomicInteger();

    private final DatagramSocket socket;
    private final List<Looking> lobby = new ArrayList<>();
    private final Map<Long, Room> rooms = new HashMap<>();
    private long nextSession = 1_000;

    StubRelay() throws IOException {
        // 127.0.0.1 by its bytes: getLoopbackAddress() is ::1 in a JVM told to prefer IPv6, and the
        // tests dial 127.0.0.1.
        socket = new DatagramSocket(0, InetAddress.getByAddress(new byte[] {127, 0, 0, 1}));
        Thread thread = new Thread(this::run, "StubRelay");
        thread.setDaemon(true);
        thread.start();
    }

    int port() {
        return socket.getLocalPort();
    }

    private void run() {
        byte[] buffer = new byte[2_048];
        while (!socket.isClosed()) {
            try {
                DatagramPacket in = new DatagramPacket(buffer, buffer.length);
                socket.receive(in);
                handle(in.getSocketAddress(), Arrays.copyOf(in.getData(), in.getLength()));
            } catch (IOException closed) {
                return;
            }
        }
    }

    private void handle(SocketAddress from, byte[] bytes) throws IOException {
        LiveRoomWire.Message message = LiveRoomWire.decode(ByteBuffer.wrap(bytes));
        if (message instanceof LiveRoomWire.Look look) {
            onLook(from, look);
        } else if (message instanceof LiveRoomWire.Cancel cancel) {
            lobby.removeIf(looking -> looking.from().equals(from) && looking.lookId() == cancel.lookId());
        } else if (message instanceof LiveRoomWire.Hello hello) {
            Room room = rooms.get(hello.session());
            if (room == null || !Arrays.equals(room.grants[hello.side()], hello.grant())) return;
            if (room.ended) {
                send(from, LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(hello.session(), LiveRoomWire.GONE_ENDED)));
                return;
            }
            room.sides[hello.side()] = from;
            SocketAddress other = room.sides[1 - hello.side()];
            if (other != null) send(other, LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(hello.session(), 1 - hello.side(), true)));
            send(from, LiveRoomWire.helloAck(new LiveRoomWire.HelloAck(hello.session(), hello.side(), other != null)));
        } else if (message instanceof LiveRoomWire.State state) {
            Room room = sideOf(from, state.session(), state.side());
            if (room != null && !room.ended && room.sides[1 - state.side()] != null) {
                send(room.sides[1 - state.side()], ByteBuffer.wrap(bytes));
            }
        } else if (message instanceof LiveRoomWire.Leave leave) {
            Room room = sideOf(from, leave.session(), leave.side());
            if (room == null || room.ended) return;
            if (!keyOf(room, leave.side(), leave.key())) return;
            room.ended = true;
            SocketAddress other = room.sides[1 - leave.side()];
            if (other != null) send(other, LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(leave.session(), LiveRoomWire.GONE_LEFT)));
        } else if (message instanceof LiveRoomWire.Result result) {
            Room room = sideOf(from, result.session(), result.side());
            if (room == null || !keyOf(room, result.side(), result.key())) return;
            results.add(result.result());
            send(from, LiveRoomWire.resultAck(new LiveRoomWire.ResultAck(result.session(), result.side())));
        }
    }

    private void onLook(SocketAddress from, LiveRoomWire.Look look) throws IOException {
        if (look.ticket().equals(BAD_TICKET) || look.ticket().equals(NOT_RANKED_TICKET)) {
            send(from, LiveRoomWire.refused(look.lookId(), look.ticket().equals(BAD_TICKET)
                ? LiveRoomWire.REFUSED_BAD_TICKET : LiveRoomWire.REFUSED_NOT_RANKED));
            return;
        }
        // Every LOOK counts in full: this one replaces whatever this world said before.
        Looking mine = new Looking(from, look.lookId(), look.ticket(), look.build(), look.room(), look.inside());
        lobby.removeIf(looking -> looking.from().equals(from));
        Looking other = lobby.stream().filter(mine::fits).findFirst().orElse(null);
        if (other == null) {
            lobby.add(mine);
            send(from, LiveRoomWire.waiting(look.lookId()));
            return;
        }
        lobby.remove(other);
        long session = nextSession++;
        Room room = new Room();
        rooms.put(session, room);
        // The world that is inside its room is the host. All-zero address: the room is carried by this same relay.
        Looking host = mine.inside() ? mine : other;
        Looking joiner = mine.inside() ? other : mine;
        matched(session, room, 0, LiveRoomWire.ROLE_HOST, host, joiner.ticket());
        matched(session, room, 1, LiveRoomWire.ROLE_JOINER, joiner, host.ticket());
    }

    private void matched(long session, Room room, int side, int role, Looking to, String otherTicket) throws IOException {
        byte[] grant = new byte[LiveRoomWire.GRANT_BYTES];
        // Every byte different, so the side key (the last 16) is not also the start of the grant.
        for (int i = 0; i < grant.length; i++) grant[i] = (byte) (session * 31 + side * 17 + i);
        room.grants[side] = grant;
        LiveRoomWire.Peer other = new LiveRoomWire.Peer(
            UUID.nameUUIDFromBytes(otherTicket.getBytes(StandardCharsets.UTF_8)), "peer" + (1 - side));
        send(to.from(), LiveRoomWire.matched(new LiveRoomWire.Matched(session, to.lookId(), side, role, 1, new byte[4], 0,
            7, grant, List.of(other))));
    }

    /** The room, if {@code from} is the address that side said hello from. */
    private Room sideOf(SocketAddress from, long session, int side) {
        Room room = rooms.get(session);
        return room != null && from.equals(room.sides[side]) ? room : null;
    }

    /** Is {@code key} the end of that side's grant? A wrong one is counted and the packet dropped. */
    private boolean keyOf(Room room, int side, byte[] key) {
        byte[] grant = room.grants[side];
        boolean right = Arrays.equals(key, Arrays.copyOfRange(grant, grant.length - LiveRoomWire.SIDE_KEY_BYTES, grant.length));
        if (!right) dropped.incrementAndGet();
        return right;
    }

    private void send(SocketAddress to, ByteBuffer packet) throws IOException {
        byte[] bytes = new byte[packet.remaining()];
        packet.get(bytes);
        socket.send(new DatagramPacket(bytes, bytes.length, to));
    }

    @Override
    public void close() {
        socket.close();
    }
}
