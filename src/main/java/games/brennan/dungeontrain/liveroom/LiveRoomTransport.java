package games.brennan.dungeontrain.liveroom;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.function.Consumer;

/**
 * The socket to the relay, behind a seam so the logic above it can be tested without one and the
 * transport can change without touching that logic.
 */
public interface LiveRoomTransport {

    /**
     * Open towards the relay's lobby. May look the host name up, so never call it on the server
     * thread. {@code onPacket} is called on a thread of the transport's own, once per packet that
     * came from the lobby or from the address given to {@link #alsoHear}.
     *
     * @return the lobby's address, for {@link #send}
     */
    InetSocketAddress open(String host, int port, Consumer<ByteBuffer> onPacket) throws IOException;

    boolean isOpen();

    /** Also take packets from this address: the relay a match named. Null: the lobby only. */
    void alsoHear(InetSocketAddress relay);

    void send(ByteBuffer packet, InetSocketAddress to) throws IOException;

    /** Close. Safe to call twice, and when never opened. */
    void close();
}
