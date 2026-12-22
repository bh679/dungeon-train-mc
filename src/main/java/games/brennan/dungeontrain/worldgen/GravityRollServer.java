package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.mixin.ServerGamePacketListenerFloatAccessor;
import games.brennan.dungeontrain.net.GravityRoomPacket;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Server half of the gravity roll ({@link GravityRoll}).
 *
 * <ul>
 *   <li>A player pulled sideways or up hangs off the ground for a long time, which vanilla's flight check
 *       reads as flying and kicks: while their body follows the roll ({@link GravityBody#theta}) their
 *       above-ground count is cleared, as {@code SphereGravityServer} does for sphere pulls.</li>
 *   <li>Only the server knows where a dimensional room ends and its corridors begin, so it tells each
 *       player's client when they walk into or out of one ({@link GravityRoomPacket}): gravity is normal
 *       in the room and rolls with the train in the corridors.</li>
 * </ul>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class GravityRollServer {

    /** Players last told they are inside a dimensional room. Server thread only. */
    private static final Set<UUID> IN_ROOM = new HashSet<>();

    private GravityRollServer() {}

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !Level.OVERWORLD.equals(level.dimension())) return;
        if (level.players().isEmpty()) return;
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        if (!data.startsWithTrain()) return;
        for (ServerPlayer player : level.players()) {
            boolean inRoom = PortalCarriageEvents.isInDimensionalRoom(data.dims(), player.getX(), player.getY(), player.getZ());
            if (inRoom != IN_ROOM.contains(player.getUUID())) {
                if (inRoom) IN_ROOM.add(player.getUUID());
                else IN_ROOM.remove(player.getUUID());
                PacketDistributor.sendToPlayer(player, new GravityRoomPacket(inRoom));
            }
            if (GravityBody.theta(player) == 0.0) continue;
            ((ServerGamePacketListenerFloatAccessor) player.connection).dungeontrain$setAboveGroundTickCount(0);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        IN_ROOM.remove(event.getEntity().getUUID());
    }
}
