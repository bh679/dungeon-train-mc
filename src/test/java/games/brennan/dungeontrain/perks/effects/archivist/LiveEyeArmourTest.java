package games.brennan.dungeontrain.perks.effects.archivist;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LiveEyeArmourTest {

    @Test
    void fivePerRankWhileWearingTheEye() {
        assertEquals(5.0, LiveEyeArmour.bonus(1, true));
        assertEquals(15.0, LiveEyeArmour.bonus(3, true));
        assertEquals(50.0, LiveEyeArmour.armourAtRank(10));
    }

    @Test
    void nothingWithoutTheEyeOrPoints() {
        assertEquals(0.0, LiveEyeArmour.bonus(5, false));
        assertEquals(0.0, LiveEyeArmour.bonus(0, true));
        assertEquals(0.0, LiveEyeArmour.bonus(-2, true));
    }
}
