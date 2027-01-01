package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.PortalEdgeRoomsPacket;
import games.brennan.dungeontrain.portal.PortalEdgeRooms;
import games.brennan.dungeontrain.portal.PortalStructure;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.SunkZone;
import games.brennan.dungeontrain.worldgen.WorldFloor;
import games.brennan.dungeontrain.worldgen.legacy.preset.AmplifiedDrop;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tells clients which rooms stand across the sunk band's edge ({@link PortalEdgeRooms}), so they can leave
 * them undrawn. Like {@link PortalTwinBoxSync}, looked at every tick and sent only on a change.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PortalEdgeRoomSync {

    /** What every connected client was last told. Server thread only. */
    private static List<BoundingBox> lastSent = List.of();

    /**
     * Each standing structure's answer, kept while the same record stands: a structure that moves or grows is
     * a new record, so an unchanged one never needs measuring twice. Server thread only.
     */
    private static Map<PortalStructure, Optional<BoundingBox>> measured = new IdentityHashMap<>();

    private PortalEdgeRoomSync() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        List<BoundingBox> current = snapshot(event.getServer());
        if (current.equals(lastSent)) return;
        lastSent = current;
        PacketDistributor.sendToAllPlayers(new PortalEdgeRoomsPacket(current));
    }

    /** A joining player missed every change made before they connected. */
    @SubscribeEvent
    public static void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new PortalEdgeRoomsPacket(lastSent));
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        lastSent = List.of();
        measured = new IdentityHashMap<>();
    }

    private static List<BoundingBox> snapshot(MinecraftServer server) {
        Collection<PortalStructure> standing = PortalCarriageEvents.liveStructures();
        if (standing.isEmpty()) {
            measured = new IdentityHashMap<>();
            return List.of();
        }
        ServerLevel level = server.overworld();
        Map<PortalStructure, Optional<BoundingBox>> next = new IdentityHashMap<>();
        List<BoundingBox> rooms = new ArrayList<>();
        for (PortalStructure structure : standing) {
            Optional<BoundingBox> known = measured.get(structure);
            Optional<BoundingBox> room = known != null ? known : measure(level, structure);
            next.put(structure, room);
            room.ifPresent(rooms::add);
        }
        measured = next;
        return List.copyOf(rooms);
    }

    private static Optional<BoundingBox> measure(ServerLevel level, PortalStructure structure) {
        AmplifiedDrop drop = AmplifiedDrop.of(level);
        if (!drop.active()) return Optional.empty();
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        BoundingBox box = PortalCarriageEvents.sweptBox(level, dims, structure);
        boolean crosses = PortalEdgeRooms.crosses(box.minX(), box.maxX(), box.minY(), box.maxY(),
            WorldFloor.bedrockY(level), drop.lidY(), x -> SunkZone.contains(level, x));
        return crosses ? Optional.of(box) : Optional.empty();
    }
}
