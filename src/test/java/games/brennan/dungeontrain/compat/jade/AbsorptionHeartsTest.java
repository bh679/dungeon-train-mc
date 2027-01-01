package games.brennan.dungeontrain.compat.jade;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How much gold a mob's tooltip shows for its absorption. */
class AbsorptionHeartsTest {

    @Test
    void noAbsorptionShowsNothing() {
        assertTrue(AbsorptionHearts.of(0f, false).isEmpty());
        assertTrue(AbsorptionHearts.of(-1f, false).isEmpty());
        assertTrue(AbsorptionHearts.of(Float.NaN, true).isEmpty());
    }

    @Test
    void wholeHearts() {
        AbsorptionHearts hearts = AbsorptionHearts.of(4f, false);
        assertEquals(2, hearts.hearts());
        assertFalse(hearts.isHalf(0));
        assertFalse(hearts.isHalf(1));
    }

    @Test
    void oddPointsEndInAHalfHeart() {
        AbsorptionHearts hearts = AbsorptionHearts.of(7f, false);
        assertEquals(4, hearts.hearts());
        assertFalse(hearts.isHalf(2));
        assertTrue(hearts.isHalf(3));
    }

    @Test
    void fractionsRoundUpToTheNextHalfHeart() {
        assertEquals(1, AbsorptionHearts.of(0.2f, false).points());
        assertTrue(AbsorptionHearts.of(0.2f, false).isHalf(0));
        assertEquals(4, AbsorptionHearts.of(3.1f, false).points());
    }

    @Test
    void moreThanTenHeartsBecomeANumber() {
        assertFalse(AbsorptionHearts.of(20f, false).asNumber());
        AbsorptionHearts over = AbsorptionHearts.of(20.5f, false);
        assertTrue(over.asNumber());
        assertEquals(1, over.hearts());
        assertEquals(21, over.points());
    }

    @Test
    void followsHealthShownAsANumber() {
        AbsorptionHearts hearts = AbsorptionHearts.of(1f, true);
        assertTrue(hearts.asNumber());
        assertEquals(1, hearts.hearts());
        assertFalse(hearts.isHalf(0), "the heart beside a number is a label, always whole");
    }
}
