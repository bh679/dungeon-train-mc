package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.PortUnreachableException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.DatagramChannel;
import java.util.function.Consumer;

/**
 * One outbound UDP socket to the relay. Nobody opens a port: the relay only ever answers the address
 * a packet came from. The socket is connected, so the system drops packets from anyone else.
 */
public final class UdpLiveRoomTransport implements LiveRoomTransport {

    private static final Logger LOGGER = LoggerFactory.getLogger(UdpLiveRoomTransport.class);

    /** After the system says nobody is listening on the relay's port, wait this long before reading again. */
    private static final long UNREACHABLE_PAUSE_MS = 200;

    private volatile DatagramChannel channel;

    @Override
    public void open(String host, int port, Consumer<ByteBuffer> onPacket) throws IOException {
        close();
        InetSocketAddress relay = new InetSocketAddress(host, port);
        if (relay.isUnresolved()) throw new IOException("cannot find the relay host");
        DatagramChannel opened = DatagramChannel.open();
        try {
            opened.connect(relay);
        } catch (IOException | RuntimeException e) {
            opened.close();
            throw e;
        }
        channel = opened;
        Thread reader = new Thread(() -> read(opened, onPacket), "DungeonTrain-LiveRoom-Read");
        reader.setDaemon(true);
        reader.start();
    }

    private void read(DatagramChannel from, Consumer<ByteBuffer> onPacket) {
        // One byte over the limit, so an oversized packet shows as oversized and is dropped by the decoder.
        ByteBuffer buffer = ByteBuffer.allocate(LiveRoomWire.MAX_PACKET_BYTES + 1);
        while (from.isOpen()) {
            try {
                buffer.clear();
                from.read(buffer);
                buffer.flip();
                ByteBuffer copy = ByteBuffer.allocate(buffer.remaining());
                copy.put(buffer).flip();
                onPacket.accept(copy);
            } catch (PortUnreachableException nobodyListening) {
                pause();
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
    public void send(ByteBuffer packet) throws IOException {
        DatagramChannel current = channel;
        if (current == null || !current.isOpen()) throw new ClosedChannelException();
        try {
            current.write(packet);
        } catch (PortUnreachableException nobodyListening) {
            // The relay is down or not started. Not a broken socket: the next packet may get through.
        }
    }

    @Override
    public void close() {
        DatagramChannel current = channel;
        channel = null;
        if (current != null) closeQuietly(current);
    }

    private static void closeQuietly(DatagramChannel channel) {
        try {
            channel.close();
        } catch (IOException e) {
            LOGGER.debug("[DungeonTrain] Live room socket did not close cleanly: {}", e.toString());
        }
    }

    private static void pause() {
        try {
            Thread.sleep(UNREACHABLE_PAUSE_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
