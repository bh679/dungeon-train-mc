package games.brennan.dungeontrain.nap.party;

import games.brennan.dungeontrain.event.MultiplayerAfk;
import net.minecraft.server.MinecraftServer;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * The run this computer is hosting right now, readable from any thread: the login step and the LAN
 * announcement both need it away from the server thread. Null when no run world is open here.
 */
public record LanRun(UUID runId, String hostName) {

    /** No LAN port is waiting to be opened. */
    public static final int NOT_OPENING = -1;

    @Nullable private static volatile LanRun current;
    private static volatile int openOnPort = NOT_OPENING;

    @Nullable
    public static LanRun current() {
        return current;
    }

    /** The world is up. A dedicated server hosts no run of its own. Server thread. */
    static void opened(MinecraftServer server) {
        var owner = server.getSingleplayerProfile();
        if (server.isDedicatedServer() || owner == null || !MultiplayerAfk.isRunWorld(server)) return;
        current = new LanRun(PartyRunData.get(server).host().runId(), owner.getName());
    }

    static void closed() {
        current = null;
        openOnPort = NOT_OPENING;
    }

    /** The host's client should open this world to LAN once it is in, on {@code port} if that is free (0: any). */
    public static void openToLan(int port) {
        openOnPort = Math.max(0, port);
    }

    /** The port asked for by {@link #openToLan}, once; {@link #NOT_OPENING} otherwise. */
    public static int takeOpening() {
        int port = openOnPort;
        openOnPort = NOT_OPENING;
        return port;
    }
}
