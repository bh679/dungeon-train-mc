package games.brennan.dungeontrain.client.menu;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The pause menu moves up only when Replay Mod's recording row would fall off the bottom. */
class PauseMenuReplayRowTest {

    @Test
    void staysPutWhenTheRowFits() {
        assertEquals(0, PauseMenuReplayRow.lift(40, 202, 240));
        assertEquals(0, PauseMenuReplayRow.lift(70, 256, 360));
    }

    @Test
    void movesUpByWhatIsMissing() {
        // Smallest window with the Perks row, then with My Builds as well.
        assertEquals(12, PauseMenuReplayRow.lift(40, 226, 240));
        assertEquals(36, PauseMenuReplayRow.lift(40, 250, 240));
    }

    @Test
    void neverPushesTheTitleOffTheTop() {
        assertEquals(36, PauseMenuReplayRow.lift(40, 274, 240));
        assertEquals(0, PauseMenuReplayRow.lift(2, 274, 240));
    }
}
