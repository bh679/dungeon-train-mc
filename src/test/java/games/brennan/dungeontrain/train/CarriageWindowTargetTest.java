package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.config.DungeonTrainConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Unit tests for {@link CarriageWindowTarget}: how many carriages an auto-sized window holds. */
final class CarriageWindowTargetTest {

    private static final int LENGTH = CarriageDims.DEFAULT_LENGTH;

    @ParameterizedTest(name = "player {0}, server {1} -> {2} carriages")
    @CsvSource({
        "32, 8, 28",
        "32, 10, 35",
        "6, 10, 21",
        "12, 12, 42",
    })
    void smallerDistanceWins(int requested, int server, int expected) {
        assertEquals(expected, CarriageWindowTarget.forPlayer(requested, server, LENGTH));
    }

    @Test
    @DisplayName("single player: equal distances give the same window as before the cap")
    void equalDistancesUnchanged() {
        for (int chunks = 2; chunks <= 32; chunks++) {
            int before = Math.max(DungeonTrainConfig.MIN_CARRIAGES_AUTO_FLOOR,
                Math.min(DungeonTrainConfig.MAX_CARRIAGES, chunks * 32 / LENGTH));
            assertEquals(before, CarriageWindowTarget.forPlayer(chunks, chunks, LENGTH), "chunks=" + chunks);
        }
    }

    @Test
    @DisplayName("an unknown distance falls back to the other one, then to 10 chunks")
    void fallbacks() {
        assertEquals(28, CarriageWindowTarget.forPlayer(0, 8, LENGTH));
        assertEquals(28, CarriageWindowTarget.forPlayer(8, 0, LENGTH));
        assertEquals(35, CarriageWindowTarget.forPlayer(0, 0, LENGTH));
        assertEquals(35, CarriageWindowTarget.forBootstrap(0, LENGTH));
    }

    @Test
    @DisplayName("the player window stays between the floor and the ceiling")
    void playerLimits() {
        assertEquals(DungeonTrainConfig.MIN_CARRIAGES_AUTO_FLOOR,
            CarriageWindowTarget.forPlayer(2, 32, CarriageDims.MAX_LENGTH));
        assertEquals(DungeonTrainConfig.MAX_CARRIAGES, CarriageWindowTarget.forPlayer(32, 32, LENGTH));
    }

    @Test
    @DisplayName("the world-load window has the floor but no ceiling")
    void bootstrapLimits() {
        assertEquals(DungeonTrainConfig.MIN_CARRIAGES_AUTO_FLOOR,
            CarriageWindowTarget.forBootstrap(2, CarriageDims.MAX_LENGTH));
        assertEquals(113, CarriageWindowTarget.forBootstrap(32, LENGTH));
    }
}
