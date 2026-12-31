package games.brennan.dungeontrain.client.nap.party;

import com.mojang.logging.LogUtils;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.server.LanServerPinger;
import net.neoforged.neoforge.network.DualStackUtils;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Finds the friend's world a run belongs to: by the run id in its LAN announcement
 * ({@code mixin/client/LanServerPingerRunMixin}), else at the address it was last at. Runs on its own thread.
 */
final class LanRunFinder {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String OPEN = "[DTRUN]";
    private static final String CLOSE = "[/DTRUN]";
    private static final int LAN_PORT = 4445;
    /** An open world announces itself every second and a half. */
    private static final long LISTEN_MS = 5_000L;
    private static final int SOCKET_WAIT_MS = 500;
    private static final int CONNECT_WAIT_MS = 3_000;

    private LanRunFinder() {}

    /** The announcement's extra part for {@code runId}. */
    static String mark(UUID runId) {
        return OPEN + runId + CLOSE;
    }

    /** Whether {@code announcement} is for {@code runId}. Pure. */
    static boolean announces(String announcement, UUID runId) {
        return announcement.contains(mark(runId));
    }

    /** Look for {@code runId}'s world; {@code found} gets its address, or null. Called on the search's thread. */
    static void search(UUID runId, String lastAddress, AtomicBoolean cancelled, Consumer<String> found) {
        Thread thread = new Thread(() -> {
            String address = listen(runId, cancelled);
            if (address == null && !cancelled.get() && answers(lastAddress)) address = lastAddress;
            if (!cancelled.get()) found.accept(address);
        }, "DungeonTrain LAN run finder");
        thread.setDaemon(true);
        thread.start();
    }

    @Nullable
    private static String listen(UUID runId, AtomicBoolean cancelled) {
        long until = System.nanoTime() + LISTEN_MS * 1_000_000L;
        try (MulticastSocket socket = new MulticastSocket(LAN_PORT)) {
            socket.setSoTimeout(SOCKET_WAIT_MS);
            socket.joinGroup(InetAddress.getByName(LanServerPinger.MULTICAST_GROUP));
            byte[] buffer = new byte[1024];
            while (!cancelled.get() && System.nanoTime() < until) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String said = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8);
                String port = LanServerPinger.parseAddress(said);
                if (port == null || !announces(said, runId)) continue;
                return host(packet.getAddress()) + ":" + port;
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Could not listen for LAN worlds: {}", e.toString());
        }
        return null;
    }

    private static String host(InetAddress address) {
        return DualStackUtils.checkIPv6(address)
            ? "[" + com.google.common.net.InetAddresses.toAddrString(address) + "]" : address.getHostAddress();
    }

    /** Whether anything answers at {@code address}. Which world it is comes out as the player joins. */
    private static boolean answers(String address) {
        if (address.isEmpty() || !ServerAddress.isValidAddress(address)) return false;
        ServerAddress at = ServerAddress.parseString(address);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(at.getHost(), at.getPort()), CONNECT_WAIT_MS);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
