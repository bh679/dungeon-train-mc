package games.brennan.dungeontrain.perks.effects.speedster;

import net.minecraft.world.item.UseAnim;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which uses Eating Speed shortens, and by how much a vanilla eat shrinks. */
class EatingSpeedTest {

    @Test
    @DisplayName("eating and drinking are sped up; other uses are not")
    void speedsUp() {
        assertTrue(EatingSpeed.speedsUp(UseAnim.EAT));
        assertTrue(EatingSpeed.speedsUp(UseAnim.DRINK));
        for (UseAnim other : UseAnim.values()) {
            if (other == UseAnim.EAT || other == UseAnim.DRINK) continue;
            assertFalse(EatingSpeed.speedsUp(other), other.name());
        }
    }

    @Test
    @DisplayName("a 32-tick eat takes 26, 20 and 8 ticks at 1, 3 and 10 points")
    void vanillaEat() {
        assertEquals(32, SpeedsterPerks.eatTicks(32, 0));
        assertEquals(26, SpeedsterPerks.eatTicks(32, 1));
        assertEquals(20, SpeedsterPerks.eatTicks(32, 3));
        assertEquals(8, SpeedsterPerks.eatTicks(32, 10));
    }
}
