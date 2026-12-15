package games.brennan.dungeontrain.nap;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.slf4j.Logger;

/**
 * Where on the train a bed, anchor or obelisk stands: in a carriage's own plot, in a dimensional
 * carriage, or not on the train at all. The one answer behind whether it offers a nap
 * ({@link NapEligibility#spotWorks}, {@link NapBedEvents}) and where that nap wakes
 * ({@link NapService}).
 *
 * <p>A dimensional carriage's blocks are ordinary world blocks rather than part of a carriage's plot,
 * and a player can be a long way along an endless one, so its X and number are its carriage's and
 * never the bed's or the player's. Tribute and editor test rooms belong to no carriage, so they are
 * not on the train.</p>
 *
 * @param onTrain  whether the spot is part of the train
 * @param worldX   world X of the train there now; NaN when it isn't known
 * @param carriage the dimensional carriage's number, or null for anywhere else
 */
record NapTrainSpot(boolean onTrain, double worldX, @Nullable Integer carriage) {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final NapTrainSpot OFF_TRAIN = new NapTrainSpot(false, Double.NaN, null);

    static NapTrainSpot inCarriage(double worldX) {
        return new NapTrainSpot(true, worldX, null);
    }

    /** In the dimensional carriage numbered {@code pairKey}; off the train when that is null. */
    static NapTrainSpot inRoom(@Nullable Integer pairKey, double worldX) {
        return pairKey == null ? OFF_TRAIN : new NapTrainSpot(true, worldX, pairKey);
    }

    /** The train's X here, or {@code fallback} when it isn't known. */
    double xOr(double fallback) {
        return Double.isFinite(worldX) ? worldX : fallback;
    }

    /** The dimensional carriage's number, or {@code fallback} for a spot anywhere else. */
    @Nullable
    Integer carriageOr(@Nullable Integer fallback) {
        return carriage != null ? carriage : fallback;
    }

    static NapTrainSpot at(ServerLevel level, BlockPos pos) {
        ServerSubLevel sub = NapEligibility.trainSubLevelAt(level, pos);
        return sub != null ? inCarriage(plotWorldX(sub, pos)) : roomAt(level, pos);
    }

    private static NapTrainSpot roomAt(ServerLevel level, BlockPos pos) {
        Integer pairKey = roomKeyAt(level, pos);
        BlockPos origin = pairKey == null ? null : PortalCarriageEvents.portalStructureOrigin(pairKey);
        return inRoom(pairKey, origin == null ? Double.NaN : origin.getX());
    }

    @Nullable
    private static Integer roomKeyAt(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD) return null;
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        return PortalCarriageEvents.portalStructurePairKey(
            dims, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /** Where the carriage of the dimensional carriage holding {@code pos} rides, or null for anywhere else. */
    @Nullable
    static BlockPos carriageOfRoomAt(ServerLevel level, BlockPos pos) {
        Integer pairKey = roomKeyAt(level, pos);
        BlockPos origin = pairKey == null ? null : PortalCarriageEvents.portalStructureOrigin(pairKey);
        return origin == null ? null : origin.atY(DungeonTrainWorldData.get(level).getTrainY());
    }

    /** World X of plot position {@code pos} as its carriage stands now, NaN when the pose can't be read. */
    private static double plotWorldX(ServerSubLevel sub, BlockPos pos) {
        try {
            return sub.logicalPose()
                .transformPosition(new Vector3d(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5)).x;
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] Nap: no carriage pose at {}", pos, e);
            return Double.NaN;
        }
    }
}
