package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * The daylight plants grow by in a dimensional carriage with a sun in its sky.
 *
 * <p>A room's sky is a look, not light ({@link PortalRoomSky}): the blocks in it are as dark as the basement they
 * stand in, so grass never spread and crops never ripened in a room that looks like noon. The growth mixins ask
 * here when a plant finds it too dark, and only they do. Mob spawning, mushrooms and ice still see the real light.</p>
 *
 * <p>Server thread only, like the structures it reads.</p>
 */
public final class PortalRoomGrowthLight {

    /** The light every vanilla plant that needs any asks for before it grows. */
    private static final int ENOUGH = 9;

    private PortalRoomGrowthLight() {}

    /**
     * The light a plant at {@code plant} grows by: {@code actual}, or its room's daylight where that is brighter.
     *
     * @param skyDarken what the plant's own check takes off for the time of day; crops take off nothing
     */
    public static int at(ServerLevel level, BlockPos plant, int actual, int skyDarken) {
        if (actual >= ENOUGH) return actual;
        PortalRoomSky sky = skyAt(level, plant);
        return sky == null ? actual : Math.max(actual, sky.growthLight(skyDarken));
    }

    /**
     * {@link #at} for a sapling. One in a tribute room standing on the train waits, however bright it is: only the
     * blocks a player placed there are saved, so the tree would come back as a single log.
     */
    public static int forSapling(ServerLevel level, BlockPos sapling, int actual, int skyDarken) {
        if (TributeRoomRegistry.at(level.dimension(), sapling) != null) return 0;
        return at(level, sapling, actual, skyDarken);
    }

    /** Whether {@code pos} is in a room with a sun in its sky, whatever the time of day. */
    public static boolean isDaylit(ServerLevel level, BlockPos pos) {
        return skyAt(level, pos) != null;
    }

    /** The sky plants at {@code pos} grow under, or null outside every such room. */
    @Nullable
    private static PortalRoomSky skyAt(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD || !DungeonTrainConfig.isPortalRoomDaylight()) return null;
        // Settles it for every plant in the ordinary world before a room is looked at.
        if (!PortalTwinSpace.isInside(level, pos.getX(), pos.getY())) return null;
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        for (PortalStructure structure : PortalCarriageEvents.liveStructures()) {
            if (lights(dims, structure, pos)) return structure.settings().sky();
        }
        for (TributeRoomVisitSessions.Session visit : TributeRoomVisitSessions.all()) {
            if (lights(dims, visit.structure(), pos)) return visit.structure().settings().sky();
        }
        for (var test : PortalTestSession.entries()) {
            PortalStructure structure = test.getValue().structure();
            if (lights(dims, structure, pos)) return structure.settings().sky();
        }
        return null;
    }

    private static boolean lights(CarriageDims dims, PortalStructure structure, BlockPos pos) {
        return structure.settings().sky().growsPlants()
            && PortalCarriageEvents.skyBox(dims, PortalCarriageBuilder.layoutFor(dims, structure.kind()), structure)
                .isInside(pos);
    }
}
