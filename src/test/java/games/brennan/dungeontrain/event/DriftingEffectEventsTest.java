package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DriftingEffectEventsTest {

    /** A jump drops footing for a poll or two; the effect must not come off for that. */
    @Test
    void graceOutlastsTwoMissedPolls() {
        assertTrue(DriftingEffectEvents.OFF_GRACE_POLLS > 2);
    }

    /** A build with no coal goes nowhere; an unknown count (-1) gets the benefit of the doubt. */
    @Test
    void onlyAKnownZeroIsUnfuelled() {
        assertFalse(DriftingEffectEvents.hasFuel(0));
        assertTrue(DriftingEffectEvents.hasFuel(1));
        assertTrue(DriftingEffectEvents.hasFuel(-1));
    }
}
