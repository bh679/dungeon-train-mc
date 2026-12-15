package games.brennan.dungeontrain.nap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where a bed puts the nap: its carriage's place, never the player's inside a dimensional carriage. */
final class NapTrainSpotTest {

    private static final double PLAYER_X = 9_999.0;
    private static final Integer LAST_SEEN = 7;

    @Test
    @DisplayName("a bed in a dimensional carriage naps at that carriage's X and number")
    void room() {
        NapTrainSpot spot = NapTrainSpot.inRoom(42, 1_250.0);
        assertTrue(spot.onTrain());
        assertEquals(1_250.0, spot.xOr(PLAYER_X));
        assertEquals(42, spot.carriageOr(LAST_SEEN));
        assertEquals(42, spot.carriageOr(null), "the player's own number is unknown in there");
    }

    @Test
    @DisplayName("carriage numbers of 0 and below are numbers too")
    void roomBehindSpawn() {
        assertEquals(0, NapTrainSpot.inRoom(0, 1.0).carriageOr(LAST_SEEN));
        assertEquals(-105, NapTrainSpot.inRoom(-105, 1.0).carriageOr(LAST_SEEN));
    }

    @Test
    @DisplayName("an ordinary carriage bed keeps the player's carriage number")
    void carriage() {
        NapTrainSpot spot = NapTrainSpot.inCarriage(310.5);
        assertTrue(spot.onTrain());
        assertEquals(310.5, spot.xOr(PLAYER_X));
        assertEquals(LAST_SEEN, spot.carriageOr(LAST_SEEN));
    }

    @Test
    @DisplayName("no room there is off the train, and an unknown X falls back to the player's")
    void neither() {
        assertFalse(NapTrainSpot.inRoom(null, 5.0).onTrain());
        assertEquals(PLAYER_X, NapTrainSpot.OFF_TRAIN.xOr(PLAYER_X));
        assertEquals(PLAYER_X, NapTrainSpot.inRoom(3, Double.NaN).xOr(PLAYER_X));
    }
}
