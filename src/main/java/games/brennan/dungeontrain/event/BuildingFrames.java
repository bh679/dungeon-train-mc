package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.builder.BuilderBounds;
import games.brennan.dungeontrain.editor.EditorCategory;
import games.brennan.dungeontrain.editor.EditorLayerSweep;
import games.brennan.dungeontrain.editor.EditorLayout;
import games.brennan.dungeontrain.editor.EditorStampedCategoryState;
import games.brennan.dungeontrain.portal.PortalTestSession;
import games.brennan.dungeontrain.portal.PortalTestSweep;
import games.brennan.dungeontrain.train.CarriageTestSession;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Where {@link BuildingTimeEvents} says a player is building: at a building frame (a Train Builder
 * build volume, or an editor plot with its outline) or in a test copy they stood up. Each box is
 * widened by {@link #REACH} blocks, because the outside of a wall is built from outside the frame.
 *
 * <p>Plots and test copies only ever stand in the overworld, so any other level answers no.</p>
 */
final class BuildingFrames {

    /** Blocks past a frame that still count: creative reach (5) and the block the player stands in. */
    static final int REACH = 6;

    /** Lowest height that can be within reach of an editor plot's outline — below it nothing is looked up. */
    private static final int LOWEST_REACH_Y = EditorLayout.LOWEST_PLOT_Y - 1 - REACH;

    /** How long the resident category's plot boxes are reused. Listing every plot is too much per scan. */
    private static final long PLOT_CACHE_TICKS = 20L * 5;

    /** The resident category's plot boxes, as last listed for {@code level}. */
    private record PlotCache(ServerLevel level, EditorCategory category, long listedAt, List<BoundingBox> boxes) {
        boolean serves(ServerLevel wanted, EditorCategory resident, long now) {
            return level == wanted && category == resident
                && now >= listedAt && now - listedAt < PLOT_CACHE_TICKS;
        }
    }

    /** Server thread only. */
    @Nullable
    private static PlotCache plotCache;

    private BuildingFrames() {}

    /** Drop the cached boxes, so a closed world is not held in memory. */
    static void clear() {
        plotCache = null;
    }

    /** Is {@code pos} inside one of {@code boxes}, or within {@link #REACH} blocks of one? */
    static boolean withinReach(BlockPos pos, List<BoundingBox> boxes) {
        for (BoundingBox box : boxes) {
            if (box.inflatedBy(REACH).isInside(pos)) return true;
        }
        return false;
    }

    /** Is the player at a building frame: the build in a Train Builder world, a standing plot elsewhere? */
    static boolean nearFrame(ServerLevel level, BlockPos pos, boolean builderWorld) {
        if (level.dimension() != Level.OVERWORLD) return false;
        if (builderWorld) return withinReach(pos, BuilderBounds.volumesFor(level));
        if (pos.getY() < LOWEST_REACH_Y) return false;
        EditorCategory resident = EditorStampedCategoryState.current().orElse(null);
        return resident != null && withinReach(pos, plotBoxes(level, resident));
    }

    /** Is the player in the carriage, track or dimensional carriage they are testing? */
    static boolean inTest(ServerLevel level, ServerPlayer player) {
        if (level.dimension() != Level.OVERWORLD) return false;
        BlockPos pos = player.blockPosition();
        CarriageTestSession.Session carriage = CarriageTestSession.get(player.getUUID());
        if (carriage != null && withinReach(pos, List.of(carriage.box()))) return true;
        PortalTestSession.Session portal = PortalTestSession.get(player.getUUID());
        return portal != null && withinReach(pos, List.of(
            PortalTestSweep.windowBox(level, portal.structure(), DungeonTrainWorldData.get(level).dims())));
    }

    private static List<BoundingBox> plotBoxes(ServerLevel level, EditorCategory resident) {
        long now = level.getGameTime();
        PlotCache cached = plotCache;
        if (cached != null && cached.serves(level, resident, now)) return cached.boxes();
        List<BoundingBox> boxes = List.copyOf(
            EditorLayerSweep.plotBoxes(level, resident, DungeonTrainWorldData.get(level).dims()));
        plotCache = new PlotCache(level, resident, now, boxes);
        return boxes;
    }
}
