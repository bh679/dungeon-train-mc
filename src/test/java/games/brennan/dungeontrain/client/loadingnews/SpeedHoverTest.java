package games.brennan.dungeontrain.client.loadingnews;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SpeedHoverTest {

    private static final int CX = 213;
    private static final int TOP = 172;
    private static final int MAX_WIDTH = 260;
    private static final int LABEL_W = 24;
    /** Under a two-line update at the smallest screen, 240 tall. */
    private static final int ROW_Y = 209;

    private static final SpeedHover.Layout LAYOUT = SpeedHover.layout(CX, TOP, MAX_WIDTH, ROW_Y, LABEL_W);

    @Test
    @DisplayName("Moving from the text down to either button never leaves the hover area")
    void zone_holdsTextAndButtons() {
        assertTrue(LAYOUT.zone().contains(CX, TOP));
        for (SpeedHover.Box button : new SpeedHover.Box[] {LAYOUT.minus(), LAYOUT.plus()}) {
            assertTrue(LAYOUT.zone().contains(button.x0(), button.y0()));
            assertTrue(LAYOUT.zone().contains(button.x1() - 1, button.y1() - 1));
        }
    }

    @Test
    @DisplayName("The changelog's arrows, beside the text, are outside it")
    void zone_leavesTheArrows() {
        int arrowClickEdge = MAX_WIDTH / 2 + 2; // ChangelogNav: 8 px gap less 6 px of click room
        assertFalse(LAYOUT.zone().contains(CX + arrowClickEdge, 190));
        assertFalse(LAYOUT.zone().contains(CX - arrowClickEdge - 1, 190));
    }

    @Test
    @DisplayName("The two buttons sit evenly about the middle and never overlap")
    void buttons_areApart() {
        assertTrue(LAYOUT.minus().x1() < LAYOUT.plus().x0());
        assertEquals(CX - LAYOUT.minus().x0(), LAYOUT.plus().x1() - CX);
    }

    @Test
    @DisplayName("Nothing drawn means nothing to click")
    void hidden_ignoresClicks() {
        SpeedHover.restart();
        assertEquals(0, SpeedHover.buttonAt(LAYOUT.plus().x0(), LAYOUT.plus().y0()));
        assertFalse(SpeedHover.over(CX, TOP));
    }
}
