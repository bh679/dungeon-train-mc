package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.compat.CreakingPrey.Candidate;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Creaking's dealings with PlayerMobs: who wakes it, who it goes after, when it stays awake. */
final class CreakingPreyTest {

    private static Candidate mob(boolean attackable, boolean looking, boolean visible, double dist) {
        return new Candidate(attackable, looking, visible, dist * dist);
    }

    @Test
    void aLookFromCloseWakesIt() {
        assertEquals(0, CreakingPrey.wakes(List.of(mob(true, true, true, 11.9))));
    }

    @Test
    void aLookFromTwelveBlocksOrMoreDoesNot() {
        assertEquals(CreakingPrey.NONE, CreakingPrey.wakes(List.of(mob(true, true, true, 12.0))));
    }

    @Test
    void aMobThatIsNotLookingDoesNotWakeIt() {
        assertEquals(CreakingPrey.NONE, CreakingPrey.wakes(List.of(mob(true, false, true, 3.0))));
    }

    @Test
    void aMobItMayNotAttackNeverWakesItOrKeepsItAwake() {
        List<Candidate> only = List.of(mob(false, true, true, 3.0));
        assertEquals(CreakingPrey.NONE, CreakingPrey.wakes(only));
        assertEquals(CreakingPrey.NONE, CreakingPrey.target(only));
        assertFalse(CreakingPrey.keepsAwake(only));
    }

    @Test
    void theFirstLookerWakesItNotANearerMobLookingAway() {
        assertEquals(1, CreakingPrey.wakes(List.of(mob(true, false, true, 2.0), mob(true, true, true, 9.0))));
    }

    @Test
    void itGoesAfterTheNearestMobItCanSee() {
        assertEquals(2, CreakingPrey.target(List.of(
            mob(true, false, false, 2.0), mob(true, false, true, 9.0), mob(true, true, true, 5.0))));
    }

    @Test
    void withNobodyInSightItHasNoTargetButStaysAwake() {
        List<Candidate> hidden = List.of(mob(true, false, false, 4.0));
        assertEquals(CreakingPrey.NONE, CreakingPrey.target(hidden));
        assertTrue(CreakingPrey.keepsAwake(hidden));
    }

    @Test
    void withNoMobsAroundItGoesBackToSleep() {
        assertFalse(CreakingPrey.keepsAwake(List.of()));
        assertEquals(CreakingPrey.NONE, CreakingPrey.wakes(List.of()));
        assertEquals(CreakingPrey.NONE, CreakingPrey.target(List.of()));
    }
}
