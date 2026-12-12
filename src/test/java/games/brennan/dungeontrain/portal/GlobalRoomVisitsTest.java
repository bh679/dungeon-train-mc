package games.brennan.dungeontrain.portal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link GlobalRoomVisits}: dimensional sub-variant visits carried across worlds. */
class GlobalRoomVisitsTest {

    private static final UUID PLAYER = UUID.fromString("12345678-1234-1234-1234-123456789abc");

    @TempDir
    Path dir;

    @BeforeEach
    void useTempDir() {
        GlobalRoomVisits.useDirectoryForTests(dir);
    }

    @AfterEach
    void reset() {
        GlobalRoomVisits.resetForTests();
    }

    @Test
    @DisplayName("merging keeps the larger count of each room, so a visit is never lost")
    void mergeOnlyGrows() {
        Map<String, Integer> merged = GlobalRoomVisits.mergeCounts(
            Map.of("cmra_lobby", 3, "cmra_hallway_basic", 1),
            Map.of("cmra_lobby", 1, "cmra_hallway_basic_warped", 2));
        assertEquals(Map.of("cmra_lobby", 3, "cmra_hallway_basic", 1, "cmra_hallway_basic_warped", 2), merged);
    }

    @Test
    @DisplayName("visits written in one world are read back in the next (new cache, same file)")
    void roundTripsThroughTheFile() {
        GlobalRoomVisits.merge(PLAYER, Map.of("cmra_lobby", 1));
        GlobalRoomVisits.flushAndClearAll();
        assertTrue(Files.isRegularFile(dir.resolve(PLAYER + ".room-visits.json")));
        assertEquals(Map.of("cmra_lobby", 1), GlobalRoomVisits.read(PLAYER));
    }

    @Test
    @DisplayName("a smaller count from a fresh world never lowers the banked one")
    void freshWorldDoesNotLower() {
        GlobalRoomVisits.merge(PLAYER, Map.of("cmra_lobby", 4));
        GlobalRoomVisits.merge(PLAYER, Map.of("cmra_lobby", 1));
        GlobalRoomVisits.flushAndClearAll();
        assertEquals(Map.of("cmra_lobby", 4), GlobalRoomVisits.read(PLAYER));
    }

    @Test
    @DisplayName("a broken file reads as no visits rather than failing")
    void brokenFileIsEmpty() throws Exception {
        Files.writeString(dir.resolve(PLAYER + ".room-visits.json"), "{ not json");
        assertEquals(Map.of(), GlobalRoomVisits.read(PLAYER));
    }

    @Test
    @DisplayName("delete forgets the banked visits")
    void deleteForgets() throws Exception {
        GlobalRoomVisits.merge(PLAYER, Map.of("cmra_lobby", 1));
        assertTrue(GlobalRoomVisits.deleteFor(PLAYER));
        assertFalse(Files.exists(dir.resolve(PLAYER + ".room-visits.json")));
        assertEquals(Map.of(), GlobalRoomVisits.read(PLAYER));
    }
}
