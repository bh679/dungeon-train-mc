package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link EffectSoftCaps}: Resistance, Regeneration and mob Speed keep improving past IV, by less each level. */
final class EffectSoftCapsTest {

    private static final double EPS = 0.01;
    private static final int MAX_AMPLIFIER = 255;

    @Test
    @DisplayName("levels I-IV stay vanilla; V and above are soft-capped")
    void softCapStartsAtLevelFive() {
        assertFalse(EffectSoftCaps.isSoftCapped(3));
        assertTrue(EffectSoftCaps.isSoftCapped(4));
    }

    @Test
    @DisplayName("Resistance lets through 80% / level")
    void resistanceValues() {
        assertEquals(0.20, EffectSoftCaps.resistanceDamageFraction(3), EPS);
        assertEquals(0.16, EffectSoftCaps.resistanceDamageFraction(4), EPS);
        assertEquals(0.08, EffectSoftCaps.resistanceDamageFraction(9), EPS);
        assertEquals(0.04, EffectSoftCaps.resistanceDamageFraction(19), EPS);
    }

    @Test
    @DisplayName("a player's Regeneration climbs from 3.33 towards 10 HP/s")
    void playerRegenValues() {
        assertEquals(3.33, EffectSoftCaps.playerRegenHealPerSecond(3), EPS);
        assertEquals(4.67, EffectSoftCaps.playerRegenHealPerSecond(4), EPS);
        assertEquals(7.33, EffectSoftCaps.playerRegenHealPerSecond(9), EPS);
        assertEquals(8.67, EffectSoftCaps.playerRegenHealPerSecond(19), EPS);
    }

    @Test
    @DisplayName("Resistance and player Regeneration improve every level and never reach their limit")
    void monotonicAndBounded() {
        for (int amp = 4; amp < MAX_AMPLIFIER; amp++) {
            double taken = EffectSoftCaps.resistanceDamageFraction(amp);
            double next = EffectSoftCaps.resistanceDamageFraction(amp + 1);
            assertTrue(next < taken && next > 0, "resistance at " + (amp + 1) + ": " + next);

            double heal = EffectSoftCaps.playerRegenHealPerSecond(amp);
            double nextHeal = EffectSoftCaps.playerRegenHealPerSecond(amp + 1);
            assertTrue(nextHeal > heal && nextHeal < EffectSoftCaps.PLAYER_REGEN_CEILING_HP_PER_SEC,
                    "regen at " + (amp + 1) + ": " + nextHeal);
        }
    }

    @Test
    @DisplayName("mob Regeneration climbs slowly from level IV's 3.33 HP/s, past 10 in the end")
    void mobRegenValues() {
        assertEquals(3.33, EffectSoftCaps.mobRegenHealPerSecond(3), EPS);
        assertEquals(3.91, EffectSoftCaps.mobRegenHealPerSecond(4), EPS);
        assertEquals(5.96, EffectSoftCaps.mobRegenHealPerSecond(10), EPS);
        assertEquals(9.25, EffectSoftCaps.mobRegenHealPerSecond(38), EPS);
        assertEquals(9.38, EffectSoftCaps.mobRegenHealPerSecond(40), EPS);
        assertTrue(EffectSoftCaps.mobRegenHealPerSecond(MAX_AMPLIFIER) > 10.0);
    }

    @Test
    @DisplayName("mob Regeneration from V up always rises, by less each level")
    void mobRegenRisesByLess() {
        for (int amp = 4; amp < MAX_AMPLIFIER; amp++) {
            double before = EffectSoftCaps.mobRegenHealPerSecond(amp - 1);
            double here = EffectSoftCaps.mobRegenHealPerSecond(amp);
            double next = EffectSoftCaps.mobRegenHealPerSecond(amp + 1);
            assertTrue(next > here, "regen at " + (amp + 1) + ": " + next);
            assertTrue(next - here < here - before, "step at " + (amp + 1));
        }
    }

    @Test
    @DisplayName("healing tick by tick adds up to vanilla's pace to IV and the soft curve after")
    void mobRegenOnTickAddsUp() {
        int ticks = 600;
        int[] vanillaHeals = {12, 24, 50, 100};
        for (int amp = 0; amp <= 10; amp++) {
            double healed = 0;
            for (int tick = 1; tick <= ticks; tick++) healed += EffectSoftCaps.regenHealOnTick(tick, amp, false);
            double expected = amp < 4 ? vanillaHeals[amp] : 30 * EffectSoftCaps.mobRegenHealPerSecond(amp);
            assertEquals(expected, healed, 0.01, "amplifier " + amp);
        }
    }

    @Test
    @DisplayName("Degeneration takes from the living what Regeneration would heal, in hits 10+ ticks apart")
    void degenerationMatchesRegeneration() {
        int ticks = 600;
        for (boolean player : new boolean[] {false, true}) {
            for (int amp = 0; amp <= 10; amp++) {
                double healed = 0;
                double hurt = 0;
                int lastHit = -10;
                for (int tick = 1; tick <= ticks; tick++) {
                    healed += EffectSoftCaps.regenHealOnTick(tick, amp, player);
                    float damage = EffectSoftCaps.degenerationDamageOnTick(tick, amp, player);
                    if (damage <= 0) continue;
                    assertTrue(tick - lastHit >= 10, "amplifier " + amp + " hits again after " + (tick - lastHit));
                    lastHit = tick;
                    hurt += damage;
                }
                assertEquals(healed, hurt, 0.01, "amplifier " + amp + " player " + player);
            }
        }
    }

    @Test
    @DisplayName("mob Speed is vanilla to IV, then climbs slowly")
    void mobSpeedValues() {
        assertEquals(0.2, EffectSoftCaps.mobSpeedBonus(0), EPS);
        assertEquals(0.8, EffectSoftCaps.mobSpeedBonus(3), EPS);
        assertEquals(0.93, EffectSoftCaps.mobSpeedBonus(4), EPS);
        assertEquals(1.2, EffectSoftCaps.mobSpeedBonus(7), EPS);
        assertEquals(1.48, EffectSoftCaps.mobSpeedBonus(12), EPS);
        assertEquals(2.13, EffectSoftCaps.mobSpeedBonus(39), EPS);
    }

    @Test
    @DisplayName("mob Speed from V up always rises, by less each level, and stays below vanilla")
    void mobSpeedRisesBelowVanilla() {
        for (int amp = 4; amp < MAX_AMPLIFIER; amp++) {
            double before = EffectSoftCaps.mobSpeedBonus(amp - 1);
            double here = EffectSoftCaps.mobSpeedBonus(amp);
            double next = EffectSoftCaps.mobSpeedBonus(amp + 1);
            assertTrue(next > here, "speed at " + (amp + 1) + ": " + next);
            assertTrue(next - here < here - before, "step at " + (amp + 1));
            assertTrue(here < EffectSoftCaps.SPEED_BONUS_PER_LEVEL * (amp + 1), "vanilla at " + amp);
        }
    }
}
