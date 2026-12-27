package games.brennan.dungeontrain.train.memorial;

import games.brennan.dungeontrain.train.memorial.MemorialLayout.Cell;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Which flower stands where, and which go in the barrel. No flower is ever left out. Pure.
 *
 * @param standing the flower on each planted cell
 * @param rest     the ones for the barrel, which stands only when there are some
 */
record MemorialPlanting<F>(Map<Cell, F> standing, List<F> rest) {

    /**
     * Plant {@code flowers} on the cells of {@link MemorialLayout#FLOWER_CELLS} that are {@code free}, in order. A
     * {@code low} cell has something hanging over it, so it takes the next flower that is not {@code tall}, or none.
     */
    static <F> MemorialPlanting<F> of(List<F> flowers, Predicate<Cell> free, Predicate<Cell> low, Predicate<F> tall) {
        List<Cell> cells = MemorialLayout.FLOWER_CELLS.stream().filter(free).toList();
        MemorialPlanting<F> all = fill(flowers, cells, low, tall);
        if (all.rest.isEmpty()) return all;
        return fill(flowers, cells.stream().filter(c -> !c.equals(MemorialLayout.BARREL)).toList(), low, tall);
    }

    private static <F> MemorialPlanting<F> fill(List<F> flowers, List<Cell> cells, Predicate<Cell> low, Predicate<F> tall) {
        List<F> left = new ArrayList<>(flowers);
        Map<Cell, F> standing = new LinkedHashMap<>();
        for (Cell cell : cells) {
            left.stream().filter(f -> !low.test(cell) || !tall.test(f)).findFirst().ifPresent(flower -> {
                left.remove(flower);
                standing.put(cell, flower);
            });
        }
        return new MemorialPlanting<>(standing, List.copyOf(left));
    }

    /** Whether a path may be laid up to the lectern: only with no flower standing on it. */
    boolean walkClear() {
        return MemorialLayout.WALK.stream().noneMatch(standing::containsKey);
    }
}
