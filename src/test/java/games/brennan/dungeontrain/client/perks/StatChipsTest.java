package games.brennan.dungeontrain.client.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class StatChipsTest {

    @Test
    @DisplayName("numbers drop needless decimals; multipliers keep two places")
    void numbers() {
        assertEquals("10", StatChips.number(10.0));
        assertEquals("12.5", StatChips.number(12.5));
        assertEquals("22.6", StatChips.number(22.625));
        assertEquals("-14.8", StatChips.number(-14.8));
        assertEquals("1.25", StatChips.number(1.25, 100.0));
        assertEquals("1.5", StatChips.number(1.5, 100.0));
        assertEquals("2", StatChips.number(2.0, 100.0));
    }

    @Test
    @DisplayName("icon chip: one icon a second while collapsed, every icon once expanded, none for no list")
    void iconsShown() {
        assertArrayEquals(new int[0], StatChips.iconsShown(0, false, 5000L));
        assertArrayEquals(new int[0], StatChips.iconsShown(0, true, 5000L));
        assertArrayEquals(new int[]{0}, StatChips.iconsShown(2, false, 0L));
        assertArrayEquals(new int[]{0}, StatChips.iconsShown(2, false, 999L));
        assertArrayEquals(new int[]{1}, StatChips.iconsShown(2, false, 1000L));
        assertArrayEquals(new int[]{0}, StatChips.iconsShown(2, false, 2000L));
        assertArrayEquals(new int[]{4}, StatChips.iconsShown(9, false, 13_500L));
        assertArrayEquals(new int[]{0, 1, 2}, StatChips.iconsShown(3, true, 7777L));
        assertEquals(1, StatChips.iconsShown(1, false, 123_456L).length);
    }
}
