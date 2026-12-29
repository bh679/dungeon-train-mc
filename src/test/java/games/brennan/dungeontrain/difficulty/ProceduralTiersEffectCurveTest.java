package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for the potion-effect curve in {@link ProceduralTiers}: how often a mob gets each effect and
 * the lowest and highest amplifier it can roll. Amplifier 0 is level I.
 */
final class ProceduralTiersEffectCurveTest {

    private static final int MAX_LEVEL = 2000;
    private static final double EPS = 1.0e-9;

    /** Start level, levels per cap step (0 = always level I), chance ramp, top chance up to level 100. */
    private record Expected(int start, int capEvery, int ramp, double chance) {}

    private static final Map<String, Expected> EFFECTS = Map.of(
        "speed",           new Expected(15, 25, 15, 0.80),
        "strength",        new Expected(25, 25, 20, 0.90),
        "resistance",      new Expected(35, 25, 25, 0.80),
        "fire_resistance", new Expected(40, 0, 20, 0.70),
        "regeneration",    new Expected(50, 100, 100, 0.40),
        "jump_boost",      new Expected(60, 25, 25, 0.60),
        "absorption",      new Expected(80, 25, 25, 0.70),
        "slow_falling",    new Expected(90, 0, 25, 0.50),
        "haste",           new Expected(120, 250, 25, 0.60));

    private static DifficultyTier.EffectSpec spec(String id, int level) {
        return ProceduralTiers.effectsFor(level).stream()
                .filter(s -> s.id().getPath().equals(id))
                .findFirst().orElseThrow();
    }

    private static int expectedCap(String id, Expected e, int level) {
        if (e.capEvery() == 0) return 0;
        if (id.equals("resistance") && level > 250) return 8 + (level - 250) / 100;
        if (level <= 100 || e.capEvery() != 25 || id.equals("resistance")) return (level - e.start()) / e.capEvery();
        int stepsBy100 = (100 - e.start()) / 25;
        return stepsBy100 + (level - e.start() - 25 * stepsBy100) / 28;
    }

    /** Lowest amplifier: level II at {@code from}, then one more every {@code every} levels, within the cap. */
    private static int expectedMin(String id, int cap, int level) {
        int[] climb = switch (id) {
            case "absorption" -> new int[] {225, 150};
            case "strength" -> new int[] {275, 150};
            case "resistance" -> new int[] {400, 150};
            case "speed" -> new int[] {450, 150};
            case "haste" -> new int[] {500, 300};
            default -> null;
        };
        if (climb == null || level < climb[0]) return 0;
        return Math.min(cap, 1 + (level - climb[0]) / climb[1]);
    }

    @Test
    @DisplayName("every effect has its minimum, cap and chance at every level")
    void everyEffectAtEveryLevel() {
        for (int level = 1; level <= MAX_LEVEL; level++) {
            Set<String> seen = new HashSet<>();
            for (DifficultyTier.EffectSpec spec : ProceduralTiers.effectsFor(level)) {
                String id = spec.id().getPath();
                String at = id + " at level " + level;
                Expected e = EFFECTS.get(id);
                double halvings = id.equals("jump_boost") || id.equals("regeneration") ? 0 : Math.max(0, level - 100) / 150.0;
                double miss = (1.0 - e.chance()) * Math.pow(0.5, halvings);
                double ramp = Math.min(1.0, (double) (level - e.start()) / e.ramp());
                assertEquals(expectedCap(id, e, level), spec.amplifier(), at);
                assertEquals(expectedMin(id, spec.amplifier(), level), spec.minAmplifier(), at);
                assertEquals(ramp * (1.0 - miss), spec.chance(), EPS, at);
                seen.add(id);
            }
            for (Map.Entry<String, Expected> e : EFFECTS.entrySet()) {
                assertEquals(level > e.getValue().start(), seen.contains(e.getKey()), e.getKey() + " at " + level);
            }
        }
    }

    @Test
    @DisplayName("chances, minimums and caps never fall, and no effect ever becomes certain")
    void neverFallsNeverCertain() {
        Map<String, DifficultyTier.EffectSpec> previous = new HashMap<>();
        for (int level = 1; level <= MAX_LEVEL; level++) {
            for (DifficultyTier.EffectSpec spec : ProceduralTiers.effectsFor(level)) {
                String at = spec.id() + " at level " + level;
                assertTrue(spec.chance() < 1.0, at);
                DifficultyTier.EffectSpec before = previous.put(spec.id().getPath(), spec);
                if (before == null) continue;
                assertTrue(spec.chance() >= before.chance(), at);
                assertTrue(spec.minAmplifier() >= before.minAmplifier(), at);
                assertTrue(spec.amplifier() >= before.amplifier(), at);
            }
        }
    }

    @ParameterizedTest(name = "level {0}: {1} missing Speed")
    @CsvSource({"30, 0.20", "100, 0.20", "250, 0.10", "400, 0.05", "550, 0.025"})
    @DisplayName("the chance of missing an effect halves every 150 levels past 100")
    void missHalves(int level, double miss) {
        assertEquals(miss, 1.0 - spec("speed", level).chance(), EPS);
    }

    @Test
    @DisplayName("Jump Boost stays a random roll: 60% of mobs, any level from I up to its cap")
    void jumpBoostNeverGuaranteed() {
        for (int level = 100; level <= MAX_LEVEL; level++) {
            assertEquals(0.60, spec("jump_boost", level).chance(), EPS, "level " + level);
            assertEquals(0, spec("jump_boost", level).minAmplifier(), "level " + level);
        }
    }

    @ParameterizedTest(name = "level {0}: minimums add up to {1}")
    @CsvSource({"100, 8", "200, 9", "250, 10", "350, 11", "450, 15", "650, 20", "1000, 31"})
    @DisplayName("the total of every effect's lowest level climbs slowly")
    void totalMinimumClimbs(int level, int total) {
        assertEquals(total, ProceduralTiers.effectsFor(level).stream().mapToInt(s -> s.minAmplifier() + 1).sum());
    }

    @Test
    @DisplayName("Regeneration stays uncommon: 40% at most, one level higher every 100")
    void regenerationStaysUncommon() {
        for (int level = 150; level <= MAX_LEVEL; level++) {
            assertEquals(0.40, spec("regeneration", level).chance(), EPS, "level " + level);
            assertEquals((level - 50) / 100, spec("regeneration", level).amplifier(), "level " + level);
        }
    }

    @ParameterizedTest(name = "Resistance {0}: {1}")
    @CsvSource({"0, 0.4", "1, 0.36", "3, 0.2916", "10, 0.13947137604"})
    @DisplayName("each level of Resistance takes a tenth off the chance of Regeneration")
    void resistanceLowersRegeneration(int resistanceLevel, double chance) {
        assertEquals(chance, ProceduralTiers.regenerationChance(0.40, resistanceLevel), EPS);
    }

    @Test
    @DisplayName("Resistance is rolled before the Regeneration that depends on it")
    void resistanceRollsFirst() {
        var ids = ProceduralTiers.effectsFor(200).stream().map(s -> s.id().getPath()).toList();
        assertTrue(ids.indexOf("resistance") < ids.indexOf("regeneration"));
    }

    @Test
    @DisplayName("no two minimums ever go up at the same level")
    void minimumsGoUpOneAtATime() {
        Map<String, Integer> previous = new HashMap<>();
        for (int level = 1; level <= MAX_LEVEL; level++) {
            Set<String> climbed = new HashSet<>();
            for (DifficultyTier.EffectSpec spec : ProceduralTiers.effectsFor(level)) {
                Integer before = previous.put(spec.id().getPath(), spec.minAmplifier());
                if (before != null && spec.minAmplifier() > before) climbed.add(spec.id().getPath());
            }
            assertTrue(climbed.size() <= 1, climbed + " at level " + level);
        }
    }

    @Test
    @DisplayName("a mob can always roll Speed slow enough to be one that places blocks")
    void slowMobsStayPossible() {
        for (int level = 350; level <= MAX_LEVEL; level++) {
            int slowEnough = (level - 250) / 100;
            assertTrue(spec("speed", level).minAmplifier() + 1 <= slowEnough, "level " + level);
        }
    }

    @ParameterizedTest(name = "level {0}: Speed amplifier {1}")
    @CsvSource({"89, 2", "90, 3", "100, 3", "117, 3", "118, 4", "145, 4", "146, 5", "650, 23", "1000, 35"})
    @DisplayName("a cap slows to +1 per 28 levels past 100, with no jump")
    void capSlows(int level, int amplifier) {
        assertEquals(amplifier, spec("speed", level).amplifier());
    }

    @ParameterizedTest(name = "level {0}: Resistance amplifier {1}")
    @CsvSource({"225, 7", "234, 7", "235, 8", "249, 8", "250, 8", "349, 8", "350, 9", "449, 9", "450, 10", "1000, 15"})
    @DisplayName("Resistance's cap slows to +1 per 100 levels past 250, with no jump")
    void resistanceSlows(int level, int amplifier) {
        assertEquals(amplifier, spec("resistance", level).amplifier());
    }
}
