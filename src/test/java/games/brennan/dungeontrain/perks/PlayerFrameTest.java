package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.perks.PlayerFrame.Choice.OTHER;
import static games.brennan.dungeontrain.perks.PlayerFrame.Choice.TRACKING;
import static games.brennan.dungeontrain.perks.PlayerFrame.Choice.WORLD;
import static games.brennan.dungeontrain.perks.PlayerFrame.choose;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PlayerFrameTest {

    @Test
    void onTheDeckGoesOnTheTrain() {
        assertEquals(TRACKING, choose(true, true, false, false));
        assertEquals(TRACKING, choose(true, true, false, true), "track bed under the carriage doesn't matter");
    }

    @Test
    void onTheDeckSableLostStillGoesOnTheTrain() {
        // a teleport or respawn can drop Sable's tracking while the player stands on the carriage
        assertEquals(OTHER, choose(false, false, true, true));
        assertEquals(OTHER, choose(true, false, true, false), "stepped onto the next carriage");
    }

    @Test
    void offTheTrainGoesInTheWorld() {
        assertEquals(WORLD, choose(false, false, false, true));
        assertEquals(WORLD, choose(true, false, false, true), "just stepped off: Sable still holds them");
        assertEquals(WORLD, choose(false, false, false, false), "nothing anywhere: the world");
    }

    @Test
    void midAirBesideAMovingTrainKeepsSablesAnswer() {
        assertEquals(TRACKING, choose(true, false, false, false));
    }
}
