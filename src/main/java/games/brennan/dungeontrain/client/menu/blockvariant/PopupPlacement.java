package games.brennan.dungeontrain.client.menu.blockvariant;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the Z menu's option popups (If, Grow, Span and the other Grow-slot popups) sit relative to
 * the panel. Every popup layout stacks its rows just above the panel; this is the one step after
 * that which may move them, so the renderer and the raycaster, which both read the layouts' rows,
 * can never disagree about where a button is.
 *
 * <p>Above is right for a world-space panel, which has no edge to run into. A screen-space panel
 * fills the window's height once its list is long, so a popup above it lands off screen. There a
 * one-column panel opens its popups to the right instead, at full size; a panel of two or more
 * columns keeps them above and the screen host shrinks the panel to make room (see
 * {@link BlockVariantMenuRenderer#openPopupRect()}).</p>
 */
final class PopupPlacement {

    /** Which side of the panel a popup opens on. */
    enum Side { ABOVE, BESIDE }

    /** Space between the panel's right edge and a popup beside it: the gap popups keep above it. */
    static final double GAP = 2 * SpanPopupLayout.PAD;

    private PopupPlacement() {}

    /** Beside only for a screen-space panel showing a single column of rows. */
    static Side side(boolean screenspace, int entryCount) {
        return screenspace && entryCount <= BlockVariantMenu.ROWS_PER_COLUMN ? Side.BESIDE : Side.ABOVE;
    }

    /** The side the open panel's popups take right now. */
    static Side currentSide() {
        return side(BlockVariantMenu.space().isScreenspace(), BlockVariantMenu.entries().size());
    }

    /** {@code rows} as laid out above the panel, moved to where the open panel shows its popups. */
    static List<GrowthPopupLayout.Row> place(List<GrowthPopupLayout.Row> rows, double panelW, double halfH) {
        return place(rows, currentSide(), panelW, halfH);
    }

    static List<GrowthPopupLayout.Row> place(List<GrowthPopupLayout.Row> rows, Side side,
                                             double panelW, double halfH) {
        if (side == Side.ABOVE || rows.isEmpty()) return rows;
        double[] rect = GrowthPopupLayout.rect(rows);
        double dx = besideDx(rect, panelW);
        double dy = besideDy(rect, halfH);
        List<GrowthPopupLayout.Row> moved = new ArrayList<>(rows.size());
        for (GrowthPopupLayout.Row row : rows) moved.add(row.shifted(dx, dy));
        return moved;
    }

    /** {@link #place(List, double, double)} for the Span popup's own row type. */
    static List<SpanPopupLayout.Row> placeSpan(List<SpanPopupLayout.Row> rows, double panelW, double halfH) {
        return placeSpan(rows, currentSide(), panelW, halfH);
    }

    static List<SpanPopupLayout.Row> placeSpan(List<SpanPopupLayout.Row> rows, Side side,
                                               double panelW, double halfH) {
        if (side == Side.ABOVE || rows.isEmpty()) return rows;
        double[] rect = SpanPopupLayout.rect(rows);
        double dx = besideDx(rect, panelW);
        double dy = besideDy(rect, halfH);
        List<SpanPopupLayout.Row> moved = new ArrayList<>(rows.size());
        for (SpanPopupLayout.Row row : rows) moved.add(row.shifted(dx, dy));
        return moved;
    }

    /** Move that puts the popup's left edge one gap right of the panel. */
    private static double besideDx(double[] rect, double panelW) {
        return panelW / 2.0 + GAP - rect[0];
    }

    /** Move that lines the popup's top edge up with the panel's. */
    private static double besideDy(double[] rect, double halfH) {
        return halfH - rect[3];
    }
}
