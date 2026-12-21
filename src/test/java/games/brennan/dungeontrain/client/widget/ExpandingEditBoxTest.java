package games.brennan.dungeontrain.client.widget;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExpandingEditBoxTest {

    @Test
    @DisplayName("The full-screen icon takes its own column only when it can't sit above the end button")
    void iconRoom() {
        int own = ExpandingEditBox.ICON + ExpandingEditBox.PAD;
        assertEquals(own, ExpandingEditBox.iconRoom(false, 20));
        assertEquals(own, ExpandingEditBox.iconRoom(false, 200));
        assertEquals(own, ExpandingEditBox.iconRoom(true, 20));
        assertEquals(0, ExpandingEditBox.iconRoom(true, 200));
    }

    @Test
    @DisplayName("Stacked, the icon and the end button never touch")
    void stacking() {
        int least = ExpandingEditBox.PAD + ExpandingEditBox.ICON + 2 + ExpandingEditBox.END_ROOM;
        assertTrue(ExpandingEditBox.stacks(least));
        assertFalse(ExpandingEditBox.stacks(least - 1));
    }
}
