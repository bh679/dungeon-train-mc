package games.brennan.dungeontrain.cheat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Telling a world that never finished saving from one that did, by its own files. */
class UncleanWorldTest {

    @TempDir
    Path world;

    private Path data() {
        return world.resolve(UncleanWorld.DATA_DIR);
    }

    @Test
    void aWorldThatStopsProperlyIsNeverFlagged() {
        for (int i = 0; i < 3; i++) {
            assertNull(UncleanWorld.open(data(), 1));
            UncleanWorld.close(data());
        }
        assertFalse(UncleanWorld.wasReopened(world));
    }

    @Test
    void aWorldThatNeverStoppedIsFlaggedOnceReopened() {
        assertNull(UncleanWorld.open(data(), 1));
        assertFalse(UncleanWorld.wasReopened(world), "only just crashed: a crash rest from it is still a clean run");
        assertNotNull(UncleanWorld.open(data(), 2));
        assertTrue(UncleanWorld.wasReopened(world));
    }

    @Test
    void itStaysFlaggedAfterAProperStopAndKeepsTheFirstTime() {
        UncleanWorld.open(data(), 1);
        UncleanWorld.open(data(), 2);
        UncleanWorld.close(data());
        assertEquals(2, UncleanWorld.open(data(), 3).getLong("since"));
        assertEquals(2, UncleanWorld.open(data(), 4).getLong("since"), "quitting again doesn't start the list over");
    }

    @Test
    void theSalvageCardFlagsAWorldFromAnOlderVersion() {
        UncleanWorld.markUnfinished(world);
        assertNotNull(UncleanWorld.open(data(), 5));
    }

    @Test
    void aBrokenRecordStillCounts() throws Exception {
        Files.createDirectories(data());
        Files.writeString(data().resolve(UncleanWorld.RECORD), "not nbt");
        assertNotNull(UncleanWorld.open(data(), 6));
    }
}
