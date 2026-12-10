package games.brennan.dungeontrain.player;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where death takes everything, and when a new run asks first. */
class LoseAllOnDeathTest {

    @Test
    @DisplayName("The rule holds only with perks on, on a legit run")
    void appliesOnlyWithPerksOnLegit() {
        assertTrue(LoseAllOnDeath.applies(true, false));
        assertFalse(LoseAllOnDeath.applies(true, true), "Free Play keeps the old rules");
        assertFalse(LoseAllOnDeath.applies(false, false), "perks off keeps the old rules");
        assertFalse(LoseAllOnDeath.applies(false, true));
    }

    @Test
    @DisplayName("A new run warns only when the rule holds and something would be lost")
    void warnsOnlyWithSomethingToLose() {
        assertTrue(LoseAllOnDeath.warnBeforeNewRun(true, 3, 0), "carried items");
        assertTrue(LoseAllOnDeath.warnBeforeNewRun(true, 0, 1), "Ender Chest items");
        assertTrue(LoseAllOnDeath.warnBeforeNewRun(true, 2, 5));
        assertFalse(LoseAllOnDeath.warnBeforeNewRun(true, 0, 0), "nothing to lose, no prompt");
        assertFalse(LoseAllOnDeath.warnBeforeNewRun(false, 4, 4), "rule off, no prompt");
    }
}
