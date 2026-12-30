package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The relay prototype's rules ({@code scripts/liveroom/stub-relay/relay.js}) in Java, for tests: pair
 * the first two JOINs with the same build and room set, then forward blind. Loopback only.
 */
final class StubRelay implements AutoCloseable {

    private record Waiting(SocketAddress from, byte[] ticket) {}

    private final DatagramSocket socket;
    private final Map<String, Waiting> waiting = new HashMap<>();
    private final Map<Long, SocketAddress[]> sessions = new HashMap<>();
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
        if (message instanceof LiveRoomWire.Join join) {
            String key = join.build() + ":" + join.roomSet();
            Waiting other = waiting.get(key);
            if (other == null || other.from().equals(from) || Arrays.equals(other.ticket(), join.ticket())) {
                waiting.put(key, new Waiting(from, join.ticket()));
                send(from, LiveRoomWire.queued());
                return;
            }
            waiting.remove(key);
            long session = nextSession++;
            sessions.put(session, new SocketAddress[] {other.from(), from});
            send(other.from(), LiveRoomWire.matched(new LiveRoomWire.Matched(session, 0, 1, 7)));
            send(from, LiveRoomWire.matched(new LiveRoomWire.Matched(session, 1, 1, 7)));
        } else if (message instanceof LiveRoomWire.State state) {
            SocketAddress[] sides = sessions.get(state.session());
            if (sides != null && sides[state.side()].equals(from)) send(sides[1 - state.side()], ByteBuffer.wrap(bytes));
        } else if (message instanceof LiveRoomWire.Leave leave) {
            SocketAddress[] sides = sessions.remove(leave.session());
            if (sides != null && sides[leave.side()].equals(from)) {
                send(sides[1 - leave.side()], LiveRoomWire.peerGone(new LiveRoomWire.PeerGone(leave.session(), 0)));
            }
        }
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
