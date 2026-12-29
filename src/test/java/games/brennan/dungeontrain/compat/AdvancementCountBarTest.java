package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link AdvancementCountBar}: how far a count fills the bar. */
final class AdvancementCountBarTest {

    @Test
    @DisplayName("the bar fills with the count and never reads full before it is earned")
    void fraction() {
        assertEquals(0F, AdvancementCountBar.fraction(0, 1_000_000));
        assertEquals(0.25F, AdvancementCountBar.fraction(250_000, 1_000_000));
        assertTrue(AdvancementCountBar.fraction(2_000_000, 1_000_000) < 1F);
        assertEquals(0F, AdvancementCountBar.fraction(5, 0));
    }
}
