package games.brennan.dungeontrain.client.menu.blockvariant;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link PopupPlacement}: which side of the Z menu its option popups open on, and where they land. */
class PopupPlacementTest {

    private static final double EPS = 1.0e-9;
    private static final double PANEL_W = 3.2;
    private static final double HALF_H = 1.82;

    /** Five rows stacked just above the panel, the way every popup layout builds them. */
    private static List<GrowthPopupLayout.Row> rowsAbove() {
        List<GrowthPopupLayout.Row> rows = new ArrayList<>();
        double left = -GrowthPopupLayout.POPUP_WIDTH / 2.0;
        double base = HALF_H + 2 * GrowthPopupLayout.PAD;
        for (int i = 0; i < 5; i++) {
            double bottom = base + (4 - i) * GrowthPopupLayout.ROW_HEIGHT;
            rows.add(new GrowthPopupLayout.Row(i, "row" + i, new String[] {"a", "b"}, 0,
                left, left + GrowthPopupLayout.POPUP_WIDTH, bottom, bottom + GrowthPopupLayout.ROW_HEIGHT));
        }
        return rows;
    }

    @Test
    void worldSpaceAlwaysOpensAbove() {
        assertEquals(PopupPlacement.Side.ABOVE, PopupPlacement.side(false, 1));
        assertEquals(PopupPlacement.Side.ABOVE, PopupPlacement.side(false, 25));
    }

    @Test
    void screenSpaceOpensBesideOnlyForOneColumn() {
        assertEquals(PopupPlacement.Side.BESIDE, PopupPlacement.side(true, 0));
        assertEquals(PopupPlacement.Side.BESIDE, PopupPlacement.side(true, BlockVariantMenu.ROWS_PER_COLUMN));
        assertEquals(PopupPlacement.Side.ABOVE, PopupPlacement.side(true, BlockVariantMenu.ROWS_PER_COLUMN + 1));
    }

    @Test
    void aboveLeavesTheRowsUntouched() {
        List<GrowthPopupLayout.Row> rows = rowsAbove();
        assertSame(rows, PopupPlacement.place(rows, PopupPlacement.Side.ABOVE, PANEL_W, HALF_H));
    }

    @Test
    void besideSitsRightOfThePanelWithItsTopLinedUp() {
        List<GrowthPopupLayout.Row> moved =
            PopupPlacement.place(rowsAbove(), PopupPlacement.Side.BESIDE, PANEL_W, HALF_H);
        double[] rect = GrowthPopupLayout.rect(moved);
        assertEquals(PANEL_W / 2.0 + PopupPlacement.GAP, rect[0], EPS, "left edge one gap right of the panel");
        assertEquals(HALF_H, rect[3], EPS, "top edge level with the panel's");
        assertTrue(rect[2] > -HALF_H, "a five-row popup ends above the bottom of a ten-row panel");
    }

    @Test
    void besideKeepsEveryRowsSizeAndButtons() {
        List<GrowthPopupLayout.Row> rows = rowsAbove();
        List<GrowthPopupLayout.Row> moved =
            PopupPlacement.place(rows, PopupPlacement.Side.BESIDE, PANEL_W, HALF_H);
        assertEquals(rows.size(), moved.size());
        for (int i = 0; i < rows.size(); i++) {
            GrowthPopupLayout.Row a = rows.get(i);
            GrowthPopupLayout.Row b = moved.get(i);
            assertEquals(a.section(), b.section());
            assertEquals(a.right() - a.left(), b.right() - b.left(), EPS);
            assertEquals(a.top() - a.bottom(), b.top() - b.bottom(), EPS);
            // Buttons move with the row, so a click lands on the button that is drawn.
            assertEquals(a.buttonLeft(1) - a.left(), b.buttonLeft(1) - b.left(), EPS);
        }
    }

    @Test
    void spanRowsMoveTheSameWay() {
        double bottom = HALF_H + 2 * SpanPopupLayout.PAD;
        List<SpanPopupLayout.Row> rows = List.of(new SpanPopupLayout.Row(0, "n", new String[] {"1", "2"}, 0,
            -1.0, -1.0 + SpanPopupLayout.POPUP_WIDTH, bottom, bottom + SpanPopupLayout.ROW_HEIGHT));
        double[] rect = SpanPopupLayout.rect(
            PopupPlacement.placeSpan(rows, PopupPlacement.Side.BESIDE, PANEL_W, HALF_H));
        assertEquals(PANEL_W / 2.0 + PopupPlacement.GAP, rect[0], EPS);
        assertEquals(HALF_H, rect[3], EPS);
    }
}
