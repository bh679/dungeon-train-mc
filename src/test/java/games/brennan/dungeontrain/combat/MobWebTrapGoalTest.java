package games.brennan.dungeontrain.combat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link MobWebTrapGoal}: how long a player is left alone between webs. */
final class MobWebTrapGoalTest {

    @Test
    @DisplayName("6 seconds between webs on one player, whichever mob places them")
    void playerCooldown() {
        assertTrue(MobWebTrapGoal.leftAloneLongEnough(null, 0));
        assertFalse(MobWebTrapGoal.leftAloneLongEnough(1000L, 1119));
        assertTrue(MobWebTrapGoal.leftAloneLongEnough(1000L, 1120));
    }

    @Test
    @DisplayName("a clock that went back, in a new world, does not keep them safe for ever")
    void earlierClock() {
        assertTrue(MobWebTrapGoal.leftAloneLongEnough(1000L, 5));
    }
}
