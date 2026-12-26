package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link BlockPlacers}: who may place blocks, and how often. */
final class BlockPlacersTest {

    private static final String SPEED = "minecraft:speed";

    @Test
    @DisplayName("no mob places blocks before level 250")
    void nothingBeforeTheStart() {
        assertEquals(0.0, BlockPlacers.chance(249, 0, 0));
        assertEquals(0.0, BlockPlacers.chance(0, 0, 0));
    }

    @Test
    @DisplayName("a mob with no effects: 10% at 250, 30 points more every 100 levels, at most 100%")
    void chanceClimbs() {
        assertEquals(0.10, BlockPlacers.chance(250, 0, 0), 1e-9);
        assertEquals(0.40, BlockPlacers.chance(350, 0, 0), 1e-9);
        assertEquals(0.70, BlockPlacers.chance(450, 0, 0), 1e-9);
        assertEquals(1.0, BlockPlacers.chance(550, 0, 0), 1e-9);
        assertEquals(1.0, BlockPlacers.chance(1000, 0, 0), 1e-9);
    }

    @Test
    @DisplayName("each effect takes 5% of the chance away")
    void effectsLowerTheChance() {
        assertEquals(0.10 * 0.95, BlockPlacers.chance(250, 0, 1), 1e-9);
        assertEquals(0.40 * 0.75, BlockPlacers.chance(350, 0, 5), 1e-9);
    }

    @Test
    @DisplayName("no Speed at 250, then one more level of it every 100 levels")
    void speedLimit() {
        assertEquals(0.0, BlockPlacers.chance(250, 1, 1));
        assertEquals(0.0, BlockPlacers.chance(349, 1, 1));
        assertTrue(BlockPlacers.chance(350, 1, 1) > 0);
        assertEquals(0.0, BlockPlacers.chance(350, 2, 1));
        assertTrue(BlockPlacers.chance(450, 2, 1) > 0);
        assertTrue(BlockPlacers.chance(1000, 7, 1) > 0);
        assertEquals(0.0, BlockPlacers.chance(1000, 8, 1));
    }

    @Test
    @DisplayName("some mobs can place blocks at every level")
    void neverZero() {
        for (int level = BlockPlacers.START_LEVEL; level <= 5000; level++) {
            var speed = ProceduralTiers.effectsFor(level).stream().filter(e -> e.id().toString().equals(SPEED))
                    .findFirst().orElseThrow();
            boolean slowEnough = speed.minAmplifier() + 1 <= BlockPlacers.maxSpeedLevel(level);
            assertTrue(slowEnough || speed.chance() < 1.0, "nobody can place blocks at level " + level);
            // From 350 on it does not rest on the few mobs that miss Speed.
            if (level >= 350) assertTrue(slowEnough, "only mobs with no Speed at level " + level);
        }
    }
}
