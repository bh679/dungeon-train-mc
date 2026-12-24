package games.brennan.dungeontrain.client.crash;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A clean exit forgets the run; the disconnect vanilla's emergency save makes while crashing does not. */
class CrashRunTrackerTest {

    @Test
    void aCleanExitClearsTheRecord() {
        assertTrue(CrashRunTracker.shouldClearOnExit(false));
    }

    @Test
    void aCrashKeepsTheRecord() {
        assertFalse(CrashRunTracker.shouldClearOnExit(true));
    }

    @Test
    void onlyTheRecordedWorldIsTheCrashedRun() {
        var record = java.util.Optional.of(new games.brennan.dungeontrain.data.CrashRunState.RunState(
                "World 1", "World 1", 1L, games.brennan.dungeontrain.data.CrashRunState.Status.SALVAGING));
        org.junit.jupiter.api.Assertions.assertTrue(CrashRunTracker.isCrashedRun(record, "World 1"));
        org.junit.jupiter.api.Assertions.assertFalse(CrashRunTracker.isCrashedRun(record, "World 2"));
        org.junit.jupiter.api.Assertions.assertFalse(CrashRunTracker.isCrashedRun(java.util.Optional.empty(), "World 1"));
    }
}
