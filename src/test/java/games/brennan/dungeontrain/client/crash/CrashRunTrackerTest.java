package games.brennan.dungeontrain.client.crash;

import games.brennan.dungeontrain.data.CrashRunState.RunState;
import games.brennan.dungeontrain.data.CrashRunState.Status;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A clean exit from a world forgets the run; the disconnect vanilla's emergency save makes while
 * crashing does not, and neither does one with no world open.
 */
class CrashRunTrackerTest {

    private static final RunState RUN = new RunState("Dungeon Train 1", "My Run", 1_000L, Status.ACTIVE);

    @Test
    void aCleanExitClearsTheRecord() {
        assertTrue(CrashRunTracker.shouldClearOnExit(true, false));
    }

    @Test
    void aCrashKeepsTheRecord() {
        assertFalse(CrashRunTracker.shouldClearOnExit(true, true));
    }

    /** Vanilla disconnects before opening a world: that is how Salvage used to lose its own record. */
    @Test
    void anExitWithNoWorldOpenKeepsTheRecord() {
        assertFalse(CrashRunTracker.shouldClearOnExit(false, false));
        assertFalse(CrashRunTracker.shouldClearOnExit(false, true));
    }

    @Test
    void theWorldBeingSalvagedIsRecognised() {
        assertTrue(CrashRunTracker.isSalvageJoin(Optional.of(RUN.salvaging()), RUN.levelId()));
    }

    @Test
    void anyOtherJoinIsAnOrdinaryRun() {
        assertFalse(CrashRunTracker.isSalvageJoin(Optional.empty(), RUN.levelId()));
        assertFalse(CrashRunTracker.isSalvageJoin(Optional.of(RUN), RUN.levelId()), "not asked to salvage it");
        assertFalse(CrashRunTracker.isSalvageJoin(Optional.of(RUN.salvaging()), "Dungeon Train 2"), "another world");
    }
}
