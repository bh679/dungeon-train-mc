package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link AdvancementCountBar}: how a count reads and how far it fills the bar. */
final class AdvancementCountBarTest {

    @Test
    @DisplayName("counts are shortened, rounded down")
    void compact() {
        assertEquals("0", AdvancementCountBar.compact(0));
        assertEquals("0", AdvancementCountBar.compact(-3));
        assertEquals("999", AdvancementCountBar.compact(999));
        assertEquals("1K", AdvancementCountBar.compact(1_000));
        assertEquals("12.3K", AdvancementCountBar.compact(12_399));
        assertEquals("250K", AdvancementCountBar.compact(250_000));
        assertEquals("999.9K", AdvancementCountBar.compact(999_999));
        assertEquals("1M", AdvancementCountBar.compact(1_000_000));
        assertEquals("1.5M", AdvancementCountBar.compact(1_599_999));
    }

    @Test
    @DisplayName("the bar fills with the count and never reads full before it is earned")
    void fraction() {
        assertEquals(0F, AdvancementCountBar.fraction(0, 1_000_000));
        assertEquals(0.25F, AdvancementCountBar.fraction(250_000, 1_000_000));
        assertTrue(AdvancementCountBar.fraction(2_000_000, 1_000_000) < 1F);
        assertEquals(0F, AdvancementCountBar.fraction(5, 0));
    }
}
