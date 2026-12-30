package games.brennan.dungeontrain.liveroom;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.function.Consumer;

/**
 * The socket to the relay, behind a seam so the logic above it can be tested without one and the
 * transport can change without touching that logic.
 */
public interface LiveRoomTransport {

    /**
     * Open towards the relay. May look the host name up, so never call it on the server thread.
     * {@code onPacket} is called on a thread of the transport's own, once per packet received.
     */
    void open(String host, int port, Consumer<ByteBuffer> onPacket) throws IOException;

    boolean isOpen();

    void send(ByteBuffer packet) throws IOException;

    /** Close. Safe to call twice, and when never opened. */
    void close();
}
