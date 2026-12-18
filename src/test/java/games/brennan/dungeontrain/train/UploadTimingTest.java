package games.brennan.dungeontrain.train;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a build's waiting changes may go up. */
class UploadTimingTest {

    private final UploadTiming timing = new UploadTiming();

    @Test
    void changesWaitForTheHold() {
        timing.changed(1_000);
        assertFalse(timing.due(1_000, false));
        assertFalse(timing.due(1_000 + UploadTiming.HOLD_MS - 1, false));
        assertTrue(timing.due(1_000 + UploadTiming.HOLD_MS, false));
    }

    @Test
    void theHoldRunsFromTheFirstChange() {
        timing.changed(1_000);
        timing.changed(20_000);
        assertTrue(timing.due(1_000 + UploadTiming.HOLD_MS, false));
    }

    @Test
    void aPlayerSaveOrAnUrgentChangeEndsTheWait() {
        timing.changed(1_000);
        assertTrue(timing.due(1_001, true));
        timing.sendNow();
        assertTrue(timing.due(1_001, false));
    }

    @Test
    void eachPlayerSaveIsAnsweredOnce() {
        assertFalse(timing.takeSaved());
        timing.playerSaved();
        assertTrue(timing.takeSaved());
        assertFalse(timing.takeSaved());
    }

    @Test
    void aFreshChangeWaitsAgainAfterASend() {
        timing.changed(1_000);
        timing.sendNow();
        timing.sent();
        timing.changed(50_000);
        assertFalse(timing.due(50_001, false));
    }

    @Test
    void aFailedSendWaitsBeforeTheNextTry() {
        timing.changed(1_000);
        timing.sent();
        timing.retryLater(40_000);
        assertFalse(timing.due(40_001, false));
        assertTrue(timing.due(40_000 + UploadTiming.HOLD_MS, false));
    }

    @Test
    void aChangeBehindAnUploadOnItsWayFollowsSoon() {
        timing.changed(40_000);
        timing.soon(40_000);
        assertFalse(timing.due(40_000, false));
        assertTrue(timing.due(40_000 + UploadTiming.SOON_MS, false));
    }

    @Test
    void startingOverDropsTheUrgency() {
        timing.sendNow();
        timing.startOver(40_000);
        assertFalse(timing.due(40_001, false));
        assertTrue(timing.due(40_000 + UploadTiming.HOLD_MS, false));
    }

    @Test
    void aClockSetBackDoesNotStrandChanges() {
        timing.changed(1_000_000);
        assertTrue(timing.due(5, false));
    }
}
