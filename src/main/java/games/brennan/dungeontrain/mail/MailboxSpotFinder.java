package games.brennan.dungeontrain.mail;

import net.minecraft.core.Direction;

import java.util.Optional;

/**
 * Where in a carriage group the mailbox goes, as a pure search over cells relative to the group's first
 * carriage (x along the train from its back wall, y from its floor row, z across it), so it can be tested
 * without a world.
 *
 * <p>Order: the first carriage's entrance end (the {@code -X} end, where a player walking the train comes
 * in, {@link games.brennan.dungeontrain.train.CarriageDoorCells}), against a side wall, face into the
 * carriage; then the same along the rest of the group; then any free floor cell off the doorway line with a
 * free cell to face. Never the doorway line ({@code width / 2}) itself.</p>
 */
public final class MailboxSpotFinder {

    /** What the search needs to know about a cell. */
    public interface Cells {
        /** Nothing there that would stop a block going in, and no water. */
        boolean free(int x, int y, int z);

        /** A floor a block can stand on. */
        boolean sturdy(int x, int y, int z);
    }

    /** A cell (group-relative) and the way the mailbox's face points. */
    public record Spot(int x, int y, int z, Direction facing) {}

    private MailboxSpotFinder() {}

    public static Optional<Spot> find(Cells cells, int length, int width, int carriages) {
        if (length < 3 || width < 3 || carriages < 1) return Optional.empty();
        int doorZ = width / 2;
        int near = 1, far = width - 2;
        for (int c = 0; c < carriages; c++) {
            for (int dx = 1; dx <= length - 2; dx++) {
                int x = c * length + dx;
                Optional<Spot> s = againstWall(cells, x, near, Direction.SOUTH, doorZ);
                if (s.isEmpty()) s = againstWall(cells, x, far, Direction.NORTH, doorZ);
                if (s.isPresent()) return s;
            }
        }
        Direction[] faces = {Direction.SOUTH, Direction.NORTH, Direction.EAST, Direction.WEST};
        for (int c = 0; c < carriages; c++) {
            for (int dx = 1; dx <= length - 2; dx++) {
                for (int z = 1; z <= width - 2; z++) {
                    if (z == doorZ) continue;
                    int x = c * length + dx;
                    if (!standable(cells, x, z)) continue;
                    for (Direction f : faces) {
                        if (cells.free(x + f.getStepX(), 1, z + f.getStepZ())) return Optional.of(new Spot(x, 1, z, f));
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<Spot> againstWall(Cells cells, int x, int z, Direction face, int doorZ) {
        if (z == doorZ || !standable(cells, x, z)) return Optional.empty();
        if (!cells.free(x, 1, z + face.getStepZ())) return Optional.empty();
        return Optional.of(new Spot(x, 1, z, face));
    }

    private static boolean standable(Cells cells, int x, int z) {
        return cells.free(x, 1, z) && cells.sturdy(x, 0, z);
    }
}
