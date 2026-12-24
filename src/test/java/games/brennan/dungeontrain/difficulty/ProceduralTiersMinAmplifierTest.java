package games.brennan.dungeontrain.difficulty;

import games.brennan.dungeontrain.difficulty.ProceduralTiers.Floor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link ProceduralTiers#minAmplifier(int, int, Floor)}: the lowest amplifier a mob rolls for a
 * buff. Amplifier 0 is level I. Each buff names its {@link Floor}; none ever passes the cap.
 */
final class ProceduralTiersMinAmplifierTest {

    private static final int HIGH_CAP = 100;
    private static final int MAX_LEVEL = 2000;
    private static final double EPS = 1.0e-9;

    /** Start level, levels per cap step (0 = always level I), chance ramp, top chance, floor. */
    private record Expected(int start, int capEvery, int ramp, double chance, Floor floor) {
        int cap(int level) {
            return capEvery == 0 ? 0 : (level - start) / capEvery;
        }
    }

    private static final Map<String, Expected> EFFECTS = Map.of(
        "speed",           new Expected(15, 25, 15, 0.80, Floor.FAST),
        "strength",        new Expected(25, 25, 20, 0.90, Floor.STANDARD),
        "resistance",      new Expected(35, 25, 25, 0.80, Floor.RESISTANCE),
        "fire_resistance", new Expected(40, 0, 20, 0.70, Floor.STANDARD),
        "regeneration",    new Expected(50, 25, 25, 0.70, Floor.STANDARD),
        "jump_boost",      new Expected(60, 25, 25, 0.60, Floor.FAST),
        "absorption",      new Expected(80, 25, 25, 0.70, Floor.FAST),
        "slow_falling",    new Expected(90, 0, 25, 0.50, Floor.STANDARD),
        "haste",           new Expected(120, 250, 25, 0.60, Floor.STANDARD));

    @Test
    @DisplayName("standard floor: II at 250, then +1 every 100")
    void standardFloor() {
        assertSteps(Floor.STANDARD, 250, 350, 450, 550);
    }

    @Test
    @DisplayName("fast floor: II at 100, then +1 every 50")
    void fastFloor() {
        assertSteps(Floor.FAST, 100, 150, 200, 250);
        assertEquals(5, ProceduralTiers.minAmplifier(317, HIGH_CAP, Floor.FAST));
        assertEquals(9, ProceduralTiers.minAmplifier(500, HIGH_CAP, Floor.FAST));
        assertEquals(19, ProceduralTiers.minAmplifier(1000, HIGH_CAP, Floor.FAST));
    }

    @Test
    @DisplayName("Resistance floor: II at 140, then +1 every 125")
    void resistanceFloor() {
        assertSteps(Floor.RESISTANCE, 140, 265, 390, 515);
        assertEquals(8, ProceduralTiers.minAmplifier(1000, HIGH_CAP, Floor.RESISTANCE));
    }

    @Test
    @DisplayName("no floor is ever below the standard one")
    void neverBelowStandard() {
        for (int level = 0; level <= MAX_LEVEL; level++) {
            int standard = level < 250 ? 0 : 1 + (level - 250) / 100;
            assertEquals(standard, ProceduralTiers.minAmplifier(level, HIGH_CAP, Floor.STANDARD));
            for (Floor floor : Floor.values()) {
                assertTrue(ProceduralTiers.minAmplifier(level, HIGH_CAP, floor) >= standard, floor + " at " + level);
            }
        }
    }

    @Test
    @DisplayName("a floor never exceeds the cap, and level-less effects stay at I")
    void neverAboveCap() {
        for (Floor floor : Floor.values()) {
            assertEquals(2, ProceduralTiers.minAmplifier(1000, 2, floor));
            assertEquals(0, ProceduralTiers.minAmplifier(1000, 0, floor));
        }
    }

    @Test
    @DisplayName("every effect keeps its cap and chance, and uses its own floor, at every level")
    void everyEffectAtEveryLevel() {
        for (int level = 1; level <= MAX_LEVEL; level++) {
            Set<String> seen = new HashSet<>();
            for (DifficultyTier.EffectSpec spec : ProceduralTiers.effectsFor(level)) {
                String id = spec.id().getPath();
                String at = id + " at level " + level;
                Expected e = EFFECTS.get(id);
                int cap = e.cap(level);
                double chance = Math.min(e.chance(), (double) (level - e.start()) / e.ramp() * e.chance());
                assertEquals(cap, spec.amplifier(), at);
                assertEquals(chance, spec.chance(), EPS, at);
                assertEquals(ProceduralTiers.minAmplifier(level, cap, e.floor()), spec.minAmplifier(), at);
                assertTrue(spec.minAmplifier() >= 0 && spec.minAmplifier() <= cap, at);
                seen.add(id);
            }
            for (Map.Entry<String, Expected> e : EFFECTS.entrySet()) {
                assertEquals(level > e.getValue().start(), seen.contains(e.getKey()), e.getKey() + " at " + level);
            }
        }
    }

    /** The floor is one level lower just before each of {@code steps}, which reach II, III, IV... in turn. */
    private static void assertSteps(Floor floor, int... steps) {
        for (int i = 0; i < steps.length; i++) {
            assertEquals(i, ProceduralTiers.minAmplifier(steps[i] - 1, HIGH_CAP, floor), "before " + steps[i]);
            assertEquals(i + 1, ProceduralTiers.minAmplifier(steps[i], HIGH_CAP, floor), "at " + steps[i]);
        }
    }
}
