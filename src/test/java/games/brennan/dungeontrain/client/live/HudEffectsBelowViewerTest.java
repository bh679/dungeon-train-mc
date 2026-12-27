package games.brennan.dungeontrain.client.live;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HudEffectsBelowViewerTest {

    /** The gap under the box is double the icons' own spacing. */
    @Test
    void gapIsDoubleIconSpacing() {
        assertEquals(2 * HudEffectsBelowViewer.ICON_SPACING, HudEffectsBelowViewer.GAP);
    }

    /** Vanilla's first row sits 1 px down; after the shift it sits exactly GAP under the box. */
    @Test
    void firstRowLandsGapUnderBox() {
        int boxBottom = 100;
        int vanillaFirstRowTop = 1;
        assertEquals(boxBottom + HudEffectsBelowViewer.GAP, vanillaFirstRowTop + HudEffectsBelowViewer.offset(boxBottom));
    }

    /** Vanilla's icons end 1 px from the screen's edge; shifted, they end on the box's border. */
    @Test
    void iconsLineUpWithTheBoxesBorder() {
        LiveHeadViewer.Box box = LiveHeadViewer.layout(480, 80);
        assertEquals(box.x() + box.w() + LiveHeadViewer.BORDER, 480 - 1 + HudEffectsBelowViewer.OFFSET_X);
    }
}
