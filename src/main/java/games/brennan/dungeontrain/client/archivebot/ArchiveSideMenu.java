package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveLadder;
import games.brennan.dungeontrain.archivebot.archive.ArchiveProgram;

import java.util.Set;
import java.util.function.Consumer;

/**
 * The menu down the left of the screen: HOME and the programs on the menu, one per row, under a button
 * that folds it into a thin rail (and opens it again) so the page gets the whole screen.
 */
final class ArchiveSideMenu {

    /** Share of the screen's width the open menu takes. */
    static final float OPEN_SHARE = 0.34f;
    static final int RAIL = 14;
    static final int GAP = 6;

    private ArchiveSideMenu() {}

    /** Width the menu takes, open or folded, on a screen {@code glassW} wide. */
    static int width(boolean open, int glassW) {
        return open ? Math.round(glassW * OPEN_SHARE) : RAIL;
    }

    /** Height of one row so HOME, the programs and the toggle fit {@code h}. */
    static int rowHeight(int h) {
        return Math.max(8, h / (ArchiveProgram.menu().size() + 2));
    }

    /**
     * Draw the menu at (x, y), {@code h} tall. {@code current} is the program on show (null for
     * HOME, or for a page that is neither). Returns the width used.
     */
    static int paint(ArchiveCanvas c, int x, int y, int h, int glassW, boolean open, boolean onHome,
                     ArchiveProgram current, Set<ArchiveProgram> unlocked,
                     Runnable toggle, Runnable home, Consumer<ArchiveProgram> pick) {
        int w = width(open, glassW);
        int rh = rowHeight(h);
        float s = Math.min(0.8f, (rh - 2) / 9f);
        String arrow = open ? "<<" : ">>";
        int tw = open ? c.width(arrow, s) + 8 : w;
        boolean hot = c.hovered(x, y, tw, rh - 1);
        if (hot) c.fill(x, y, tw, rh - 1, ArchiveCanvas.AMBER);
        else c.box(x, y, tw, rh - 1, ArchiveCanvas.MID);
        c.centred(arrow, x + tw / 2, y + (rh - 1 - c.lineHeight(s)) / 2, s, hot ? ArchiveCanvas.CRT : ArchiveCanvas.AMBER);
        c.click(x, y, tw, rh - 1, toggle);
        if (!open) return w;

        int ry = y + rh + 2;
        row(c, x, ry, w, rh, s, ArchiveCanvas.tr("gui.dungeontrain.archive.home"), onHome, ArchiveCanvas.AMBER, home);
        for (ArchiveProgram p : ArchiveProgram.menu()) {
            ry += rh;
            ArchiveLadder.State state = ArchiveLadder.state(p, unlocked);
            int colour = switch (state) {
                case OPEN -> ArchiveCanvas.AMBER;
                case READY -> ArchiveCanvas.MID;
                case LOCKED -> ArchiveCanvas.SHADOW;
            };
            row(c, x, ry, w, rh, s, ArchiveViews.name(p), p == current, colour, () -> pick.accept(p));
        }
        c.fill(x + w + GAP / 2 - 1, y, 1, h, ArchiveCanvas.SHADOW);
        return w;
    }

    private static void row(ArchiveCanvas c, int x, int y, int w, int rh, float s, String label,
                            boolean here, int colour, Runnable action) {
        boolean hot = c.hovered(x, y, w, rh - 1);
        if (here) c.fill(x, y, w, rh - 1, colour);
        else if (hot) c.box(x, y, w, rh - 1, colour);
        String text = (here ? "> " : "  ") + label;
        c.fitted(text, x + 2, y + (rh - 1 - c.lineHeight(s)) / 2, s, w - 4, here ? ArchiveCanvas.CRT : colour);
        c.click(x, y, w, rh - 1, action);
    }
}
