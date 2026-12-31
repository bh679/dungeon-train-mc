package games.brennan.dungeontrain.combat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link MobPearlGoal}: how far away a player is worth a throw. */
final class MobPearlGoalTest {

    @Test
    @DisplayName("only from 8 to 32 blocks away")
    void range() {
        assertFalse(MobPearlGoal.worthAThrow(7.9));
        assertTrue(MobPearlGoal.worthAThrow(8));
        assertTrue(MobPearlGoal.worthAThrow(32));
        assertFalse(MobPearlGoal.worthAThrow(32.1));
    }
}
