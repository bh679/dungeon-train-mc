package games.brennan.dungeontrain.client.menu;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SocialsToggleButtonTest {

    @Test
    void movesToTheNextAccountEverySecondAndWrapsAround() {
        assertEquals(0, SocialsToggleButton.indexAt(0L, 9));
        assertEquals(0, SocialsToggleButton.indexAt(999L, 9));
        assertEquals(1, SocialsToggleButton.indexAt(1000L, 9));
        assertEquals(8, SocialsToggleButton.indexAt(8_500L, 9));
        assertEquals(0, SocialsToggleButton.indexAt(9_000L, 9));
    }
}
