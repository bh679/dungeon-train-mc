package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.TributeChestHelpButton.ReadTimer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TributeChestHelpButtonTest {

    @Test
    void brushingPastDoesNotCount() {
        ReadTimer timer = new ReadTimer(false);
        assertFalse(timer.update(true, 0));
        assertFalse(timer.update(true, 900));
        assertFalse(timer.update(false, 950));
        // A second short look starts over.
        assertFalse(timer.update(true, 1000));
        assertFalse(timer.update(true, 1900));
        assertFalse(timer.update(false, 1950));
        assertFalse(timer.showsRead());
    }

    @Test
    void aSecondCountsOnceAndTheColourWaitsForTheTipToGo() {
        ReadTimer timer = new ReadTimer(false);
        assertFalse(timer.update(true, 0));
        assertTrue(timer.update(true, ReadTimer.READ_MILLIS));
        assertFalse(timer.update(true, 5000));
        assertFalse(timer.showsRead());
        assertFalse(timer.update(false, 5100));
        assertTrue(timer.showsRead());
    }

    @Test
    void onceReadItStaysRead() {
        ReadTimer timer = new ReadTimer(true);
        assertTrue(timer.showsRead());
        assertFalse(timer.update(true, 0));
        assertFalse(timer.update(true, 5000));
        assertTrue(timer.showsRead());
    }
}
