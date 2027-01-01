package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link BlockPlacers}: exit blockers are picked from the builders. Shares are in {@link AbilityCurveTest}. */
final class BlockPlacersTest {

    @Test
    @DisplayName("no builder blocks exits before level 400, and all of them do once both shares meet")
    void exitBlockersAmongBuilders() {
        assertEquals(0.0, BlockPlacers.exitChanceForBuilder(0));
        assertEquals(0.0, BlockPlacers.exitChanceForBuilder(399));
        assertEquals(0.05 / 0.21, BlockPlacers.exitChanceForBuilder(400), 1e-9);
        assertEquals(1.0, BlockPlacers.exitChanceForBuilder(963), 1e-9);
    }

    @Test
    @DisplayName("never more exit blockers than builders")
    void neverMoreThanBuilders() {
        for (int level = 0; level <= 5000; level++) {
            double chance = BlockPlacers.exitChanceForBuilder(level);
            assertTrue(chance >= 0.0 && chance <= 1.0, "level " + level);
            assertTrue(AbilityCurve.share(level, BlockPlacers.EXIT_START_LEVEL) <= BlockPlacers.chance(level), "level " + level);
        }
    }
}
