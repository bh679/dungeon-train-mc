package games.brennan.dungeontrain.client.constellation;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which blocks are hidden: every block in a star's way ({@link ConstellationOcclusion}) at 1, hidden
 * whole the frame it is in the way, and gone from the map (drawn as normal) the frame it stops being.
 * No fade either way.
 */
final class ConstellationBlockFade {

    private static volatile Map<ConstellationOcclusion.Hidden, Float> levels = Map.of();
    /** The in-the-way list last stepped toward, and whether every block of it was hidden whole. */
    private static Collection<ConstellationOcclusion.Hidden> lastInTheWay;
    private static boolean settled;

    private ConstellationBlockFade() {}

    /** Every block still part hidden, with how far. */
    static Map<ConstellationOcclusion.Hidden, Float> levels() {
        return levels;
    }

    /**
     * One frame on: the blocks in the way now are hidden whole, the rest show. Nothing changes until the
     * list does, so the same map stands.
     */
    static void advance(Collection<ConstellationOcclusion.Hidden> inTheWay, float dtSeconds) {
        if (settled && inTheWay == lastInTheWay) return;
        levels = step(levels, inTheWay, dtSeconds);
        lastInTheWay = inTheWay;
        settled = settled(levels, inTheWay);
    }

    static void clear() {
        levels = Map.of();
        lastInTheWay = null;
        settled = false;
    }

    /** Is every block of {@code inTheWay} hidden whole in {@code levels}, and nothing else there? */
    static boolean settled(Map<ConstellationOcclusion.Hidden, Float> levels,
                           Collection<ConstellationOcclusion.Hidden> inTheWay) {
        if (levels.size() != inTheWay.size()) return false;
        for (ConstellationOcclusion.Hidden h : inTheWay) {
            Float v = levels.get(h);
            if (v == null || v < 1f) return false;
        }
        return true;
    }

    /** The blocks in the way, each hidden whole; {@code from} and {@code dtSeconds} no longer matter. */
    static Map<ConstellationOcclusion.Hidden, Float> step(Map<ConstellationOcclusion.Hidden, Float> from,
                                                          Collection<ConstellationOcclusion.Hidden> inTheWay,
                                                          float dtSeconds) {
        Map<ConstellationOcclusion.Hidden, Float> out = new LinkedHashMap<>();
        for (ConstellationOcclusion.Hidden h : inTheWay) out.put(h, 1f);
        return Map.copyOf(out);
    }
}
