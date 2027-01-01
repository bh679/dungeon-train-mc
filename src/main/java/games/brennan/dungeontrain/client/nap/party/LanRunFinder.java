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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Finds the friend's world a run belongs to: by the run id in its LAN announcement
 * ({@code mixin/client/LanServerPingerRunMixin}), else at the address it was last at. Runs on its own thread.
 */
public final class LanRunFinder {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String OPEN = "[DTRUN]";
    private static final String CLOSE = "[/DTRUN]";
    private static final int LAN_PORT = 4445;
    /** Essential calls a friend's world {@code <their id>.essential-sps}, a name only Essential can connect to. */
    private static final String ESSENTIAL_SUFFIX = ".essential-sps";
    /** An open world announces itself every second and a half. */
    private static final long LISTEN_MS = 5_000L;
    /** Long enough to hear one announcement; past it, an answer at the last address is good enough. */
    private static final long LISTEN_FIRST_MS = 2_000L;
    private static final long OLD_WORLD_GONE_MS = 10_000L;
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
            CompletableFuture<Boolean> lastAnswers = CompletableFuture.supplyAsync(() -> answers(lastAddress));
            String address = listen(runId, cancelled, lastAnswers);
            if (address == null && !cancelled.get() && lastAnswers.join()) address = lastAddress;
            if (!cancelled.get()) found.accept(address);
        }, "DungeonTrain LAN run finder");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Wait for a world that is still being made: listen until {@code runId} is announced or {@code untilMs} has
     * passed. Where announcements don't arrive, an answer at {@code lastAddress} will do, but not at first: the
     * old world may be the one answering. {@code found} gets the address, or null. Called on the wait's thread.
     */
    public static void await(UUID runId, String lastAddress, long untilMs, AtomicBoolean cancelled, Consumer<String> found) {
        Thread thread = new Thread(() -> {
            long started = System.currentTimeMillis();
            String address = null;
            while (address == null && !cancelled.get() && System.currentTimeMillis() < untilMs) {
                long round = System.currentTimeMillis();
                address = listen(runId, cancelled, new CompletableFuture<>());
                if (address == null && !cancelled.get() && System.currentTimeMillis() - started >= OLD_WORLD_GONE_MS
                        && answers(lastAddress)) address = lastAddress;
                if (address == null) pause(LISTEN_MS - (System.currentTimeMillis() - round));
            }
            if (!cancelled.get()) found.accept(address);
        }, "DungeonTrain party follower");
        thread.setDaemon(true);
        thread.start();
    }

    /** Listening can fail at once (no network): try again at the usual pace, not in a tight loop. */
    private static void pause(long ms) {
        if (ms <= 0L) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Nullable
    private static String listen(UUID runId, AtomicBoolean cancelled, CompletableFuture<Boolean> lastAnswers) {
        long start = System.nanoTime();
        try (MulticastSocket socket = new MulticastSocket(LAN_PORT)) {
            socket.setSoTimeout(SOCKET_WAIT_MS);
            socket.joinGroup(InetAddress.getByName(LanServerPinger.MULTICAST_GROUP));
            byte[] buffer = new byte[1024];
            while (!cancelled.get() && keepListening(System.nanoTime() - start, lastAnswers.getNow(false))) {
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

    /** Whether to go on listening after {@code nanos}, given whether the last address answers. Pure. */
    static boolean keepListening(long nanos, boolean lastAnswers) {
        return nanos < (lastAnswers ? LISTEN_FIRST_MS : LISTEN_MS) * 1_000_000L;
    }

    private static String host(InetAddress address) {
        return DualStackUtils.checkIPv6(address)
            ? "[" + com.google.common.net.InetAddresses.toAddrString(address) + "]" : address.getHostAddress();
    }

    /** Whether {@code address} is a world shared through the Essential mod. Pure. */
    public static boolean isEssential(String address) {
        return address.endsWith(ESSENTIAL_SUFFIX);
    }

    /** Whether anything answers at {@code address}. Which world it is comes out as the player joins. */
    private static boolean answers(String address) {
        // Only joining can tell for these: FriendReboard shows the card when that fails.
        if (isEssential(address)) return true;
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
