package games.brennan.dungeontrain.trainperks.builder;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The arithmetic of <b>Veinminer</b> ({@value #ID}, Builder tier 2, 2026-12-26): how many blocks one
 * mined block brings with it, and which. {@link VeinminerEvents} does the breaking.
 */
public final class Veinminer {

    public static final String ID = "veinminer";

    /** Extra blocks per point. */
    public static final int EXTRA_PER_RANK = 3;

    private Veinminer() {}

    /** Blocks broken on top of the one mined; 0 when the perk is not active. */
    public static int extraBlocks(int rank) {
        return EXTRA_PER_RANK * Math.max(0, rank);
    }

    /** Every block one mining breaks, the mined one included. */
    public static int blocksAtOnce(int rank) {
        return 1 + extraBlocks(rank);
    }

    /**
     * Up to {@code limit} cells joined to {@code start} through cells that {@code matches}, nearest to
     * {@code start} first. Cells sharing a face, an edge or a corner are joined. {@code start} itself is
     * never tested and never in the result.
     */
    public static List<BlockPos> joined(BlockPos start, int limit, Predicate<BlockPos> matches) {
        if (limit <= 0) return List.of();
        BlockPos from = start.immutable();
        Set<BlockPos> seen = new HashSet<>();
        seen.add(from);
        PriorityQueue<BlockPos> open = new PriorityQueue<>(
            Comparator.<BlockPos>comparingDouble(from::distSqr).thenComparing(Comparator.naturalOrder()));
        List<BlockPos> out = new ArrayList<>();
        BlockPos at = from;
        while (at != null && out.size() < limit) {
            for (BlockPos next : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) {
                BlockPos cell = next.immutable();
                if (seen.add(cell) && matches.test(cell)) open.add(cell);
            }
            at = open.poll();
            if (at != null) out.add(at);
        }
        return List.copyOf(out);
    }
}
