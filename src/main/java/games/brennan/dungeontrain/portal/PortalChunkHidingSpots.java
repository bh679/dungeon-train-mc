package games.brennan.dungeontrain.portal;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Where a chunk dimension room could hide one block: in the structure it was sampled with, a cave, a
 * tree, or failing those the open ground.
 *
 * <p>Read off the decorated {@link PortalChunkSlice} alone, so it runs on the sampler thread. A spot
 * is either an open cell with something to stand on, or a solid block that would be swapped out. Both
 * need the cell above open (air or water): that is the side the block is seen from, and what lets a
 * chest there be opened.</p>
 */
final class PortalChunkHidingSpots {

    /** What a spot is part of. */
    enum Place { STRUCTURE, CAVE, TREE, GROUND }

    /** Spots kept from the chosen kind of place, and from each other kind as a fallback. */
    static final int KEEP_CHOSEN = 64;
    static final int KEEP_FALLBACK = 24;

    /** How many solid blocks of the bare ground must stand over a cave: an overhang or a roof is not one. */
    static final int CAVE_ROOF = 3;

    /** How much likelier a structure's roofed spot is than one on top of it. */
    private static final double INDOORS = 4.0;

    /** A spot's cell index in the slice, what it is part of, and its key in the weighted shuffle. */
    record Spot(int index, Place place, double order) {}

    private PortalChunkHidingSpots() {}

    /**
     * Cell indices to try, best first: the structure's when the room has one, otherwise one kind of
     * place drawn evenly from those the room offers; then the other kinds.
     *
     * @param ground     the slice before decoration, or null; what tells built blocks from terrain
     * @param structures the room-local boxes of the sampled structure's pieces
     */
    static List<Spot> find(PortalChunkSlice slice, PortalChunkSlice ground, List<BoundingBox> structures,
                           Random random) {
        Map<Place, List<Spot>> found = new EnumMap<>(Place.class);
        boolean[] roofed = coveredCells(slice, 1);
        PortalChunkSlice bare = ground != null && ground.cellCount() == slice.cellCount() ? ground : slice;
        boolean[] buried = coveredCells(bare, CAVE_ROOF);
        for (int y = 1; y < slice.height() - 1; y++) {
            for (int z = 1; z < slice.width() - 1; z++) {
                for (int x = 1; x < slice.width() - 1; x++) {
                    Spot spot = spotAt(slice, ground, structures, roofed, buried, x, y, z, random);
                    if (spot != null) found.computeIfAbsent(spot.place(), p -> new ArrayList<>()).add(spot);
                }
            }
        }
        return ordered(found, random);
    }

    private static List<Spot> ordered(Map<Place, List<Spot>> found, Random random) {
        List<Place> places = new ArrayList<>(found.keySet());
        Collections.shuffle(places, random);
        if (places.remove(Place.STRUCTURE)) places.add(0, Place.STRUCTURE);
        List<Spot> out = new ArrayList<>();
        for (Place place : places) {
            found.get(place).stream()
                .sorted(java.util.Comparator.comparingDouble(Spot::order).reversed())
                .limit(out.isEmpty() ? KEEP_CHOSEN : KEEP_FALLBACK)
                .forEach(out::add);
        }
        return List.copyOf(out);
    }

    private static Spot spotAt(PortalChunkSlice slice, PortalChunkSlice ground, List<BoundingBox> structures,
                               boolean[] roofed, boolean[] buried, int x, int y, int z,
                               Random random) {
        BlockState here = slice.at(x, y, z);
        if (!isOpen(slice.at(x, y + 1, z))) return null;
        boolean resting = isOpen(here);
        if (resting ? !holdsUp(slice.at(x, y - 1, z)) : !swappable(slice, x, y, z)) return null;

        // What the spot belongs to is judged by its solid block: the floor under it, or itself.
        int anchorY = resting ? y - 1 : y;
        BlockState anchor = slice.at(x, anchorY, z);
        boolean roof = roofed[cell(slice, x, y + 1, z)];
        Place place;
        if (isBuilt(slice, ground, structures, x, anchorY, z)) {
            place = Place.STRUCTURE;
        } else if (isTree(anchor)) {
            place = Place.TREE;
        } else {
            place = buried[cell(slice, x, y + 1, z)] ? Place.CAVE : Place.GROUND;
        }
        double weight = 1 + closedSides(slice, x, y, z) * (resting ? 1.0 : 0.5);
        if (place == Place.STRUCTURE && roof) weight *= INDOORS;
        // The weighted shuffle: sorting on u^(1/w) draws without replacement in proportion to w.
        return new Spot(cell(slice, x, y, z), place, Math.pow(random.nextDouble(), 1.0 / weight));
    }

    /** Air or water: what may be on the open side. */
    static boolean isOpen(BlockState state) {
        return state != null && (state.isAir() || state.is(Blocks.WATER));
    }

    private static boolean isFull(BlockState state) {
        return state != null && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    private static boolean holdsUp(BlockState state) {
        return isFull(state) || state != null
            && state.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP);
    }

    /**
     * Whether the block here may be swapped out: a plain, breakable, full block, with nothing beside
     * it that could be hanging off it (a torch, a vine, a door).
     */
    private static boolean swappable(PortalChunkSlice slice, int x, int y, int z) {
        BlockState state = slice.at(x, y, z);
        if (!isFull(state) || state.hasBlockEntity() || slice.blockEntityAt(x, y, z) != null) return false;
        if (state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) < 0) return false;
        for (Direction side : Direction.values()) {
            if (side == Direction.UP) continue;
            BlockState beside = slice.at(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ());
            if (!isOpen(beside) && !isFull(beside)) return false;
        }
        return true;
    }

    private static int closedSides(PortalChunkSlice slice, int x, int y, int z) {
        int closed = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (!isOpen(slice.at(x + side.getStepX(), y, z + side.getStepZ()))) closed++;
        }
        return closed;
    }

    private static boolean isLeaves(BlockState state) {
        return state.getBlock() instanceof LeavesBlock || state.is(BlockTags.LEAVES);
    }

    private static boolean isTree(BlockState state) {
        return isLeaves(state) || state.is(BlockTags.LOGS) || state.is(BlockTags.WART_BLOCKS);
    }

    /**
     * Whether the block here was put there by the structure: inside one of its pieces, and not what
     * the ground had there. Leaves, soil and the plain rock that ore blobs are made of change with the
     * decoration too, so those never count.
     */
    private static boolean isBuilt(PortalChunkSlice slice, PortalChunkSlice ground, List<BoundingBox> structures,
                                   int x, int y, int z) {
        if (ground == null || ground.cellCount() != slice.cellCount()) return false;
        BlockState state = slice.at(x, y, z);
        if (state == ground.at(x, y, z)) return false;
        if (isLeaves(state) || state.is(BlockTags.DIRT)
                || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER)) return false;
        for (BoundingBox box : structures) {
            if (box.isInside(x, y, z)) return true;
        }
        return false;
    }

    /** For every cell, whether at least {@code blocks} solid blocks other than a tree's stand above it. */
    private static boolean[] coveredCells(PortalChunkSlice slice, int blocks) {
        boolean[] out = new boolean[slice.cellCount()];
        for (int z = 0; z < slice.width(); z++) {
            for (int x = 0; x < slice.width(); x++) {
                int above = 0;
                for (int y = slice.height() - 1; y >= 0; y--) {
                    out[cell(slice, x, y, z)] = above >= blocks;
                    BlockState state = slice.at(x, y, z);
                    if (!state.isAir() && !isTree(state) && isFull(state)) above++;
                }
            }
        }
        return out;
    }

    private static int cell(PortalChunkSlice slice, int x, int y, int z) {
        return (y * slice.width() + z) * slice.width() + x;
    }
}
