package games.brennan.dungeontrain.perks.effects.archivist;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LiveEyeArmourTest {

    @Test
    void onePerRankWhileWearingTheEye() {
        assertEquals(1.0, LiveEyeArmour.bonus(1, true));
        assertEquals(3.0, LiveEyeArmour.bonus(3, true));
        assertEquals(10.0, LiveEyeArmour.armourAtRank(10));
    }

    @Test
    void nothingWithoutTheEyeOrPoints() {
        assertEquals(0.0, LiveEyeArmour.bonus(5, false));
        assertEquals(0.0, LiveEyeArmour.bonus(0, true));
        assertEquals(0.0, LiveEyeArmour.bonus(-2, true));
    }
}
