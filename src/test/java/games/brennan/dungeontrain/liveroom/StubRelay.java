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
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The real relay's rules, cut to what the tests need, in Java: pair two LOOKs with the same build,
 * room and mode and different tickets; take a HELLO with the right grant from each; then forward
 * state blind, pass on LEAVE as PEER_GONE, and ack a RESULT. It checks no signatures: a ticket of
 * {@link #BAD_TICKET} is refused, any other is taken. Loopback only. The real thing is exercised by
 * {@code scripts/liveroom/two-world-check.sh}.
 */
final class StubRelay implements AutoCloseable {

    static final String BAD_TICKET = "dtr1.refuse.me";

    private record Looking(SocketAddress from, int lookId, String ticket) {}

    private static final class Room {
        final byte[][] grants = new byte[2][];
        final SocketAddress[] sides = new SocketAddress[2];
        boolean ended;
    }

    /** Every RESULT taken, for the tests to read. */
    final List<RoomResult> results = new CopyOnWriteArrayList<>();

    private final DatagramSocket socket;
    private final Map<String, Looking> lobby = new HashMap<>();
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
            lobby.values().removeIf(looking -> looking.from().equals(from) && looking.lookId() == cancel.lookId());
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
            room.ended = true;
            SocketAddress other = room.sides[1 - leave.side()];
            if (other != null) send(other, LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(leave.session(), LiveRoomWire.GONE_LEFT)));
        } else if (message instanceof LiveRoomWire.Result result) {
            if (sideOf(from, result.session(), result.side()) == null) return;
            results.add(result.result());
            send(from, LiveRoomWire.resultAck(new LiveRoomWire.ResultAck(result.session(), result.side())));
        }
    }

    private void onLook(SocketAddress from, LiveRoomWire.Look look) throws IOException {
        if (look.ticket().equals(BAD_TICKET)) {
            send(from, LiveRoomWire.refused(look.lookId(), LiveRoomWire.REFUSED_BAD_TICKET));
            return;
        }
        String key = look.build() + ":" + look.room() + ":" + look.mode();
        Looking other = lobby.get(key);
        if (other == null || other.from().equals(from) || other.ticket().equals(look.ticket())) {
            lobby.put(key, new Looking(from, look.lookId(), look.ticket()));
            send(from, LiveRoomWire.waiting(look.lookId()));
            return;
        }
        lobby.remove(key);
        long session = nextSession++;
        Room room = new Room();
        rooms.put(session, room);
        // The one that waited is the host. All-zero address: the room is carried by this same relay.
        matched(session, room, 0, LiveRoomWire.ROLE_HOST, other, look.ticket());
        matched(session, room, 1, LiveRoomWire.ROLE_JOINER, new Looking(from, look.lookId(), look.ticket()), other.ticket());
    }

    private void matched(long session, Room room, int side, int role, Looking to, String otherTicket) throws IOException {
        byte[] grant = new byte[LiveRoomWire.GRANT_BYTES];
        Arrays.fill(grant, (byte) (session + side));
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
