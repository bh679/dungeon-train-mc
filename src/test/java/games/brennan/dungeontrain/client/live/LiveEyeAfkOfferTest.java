package games.brennan.dungeontrain.client.live;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.client.live.LiveEyeAfkOffer.REOFFER_MS;
import static games.brennan.dungeontrain.client.live.LiveEyeAfkOffer.isAway;
import static games.brennan.dungeontrain.client.live.LiveEyeAfkOffer.offerDue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveEyeAfkOfferTest {

    private static final long TWO_MIN = 120_000L;
    private static final long FIVE_MIN = 300_000L;

    @Test
    @DisplayName("2 minutes without input in the world is away, whatever time is left")
    void inWorld() {
        assertFalse(isAway(false, false, TWO_MIN - 1, false, false));
        assertTrue(isAway(false, false, TWO_MIN, false, false));
    }

    @Test
    @DisplayName("the pause menu is away once the time is spent, mouse moving or not")
    void pauseMenu() {
        assertFalse(isAway(false, false, 0, true, true));
        assertTrue(isAway(false, true, 0, true, true));
    }

    @Test
    @DisplayName("no time left is not away while playing")
    void spentButPlaying() {
        assertFalse(isAway(false, true, 0, false, false));
    }

    @Test
    @DisplayName("the auto-pause's menu is away at once: the 2 idle minutes were the wait")
    void autoPause() {
        assertTrue(isAway(false, false, TWO_MIN, true, true));
    }

    @Test
    @DisplayName("a book or chest open waits 5 minutes: reading is not being away")
    void otherScreen() {
        assertFalse(isAway(false, false, TWO_MIN, true, false));
        assertFalse(isAway(false, false, FIVE_MIN - 1, true, false));
        assertTrue(isAway(false, false, FIVE_MIN, true, false));
    }

    @Test
    @DisplayName("away lasts through input on the menu and ends on leaving it")
    void absenceEnds() {
        assertTrue(isAway(true, true, 0, true, true), "mouse moved on the menu");
        assertFalse(isAway(true, true, 0, false, false), "unpaused");
        assertTrue(isAway(true, true, TWO_MIN, true, false), "a screen opened by itself");
        assertFalse(isAway(true, true, 0, true, false), "input with no menu open");
    }

    @Test
    @DisplayName("offers once, then again every 10 seconds for the next viewer to join")
    void repeats() {
        assertTrue(offerDue(false, 0));
        assertFalse(offerDue(true, REOFFER_MS - 1));
        assertTrue(offerDue(true, REOFFER_MS));
    }
}
