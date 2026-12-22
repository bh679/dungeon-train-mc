package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.mixin.ServerGamePacketListenerFloatAccessor;
import games.brennan.dungeontrain.portal.PortalTwinSpace;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Server half of the gravity roll ({@link GravityRoll}). The player's client turns their gravity; a player
 * pulled sideways or up hangs off the ground for a long time, which vanilla's flight check reads as flying
 * and kicks. While a player is in a rolling span their above-ground count is cleared, as
 * {@code SphereGravityServer} does for sphere pulls.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class GravityRollServer {

    private GravityRollServer() {}

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !Level.OVERWORLD.equals(level.dimension())) return;
        if (level.players().isEmpty() || !DungeonTrainWorldData.get(level).startsWithTrain()) return;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) continue;
            if (!GravityRoll.activeAt(player.getBlockX())) continue;
            if (PortalTwinSpace.isInside(level, player.getBlockX(), player.getY())) continue;
            ((ServerGamePacketListenerFloatAccessor) player.connection).dungeontrain$setAboveGroundTickCount(0);
        }
    }
}
