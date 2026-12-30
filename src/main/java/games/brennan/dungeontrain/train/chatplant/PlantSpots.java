package games.brennan.dungeontrain.train.chatplant;

import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Where a plant can stand in one carriage group, nearest first, in plot coordinates. */
final class PlantSpots {

    /** A cell a plant may take, and the number of the carriage it is in. */
    record Spot(BlockPos pos, int carriage) {}

    /** {@code soil}: air over dirt or grass. {@code floor}: air by a wall inside, for a pot. */
    record Spots(List<Spot> soil, List<Spot> floor) {}

    private PlantSpots() {}

    static Spots scan(ServerLevel level, TrainTransformProvider group, int dir) {
        CarriageDims dims = group.dims();
        BlockPos origin = group.getShipyardOrigin();
        int size = group.getGroupSize();
        int pad = size > 1 ? CarriagePlacer.halfPadLen(dims) : 0;
        List<Spot> soil = new ArrayList<>();
        List<Spot> floor = new ArrayList<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 2 * pad + size * dims.length(); x++) {
            int slot = Math.clamp(Math.floorDiv(x - pad, dims.length()), 0, size - 1);
            int inside = x - pad - slot * dims.length();
            for (int z = 0; z < dims.width(); z++) {
                for (int y = 1; y < dims.height(); y++) {
                    at.setWithOffset(origin, x, y, z);
                    if (!level.getBlockState(at).isAir()) continue;
                    BlockPos below = at.below();
                    if (level.getBlockState(below).is(BlockTags.DIRT)) soil.add(new Spot(at.immutable(), group.getPIdx() + slot));
                    if (y == 1 && isPotCell(dims, inside, z) && level.getBlockState(at.above()).isAir()
                        && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                        floor.add(new Spot(at.immutable(), group.getPIdx() + slot));
                    }
                }
            }
        }
        Comparator<Spot> nearest = Comparator.comparingInt(s -> dir * s.pos().getX());
        soil.sort(nearest);
        floor.sort(nearest);
        return new Spots(List.copyOf(soil), List.copyOf(floor));
    }

    /** Along the side walls, clear of the doors at both ends and of the way through the middle. */
    static boolean isPotCell(CarriageDims dims, int x, int z) {
        return x >= 2 && x <= dims.length() - 3 && (z == 1 || z == dims.width() - 2);
    }
}
