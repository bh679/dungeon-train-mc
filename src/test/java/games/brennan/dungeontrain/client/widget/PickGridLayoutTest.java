package games.brennan.dungeontrain.client.widget;

import games.brennan.dungeontrain.client.widget.PickGridLayout.Box;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PickGridLayoutTest {

    /** The gap and buttons both pickers put under the panel. */
    private static final int BELOW = 24;

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 8, 9, 21, 54, 55, 108})
    void everySlotShowsOnceInsideTheWindow(int unlocked) {
        for (int[] size : new int[][] {{320, 240}, {427, 240}, {480, 270}, {640, 360}}) {
            PickGridLayout first = PickGridLayout.of(size[0], size[1], BELOW, unlocked, false);
            PickGridLayout second = PickGridLayout.of(size[0], size[1], BELOW, unlocked, true);
            int shown = check(first, size);
            if (first.paged()) shown += check(second, size);
            assertEquals(41 + unlocked, shown, unlocked + " slots at " + size[0]);
        }
    }

    private static int check(PickGridLayout layout, int[] size) {
        assertInside(new Box(layout.left(), layout.top(), layout.width(), layout.height() + BELOW), size);
        for (boolean right : new boolean[] {false, true}) {
            if (layout.sidePanel(right) != null) assertInside(layout.sidePanel(right), size);
        }
        List<Box> seen = new ArrayList<>();
        for (int i = 0; i < layout.slotEnd(); i++) {
            Box box = layout.slot(i);
            if (box == null) continue;
            assertInside(box, size);
            for (Box other : seen) assertFalse(overlap(box, other), "slot " + i + " overlaps another");
            if (layout.pageButton() != null) assertFalse(overlap(box, layout.pageButton()), "slot " + i + " under the arrow");
            seen.add(box);
        }
        return seen.size();
    }

    private static boolean overlap(Box a, Box b) {
        return a.x() < b.x() + b.w() && b.x() < a.x() + a.w() && a.y() < b.y() + b.h() && b.y() < a.y() + a.h();
    }

    private static void assertInside(Box b, int[] size) {
        assertTrue(b.x() >= 0 && b.y() >= 0 && b.x() + b.w() <= size[0] && b.y() + b.h() <= size[1],
            b + " leaves " + size[0] + "x" + size[1]);
    }

    @Test
    void noBackpackLooksAsItAlwaysDid() {
        PickGridLayout l = PickGridLayout.of(427, 240, BELOW, 0, true);
        assertFalse(l.paged());
        assertNull(l.pageButton());
        assertNull(l.sidePanel(false));
        assertNull(l.sidePanel(true));
        assertEquals(198, l.width());
        assertEquals((427 - 198) / 2, l.left());
        assertNull(l.slot(41));
    }

    @Test
    void leftPanelFillsBeforeTheRight() {
        PickGridLayout l = PickGridLayout.of(640, 360, BELOW, 55, false);
        assertNotNull(l.sidePanel(true));
        assertTrue(l.slot(41).x() < l.left());
        assertTrue(l.slot(41 + 9).x() < l.slot(41).x(), "columns grow away from the inventory");
        assertTrue(l.slot(41 + 54).x() > l.left() + l.width());
    }
}
