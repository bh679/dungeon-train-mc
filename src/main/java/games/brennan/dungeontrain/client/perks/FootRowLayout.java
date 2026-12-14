package games.brennan.dungeontrain.client.perks;

/**
 * Where the details bar's foot row puts its chips and the "why not" line beside them, so the two never
 * overlap. In order of preference:
 * <ol>
 *   <li>the line centred under the tab, the chips left of it at full size;</li>
 *   <li>the line slid right, just past the chips;</li>
 *   <li>the chips shrunk (no smaller than their floor), the line flush right;</li>
 *   <li>both shrunk: the chips to their floor, the line flush right at no less than
 *       {@link #MIN_SHARED_SCALE};</li>
 *   <li>the line on the row above the chips, shrunk to fit (no smaller than {@link #MIN_REASON_SCALE};
 *       past that the caller cuts it), and the chips given the whole row.</li>
 * </ol>
 * Pure integer arithmetic, no game classes, so it can be tested across every width.
 */
final class FootRowLayout {

    /** Smallest the line is drawn at beside the chips; any smaller and it goes to the row above. */
    static final float MIN_SHARED_SCALE = 0.75F;
    /** Smallest the line is drawn at on the row above, before it is cut. */
    static final float MIN_REASON_SCALE = 0.6F;

    /**
     * @param chipRight   where the chips must end (their {@code right})
     * @param reasonX     where the line starts (it ends by {@code reasonX + reasonW * reasonScale})
     * @param reasonScale the line's draw scale
     * @param reasonAbove whether the line sits on the row above the chips instead of beside them
     */
    record Placement(int chipRight, int reasonX, float reasonScale, boolean reasonAbove) {}

    private FootRowLayout() {}

    /**
     * @param x          where the chips start
     * @param right      the furthest right either may reach
     * @param screenW    the bar's width; the line is centred on it when it can be
     * @param chipW      the chips' full width (0 for none)
     * @param chipMinW   the narrowest the chips can be drawn ({@code <= chipW})
     * @param reasonW    the line's width at full size (0 for none)
     * @param gap        space kept between the chips and the line
     */
    static Placement place(int x, int right, int screenW, int chipW, int chipMinW, int reasonW, int gap) {
        if (reasonW <= 0) return new Placement(right, right, 1F, false);
        int centred = (screenW - reasonW) / 2;
        int leftmost = chipW <= 0 ? x : x + chipW + gap;
        if (leftmost + reasonW <= right) {
            int rx = Math.max(leftmost, Math.min(centred, right - reasonW));
            return new Placement(Math.max(x, rx - gap), rx, 1F, false);
        }
        int minLeft = chipMinW <= 0 ? x : x + chipMinW + gap;
        if (minLeft + reasonW <= right) {
            int rx = right - reasonW;
            return new Placement(Math.max(x, rx - gap), rx, 1F, false);
        }
        int shared = right - minLeft;
        if (shared >= reasonW * MIN_SHARED_SCALE) {
            float scale = shared / (float) reasonW;
            return new Placement(Math.max(x, minLeft - gap), minLeft, scale, false);
        }
        int room = Math.max(1, right - x);
        float scale = Math.max(MIN_REASON_SCALE, Math.min(1F, room / (float) reasonW));
        return new Placement(right, x, scale, true);
    }
}
