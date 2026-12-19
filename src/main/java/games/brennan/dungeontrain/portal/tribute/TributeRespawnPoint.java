package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.function.Function;

/**
 * Respawns a dead player for the tribute room without Sable pulling them back to a bed on the train.
 *
 * <p>A bed slept in on a moving carriage gives the player a Sable ship respawn point. On
 * {@code PlayerList.respawn} Sable queues a "freeze to sub-level" for it and sends the client a
 * {@code ClientboundFreezePlayerPacket}; on the next tick both sides teleport the player onto that bed,
 * undoing the move into the room that follows the respawn (bug report ETR567B6: the player woke on
 * their bed, and the server stalled 57 s loading chunks for a player 100k blocks from where it put them).
 *
 * <p>So the respawn point is cleared for the respawn itself (Sable drops its tracking point, and no freeze
 * is queued) and put back on the new player straight after, silently. A bed still on the carriage gets a
 * fresh Sable tracking point, so it works afterwards exactly as before.
 */
final class TributeRespawnPoint {

    private TributeRespawnPoint() {}

    /** The respawn point a player held, or null when they had none. */
    private record Saved(ResourceKey<Level> dimension, BlockPos pos, float angle, boolean forced) {}

    /** Runs {@code respawn} on {@code dead} with their respawn point set aside, and restores it on the result. */
    static ServerPlayer respawnWithoutShipPull(ServerPlayer dead, Function<ServerPlayer, ServerPlayer> respawn) {
        Saved saved = dead.getRespawnPosition() == null ? null
            : new Saved(dead.getRespawnDimension(), dead.getRespawnPosition(), dead.getRespawnAngle(), dead.isRespawnForced());
        if (saved != null) dead.setRespawnPosition(saved.dimension(), null, 0.0f, false, false);
        ServerPlayer fresh = respawn.apply(dead);
        if (saved != null) fresh.setRespawnPosition(saved.dimension(), saved.pos(), saved.angle(), saved.forced(), false);
        return fresh;
    }
}
