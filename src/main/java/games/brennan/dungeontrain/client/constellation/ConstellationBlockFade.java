package games.brennan.dungeontrain.client.constellation;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * How hidden each block is, 0 (drawn as normal) to 1 (hidden whole). Once a block's flip is decided
 * ({@link ConstellationOcclusion}), it crosses over in {@link #SECONDS}, by time, never by distance.
 * A block that stops being in the way fades back in over the same time.
 */
final class ConstellationBlockFade {

    static final float SECONDS = 0.5f;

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
     * One frame on: toward 1 for the blocks in the way now, toward 0 for the rest. Once every block in
     * the way is hidden whole and nothing else is fading, nothing changes until the list does, so the
     * same map stands.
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

    static Map<ConstellationOcclusion.Hidden, Float> step(Map<ConstellationOcclusion.Hidden, Float> from,
                                                          Collection<ConstellationOcclusion.Hidden> inTheWay,
                                                          float dtSeconds) {
        float d = Math.max(0f, dtSeconds) / SECONDS;
        Set<ConstellationOcclusion.Hidden> target = new HashSet<>(inTheWay);
        Map<ConstellationOcclusion.Hidden, Float> out = new LinkedHashMap<>();
        for (Map.Entry<ConstellationOcclusion.Hidden, Float> e : from.entrySet()) {
            boolean in = target.remove(e.getKey());
            float v = in ? Math.min(1f, e.getValue() + d) : e.getValue() - d;
            if (v > 0f) out.put(e.getKey(), v);
        }
        for (ConstellationOcclusion.Hidden h : target) out.put(h, Math.min(1f, d));
        return Map.copyOf(out);
    }
}
