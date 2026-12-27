package games.brennan.dungeontrain.train.memorial;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Where things stand in a memorial room, on its 7 by 5 floor: {@code x} runs the way the reader walks, {@code z}
 * across. The lectern faces them, the grave lies behind it and the headstone behind that. Flowers take every other
 * cell, nearest the grave first, and the path to the lectern only once there is nowhere else. Pure.
 */
public final class MemorialLayout {

    /** The interior this layout, and the {@code memorial} template, are made for. */
    public static final int LENGTH = 7;
    public static final int HEIGHT = 5;
    public static final int WIDTH = 5;

    /** One floor cell. */
    public record Cell(int x, int z) {}

    /** What {@code flowers} flowers come to: the cells planted, in order, and whether the barrel stands. */
    public record Plan(List<Cell> planted, boolean barrel) {
        public Plan {
            planted = List.copyOf(planted);
        }

        /** Whether a path may be laid up to the lectern: only with no flower standing on it. */
        boolean walkClear() {
            return WALK.stream().noneMatch(planted::contains);
        }
    }

    static final Cell LECTERN = new Cell(2, 2);
    static final Cell HEADSTONE = new Cell(5, 2);
    static final Cell BARREL = new Cell(5, 3);
    static final List<Cell> GRAVE = List.of(new Cell(3, 2), new Cell(4, 2));
    /** Kept walkable while it can be: the last cells to be planted, furthest from the door first. */
    static final List<Cell> PATH = List.of(new Cell(6, 2), new Cell(1, 2), new Cell(0, 2));

    /** The template holds one block for the whole grave, above this cell: the sign hangs over the other. */
    static final Cell GRAVE_SAMPLE = new Cell(3, 2);
    /** From the door up to the lectern: the part that can be laid as a path. */
    static final List<Cell> WALK = List.of(new Cell(0, 2), new Cell(1, 2));

    private static final double GRAVE_X = 3.5;
    private static final int GRAVE_Z = 2;

    /** Every cell a flower may stand on, in planting order. */
    static final List<Cell> FLOWER_CELLS = flowerCells();

    private MemorialLayout() {}

    private static List<Cell> flowerCells() {
        List<Cell> beds = new ArrayList<>();
        for (int z = 0; z < WIDTH; z++) {
            for (int x = 0; x < LENGTH; x++) {
                Cell cell = new Cell(x, z);
                if (cell.equals(LECTERN) || cell.equals(HEADSTONE) || GRAVE.contains(cell) || PATH.contains(cell)) continue;
                beds.add(cell);
            }
        }
        beds.sort(Comparator.comparingDouble(MemorialLayout::fromGrave).thenComparingInt(Cell::z).thenComparingInt(Cell::x));
        return Stream.concat(beds.stream(), PATH.stream()).toList();
    }

    private static double fromGrave(Cell cell) {
        return Math.abs(cell.x() - GRAVE_X) + Math.abs(cell.z() - GRAVE_Z);
    }

    /** All of them planted when they fit; otherwise the barrel takes one cell and whatever is left over. */
    public static Plan plan(int flowers) {
        if (flowers <= FLOWER_CELLS.size()) return new Plan(FLOWER_CELLS.subList(0, Math.max(0, flowers)), false);
        return new Plan(FLOWER_CELLS.stream().filter(c -> !c.equals(BARREL)).toList(), true);
    }
}
