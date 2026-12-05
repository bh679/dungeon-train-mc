package games.brennan.dungeontrain.mail;

import games.brennan.dungeontrain.train.engine.EngineSpot;
import net.minecraft.core.Direction;

import java.util.Optional;

/**
 * Which carriage block the mailbox takes the place of, as a pure search over cells relative to the group's
 * first carriage (x along the train from its back wall, y up from its floor row, z across it), so it can be
 * tested without a world.
 *
 * <p>Like the Drifting Engine Block ({@link EngineSpot}), the mailbox is built into the carriage: it
 * replaces a solid full block, masonry and metal first, then wood and earth ({@link EngineSpot#grade}).
 * Unlike it, never a floor block (the floor row, {@code y = 0}), and its slot always faces open air, with
 * room to stand in front and air beyond. Never the roof row or a carriage's end planes (where the doors
 * are). Side-wall blocks come first; among them, one sitting on top of a solid block; then at head height
 * ({@link #PREFERRED_ROW}) when it can, else the row just above the floor, else higher; then nearest the
 * group's entrance (the {@code -X} end, where a player walking the train comes in). Then any other block
 * with open air beside it.</p>
 */
public final class MailboxSpotFinder {

    /** What the search needs to know about a cell. */
    public interface Cells {
        /** {@link EngineSpot#NONE}, {@link EngineSpot#PRIMARY} or {@link EngineSpot#SECONDARY}. */
        int grade(int x, int y, int z);

        /** Nothing at all there: the slot may face it. */
        boolean air(int x, int y, int z);

        /** A full solid block: the mailbox would sit on top of it. */
        boolean solid(int x, int y, int z);
    }

    /** A cell (group-relative) and the way the mailbox's slot faces. */
    public record Spot(int x, int y, int z, Direction facing) {}

    /** One row up from the lowest above the floor: head height for a player standing in front. */
    static final int PREFERRED_ROW = 2;

    private static final Direction[] SIDES = {Direction.SOUTH, Direction.NORTH, Direction.EAST, Direction.WEST};

    private MailboxSpotFinder() {}

    public static Optional<Spot> find(Cells cells, int length, int width, int height, int carriages) {
        if (length < 3 || width < 3 || height < 3 || carriages < 1) return Optional.empty();
        for (int tier : new int[] {EngineSpot.PRIMARY, EngineSpot.SECONDARY}) {
            Spot best = null;
            long bestScore = Long.MAX_VALUE;
            for (int c = 0; c < carriages; c++) {
                for (int dx = 1; dx <= length - 2; dx++) {
                    int x = c * length + dx;
                    for (int y = 1; y <= height - 2; y++) {
                        for (int z = 0; z < width; z++) {
                            if (cells.grade(x, y, z) != tier) continue;
                            Direction face = faceToAir(cells, x, dx, y, z, length, width);
                            if (face == null) continue;
                            boolean wall = z == 0 || z == width - 1;
                            boolean onSolid = cells.solid(x, y - 1, z);
                            long score = (wall ? 0 : 1_000_000_000L) + (onSolid ? 0 : 100_000_000L)
                                + rowRank(y) * 1_000_000L + (long) x * 10
                                + (z <= (width - 1) / 2 ? 0 : 1);
                            if (score < bestScore) {
                                bestScore = score;
                                best = new Spot(x, y, z, face);
                            }
                        }
                    }
                }
            }
            if (best != null) return Optional.of(best);
        }
        return Optional.empty();
    }

    /** The row it prefers: {@link #PREFERRED_ROW} first, then the one below it, then upwards. */
    static int rowRank(int y) {
        if (y == PREFERRED_ROW) return 0;
        if (y == PREFERRED_ROW - 1) return 1;
        return y;
    }

    /**
     * The side of the cell that opens onto the room: the cell in front is air, a player can stand there (its
     * floor-standing feet and head rows are air), and the cell beyond is air too, so the slot never faces a one-block gap (behind bars, say).
     * Null when no side does.
     */
    private static Direction faceToAir(Cells cells, int x, int dx, int y, int z, int length, int width) {
        if (z == 0) return opens(cells, x, dx, y, z, Direction.SOUTH, length, width) ? Direction.SOUTH : null;
        if (z == width - 1) return opens(cells, x, dx, y, z, Direction.NORTH, length, width) ? Direction.NORTH : null;
        for (Direction d : SIDES) {
            if (opens(cells, x, dx, y, z, d, length, width)) return d;
        }
        return null;
    }

    private static boolean opens(Cells cells, int x, int dx, int y, int z, Direction d, int length, int width) {
        for (int step = 1; step <= 2; step++) {
            int ndx = dx + d.getStepX() * step, nz = z + d.getStepZ() * step;
            if (ndx < 1 || ndx > length - 2 || nz < 1 || nz > width - 2) return false;
            if (!cells.air(x + d.getStepX() * step, y, nz)) return false;
        }
        // room to stand in front, on the floor: feet and head rows of the cell in front
        int fx = x + d.getStepX(), fz = z + d.getStepZ();
        return cells.air(fx, 1, fz) && cells.air(fx, 2, fz);
    }
}
