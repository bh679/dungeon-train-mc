package games.brennan.dungeontrain.combat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class GearWearCurveTest {

    /** Vanilla's armour wear for a hit. */
    private static float vanillaArmorWear(int hit) {
        return (int) Math.max(1.0F, hit / 4.0F);
    }

    /** What vanilla takes off a shield for the damage it is given. */
    private static int shieldLoss(float damage) {
        return damage < 3.0F ? 0 : 1 + (int) Math.floor(damage);
    }

    @ParameterizedTest(name = "{0} damage")
    @CsvSource({"8, 2, 9", "16, 4, 17", "32, 7, 29", "64, 13, 52", "100, 19, 76"})
    @DisplayName("durability lost per hit")
    void lossPerHit(int hit, int armor, int shield) {
        assertEquals(armor, GearWearCurve.armorWear(vanillaArmorWear(hit)));
        assertEquals(shield, shieldLoss(GearWearCurve.shieldWear(hit)));
    }

    @Test
    @DisplayName("hits up to 16 are vanilla, and a piece that can't be hurt stays at zero")
    void smallHitsAreVanilla() {
        assertEquals(0.0F, GearWearCurve.armorWear(0.0F));
        assertEquals(0.0F, GearWearCurve.shieldWear(0.0F));
        for (int hit = 1; hit <= 16; hit++) {
            assertEquals(vanillaArmorWear(hit), GearWearCurve.armorWear(vanillaArmorWear(hit)));
            assertEquals((float) hit, GearWearCurve.shieldWear(hit));
        }
    }

    @Test
    @DisplayName("harder hits never wear less, and never more than vanilla")
    void risesAndStaysUnderVanilla() {
        for (int hit = 1; hit <= 2000; hit++) {
            assertTrue(GearWearCurve.shieldWear(hit + 1) > GearWearCurve.shieldWear(hit), "shield " + hit);
            assertTrue(GearWearCurve.shieldWear(hit) <= hit, "shield " + hit);
            assertTrue(GearWearCurve.armorWear(hit + 1) >= GearWearCurve.armorWear(hit), "armour " + hit);
            assertTrue(GearWearCurve.armorWear(hit) <= hit, "armour " + hit);
        }
    }
}
