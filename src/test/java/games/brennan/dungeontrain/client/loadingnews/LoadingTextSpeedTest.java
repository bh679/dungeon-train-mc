package games.brennan.dungeontrain.client.loadingnews;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class LoadingTextSpeedTest {

    @Test
    @DisplayName("Each step moves one slider notch and stops at the ends")
    void next_movesOneNotch() {
        assertEquals(125, LoadingTextSpeed.next(100, 1));
        assertEquals(75, LoadingTextSpeed.next(100, -1));
        assertEquals(300, LoadingTextSpeed.next(300, 1));
        assertEquals(50, LoadingTextSpeed.next(50, -1));
    }

    @Test
    @DisplayName("A hand-edited speed steps to the nearest notch in that direction")
    void next_landsOnANotch() {
        assertEquals(125, LoadingTextSpeed.next(110, 1));
        assertEquals(100, LoadingTextSpeed.next(110, -1));
    }

    @Test
    @DisplayName("The label is a plain multiple with no trailing zeros")
    void label_isShort() {
        assertEquals("0.5×", LoadingTextSpeed.label(50));
        assertEquals("0.75×", LoadingTextSpeed.label(75));
        assertEquals("1×", LoadingTextSpeed.label(100));
        assertEquals("1.25×", LoadingTextSpeed.label(125));
        assertEquals("2×", LoadingTextSpeed.label(200));
        assertEquals("3×", LoadingTextSpeed.label(300));
    }
}
