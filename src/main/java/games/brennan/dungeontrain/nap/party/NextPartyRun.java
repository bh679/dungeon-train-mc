package games.brennan.dungeontrain.nap.party;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * The next world of a party that starts again together ({@code player/restart/PartyRestart}): the host's
 * client sets it as the old world closes, and the new world takes it as it starts. Guests are already
 * looking for its run id. Both worlds run in the host's one process, so this is enough to carry it.
 */
public final class NextPartyRun {

    private static final Logger LOGGER = LogUtils.getLogger();

    private record Next(UUID runId, int port) {}

    @Nullable private static volatile Next next;

    private NextPartyRun() {}

    /** @param port the LAN port to open the new world on, or {@link LanRun#NOT_OPENING} when the old one had none */
    public static void set(UUID runId, int port) {
        next = new Next(runId, port);
    }

    public static boolean pending() {
        return next != null;
    }

    /** The new world never came up: the next one the player opens must not open to LAN by itself. */
    public static void clear() {
        next = null;
    }

    /** The world just started is the one promised. Before {@link LanRun#opened} reads its id. Server thread. */
    static void begin(MinecraftServer server) {
        Next promised = next;
        next = null;
        if (promised == null || server.isDedicatedServer()) return;
        PartyRunData.get(server).startAs(promised.runId());
        if (promised.port() != LanRun.NOT_OPENING) LanRun.openToLan(promised.port());
        LOGGER.info("[DungeonTrain] Party restart: this world is run {}, LAN port {}", promised.runId(), promised.port());
    }
}
