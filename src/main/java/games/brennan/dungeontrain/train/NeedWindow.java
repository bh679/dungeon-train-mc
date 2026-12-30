package games.brennan.dungeontrain.train;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * An inclusive range of carriage indices {@code [min, max]}: one player's needed window, or
 * several that touch joined into one. Immutable.
 */
public record NeedWindow(int min, int max) {

    /** Whether the carriages {@code [lowest, highest]} share at least one index with this span. */
    public boolean overlaps(int lowest, int highest) {
        return min <= max && highest >= min && lowest <= max;
    }

    /** This span with its top raised to {@code newMax}. A new record. */
    public NeedWindow withMax(int newMax) {
        return new NeedWindow(min, newMax);
    }

    /**
     * Join spans that overlap or sit at most {@code bridge} carriages apart, lowest first. Empty
     * spans ({@code min > max}) are dropped. The input is not changed.
     *
     * <p>The bridge keeps a hole too small to be worth a save and a reload from opening between
     * two players' windows.</p>
     */
    public static List<NeedWindow> merge(List<NeedWindow> spans, int bridge) {
        List<NeedWindow> sorted = new ArrayList<>(spans.size());
        for (NeedWindow s : spans) {
            if (s != null && s.min() <= s.max()) sorted.add(s);
        }
        sorted.sort(Comparator.comparingInt(NeedWindow::min).thenComparingInt(NeedWindow::max));
        List<NeedWindow> out = new ArrayList<>(sorted.size());
        long reach = Math.max(0, bridge);
        for (NeedWindow s : sorted) {
            if (!out.isEmpty()) {
                NeedWindow last = out.get(out.size() - 1);
                // Carriages strictly between the two: s.min - last.max - 1 (negative when they overlap).
                if ((long) s.min() - last.max() - 1 <= reach) {
                    out.set(out.size() - 1, last.withMax(Math.max(last.max(), s.max())));
                    continue;
                }
            }
            out.add(s);
        }
        return List.copyOf(out);
    }

    /** Whether any of {@code spans} overlaps the carriages {@code [lowest, highest]}. */
    public static boolean anyOverlaps(List<NeedWindow> spans, int lowest, int highest) {
        for (NeedWindow s : spans) {
            if (s.overlaps(lowest, highest)) return true;
        }
        return false;
    }
}
