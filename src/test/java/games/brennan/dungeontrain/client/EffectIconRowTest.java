package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.EffectIconRow.Area;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EffectIconRowTest {

    private static final int GUI_W = 640;
    private static final int GUI_H = 360;
    private static final int MAP = 107;

    private static Area map(float left, float top) {
        return new Area(left, top, left + MAP, top + MAP);
    }

    /** JourneyMap's automatic move: the icons' right edge goes to the map's left edge. */
    private static float move(Area map) {
        return -(GUI_W - map.left());
    }

    private static boolean ignored(Area map, int good, int bad) {
        return EffectIconRow.ignoreMove(EffectIconRow.normal(GUI_W, good, bad, false), map, move(map), 0, 0);
    }

    @Test
    @DisplayName("the normal spot matches where vanilla draws the icons")
    void normalSpot() {
        assertEquals(new Area(GUI_W - 25, 1, GUI_W - 1, 25), EffectIconRow.normal(GUI_W, 1, 0, false));
        assertEquals(new Area(GUI_W - 75, 1, GUI_W - 1, 51), EffectIconRow.normal(GUI_W, 3, 2, false));
        assertEquals(new Area(GUI_W - 100, 1, GUI_W - 1, 51), EffectIconRow.normal(GUI_W, 1, 4, false));
        assertEquals(new Area(GUI_W - 25, 1, GUI_W - 1, 75), EffectIconRow.normal(GUI_W, 3, 0, true));
        assertEquals(new Area(GUI_W - 51, 1, GUI_W - 1, 75), EffectIconRow.normal(GUI_W, 3, 1, true));
    }

    @Test
    @DisplayName("map top right: JourneyMap's move stands")
    void topRight() {
        Area map = map(GUI_W - MAP - 4, 4);
        assertFalse(ignored(map, 1, 0));
        assertFalse(ignored(map, 5, 3));
        // even when the row is too long to fit: back in the corner it would lie on the map
        assertFalse(ignored(map, 25, 0));
    }

    @Test
    @DisplayName("map in a left corner: the move is ignored, however many icons")
    void leftCorners() {
        for (float top : new float[] {4, GUI_H - MAP - 4}) {
            for (int icons = 1; icons <= 12; icons++) {
                assertTrue(ignored(map(4, top), icons, 0));
                assertTrue(ignored(map(4, top), 0, icons));
            }
        }
    }

    @Test
    @DisplayName("custom spot: the move stands while the icons fit left of the map")
    void customSpot() {
        Area map = map(80, 100);
        assertFalse(ignored(map, 3, 0));
        assertTrue(ignored(map, 4, 0));
    }

    @Test
    @DisplayName("the Live box's shift counts towards running off the edge and towards the map")
    void liveBox() {
        Area normal = EffectIconRow.normal(GUI_W, 3, 0, false);
        Area map = map(80, 200);
        assertFalse(EffectIconRow.ignoreMove(normal, map, move(map), 0, 0));
        assertTrue(EffectIconRow.ignoreMove(normal, map, move(map), -13, 112));
        // a map under the box, where the icons would land
        Area low = map(GUI_W - MAP - 4, 112);
        assertFalse(EffectIconRow.ignoreMove(normal, low, -GUI_W, -13, 112));
    }

    @Test
    @DisplayName("no move, or a move to the right, is never touched")
    void noMove() {
        Area normal = EffectIconRow.normal(GUI_W, 3, 0, false);
        assertFalse(EffectIconRow.ignoreMove(normal, map(4, 4), 0, 0, 0));
        assertFalse(EffectIconRow.ignoreMove(normal, map(4, 4), 10, 0, 0));
    }

    @Test
    @DisplayName("vertical layout: the column's width decides, not the icon count")
    void vertical() {
        Area map = map(60, 100);
        assertFalse(EffectIconRow.ignoreMove(EffectIconRow.normal(GUI_W, 6, 0, true), map, move(map), 0, 0));
        assertTrue(EffectIconRow.ignoreMove(EffectIconRow.normal(GUI_W, 6, 0, true), map(4, 4), move(map(4, 4)), 0, 0));
    }
}
