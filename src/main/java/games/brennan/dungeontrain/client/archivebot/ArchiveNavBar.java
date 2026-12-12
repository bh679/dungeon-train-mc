package games.brennan.dungeontrain.client.archivebot;

import java.util.List;

/** Lays the menu bar's tabs out in one row. Pure, so it is unit-tested. */
final class ArchiveNavBar {

    static final float MIN_SCALE = 0.5f;
    static final int PAD = 4;
    static final int GAP = 3;

    private ArchiveNavBar() {}

    /**
     * The text scale at which every tab fits in {@code available}, given each label's width at
     * scale 1: 1 if they fit, shrunk in steps of 0.05 otherwise, never below {@link #MIN_SCALE}.
     */
    static float scale(List<Integer> labelWidths, int available) {
        float s = 1f;
        while (s > MIN_SCALE && total(labelWidths, s) > available) s -= 0.05f;
        return Math.max(MIN_SCALE, s);
    }

    static int total(List<Integer> labelWidths, float scale) {
        int sum = 0;
        for (int w : labelWidths) sum += Math.round(w * scale) + PAD * 2;
        return sum + GAP * Math.max(0, labelWidths.size() - 1);
    }
}
