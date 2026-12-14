package games.brennan.dungeontrain.perks.effects.archivist;

import games.brennan.dungeontrain.perks.effects.archivist.LiveEyeArmour.Head;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LiveEyeArmourTest {

    @Test
    void fivePerRankWithTheEye() {
        assertEquals(5.0, LiveEyeArmour.bonus(1, Head.EYE));
        assertEquals(15.0, LiveEyeArmour.bonus(3, Head.EYE));
        assertEquals(50.0, LiveEyeArmour.bonus(10, Head.EYE));
    }

    @Test
    void threePerRankWithATv() {
        assertEquals(3.0, LiveEyeArmour.bonus(1, Head.TV));
        assertEquals(9.0, LiveEyeArmour.bonus(3, Head.TV));
        assertEquals(30.0, LiveEyeArmour.bonus(10, Head.TV));
    }

    @Test
    void nothingWithoutAHatOrPoints() {
        assertEquals(0.0, LiveEyeArmour.bonus(5, Head.NONE));
        assertEquals(0.0, LiveEyeArmour.bonus(0, Head.EYE));
        assertEquals(0.0, LiveEyeArmour.bonus(-2, Head.TV));
    }
}
