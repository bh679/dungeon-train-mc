package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.StandardProtocolFamily;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.DatagramChannel;
import java.util.function.Consumer;

/**
 * One outbound UDP socket for the relay. Nobody opens a port: the relay only ever answers the address
 * a packet came from. Packets from anyone but the lobby and the relay a match named are dropped unread.
 */
public final class UdpLiveRoomTransport implements LiveRoomTransport {

    private static final Logger LOGGER = LoggerFactory.getLogger(UdpLiveRoomTransport.class);

    private volatile DatagramChannel channel;
    private volatile InetSocketAddress lobby;
    private volatile InetSocketAddress other;

    @Override
    public InetSocketAddress open(String host, int port, Consumer<ByteBuffer> onPacket) throws IOException {
        close();
        InetSocketAddress relay = new InetSocketAddress(host, port);
        if (relay.isUnresolved()) throw new IOException("cannot find the relay host");
        DatagramChannel opened = relay.getAddress() instanceof Inet4Address
            ? DatagramChannel.open(StandardProtocolFamily.INET) : DatagramChannel.open();
        try {
            opened.bind(null);
        } catch (IOException | RuntimeException e) {
            opened.close();
            throw e;
        }
        lobby = relay;
        channel = opened;
        Thread reader = new Thread(() -> read(opened, onPacket), "DungeonTrain-LiveRoom-Read");
        reader.setDaemon(true);
        reader.start();
        return relay;
    }

    private void read(DatagramChannel from, Consumer<ByteBuffer> onPacket) {
        // One byte over the limit, so an oversized packet shows as oversized and is dropped by the decoder.
        ByteBuffer buffer = ByteBuffer.allocate(LiveRoomWire.MAX_PACKET_BYTES + 1);
        while (from.isOpen()) {
            try {
                buffer.clear();
                SocketAddress sender = from.receive(buffer);
                if (sender == null || !(sender.equals(lobby) || sender.equals(other))) continue;
                buffer.flip();
                ByteBuffer copy = ByteBuffer.allocate(buffer.remaining());
                copy.put(buffer).flip();
                onPacket.accept(copy);
            } catch (ClosedChannelException closed) {
                return;
            } catch (IOException | RuntimeException e) {
                if (from.isOpen()) {
                    LOGGER.warn("[DungeonTrain] Live room socket stopped reading, closing it: {}", e.toString());
                    closeQuietly(from);
                }
                return;
            }
        }
    }

    @Override
    public boolean isOpen() {
        DatagramChannel current = channel;
        return current != null && current.isOpen();
    }

    @Override
    public void alsoHear(InetSocketAddress relay) {
        other = relay;
    }

    @Override
    public void send(ByteBuffer packet, InetSocketAddress to) throws IOException {
        DatagramChannel current = channel;
        if (current == null || !current.isOpen()) throw new ClosedChannelException();
        current.send(packet, to);
    }

    @Override
    public void close() {
        DatagramChannel current = channel;
        channel = null;
        other = null;
        if (current != null) closeQuietly(current);
    }

    private static void closeQuietly(DatagramChannel channel) {
        try {
            channel.close();
        } catch (IOException e) {
            LOGGER.debug("[DungeonTrain] Live room socket did not close cleanly: {}", e.toString());
        }
    }
}
