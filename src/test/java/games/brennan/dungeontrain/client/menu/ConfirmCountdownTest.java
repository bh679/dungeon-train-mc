package games.brennan.dungeontrain.client.menu;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfirmCountdownTest {

    private static final long T0 = 50_000L;

    private static void press(ConfirmCountdown c, int times, long nowMs) {
        for (int i = 0; i < times; i++) assertFalse(c.press(nowMs), "a press during the wait confirmed");
    }

    @Test
    void waitsTenSecondsThenConfirmsOnAPress() {
        ConfirmCountdown c = new ConfirmCountdown(T0, 10_000L);
        assertEquals(10, c.secondsLeft(T0));
        assertEquals(1, c.secondsLeft(T0 + 9_999));
        assertFalse(c.press(T0 + 9_999));
        assertEquals(0, c.secondsLeft(T0 + 10_000));
        assertTrue(c.press(T0 + 10_000));
    }

    @Test
    void theWaitIsTheScreensToSet() {
        ConfirmCountdown c = new ConfirmCountdown(T0, 3_000L);
        assertEquals(3, c.secondsLeft(T0));
        assertFalse(c.press(T0 + 2_999));
        assertTrue(c.press(T0 + 3_000));
    }

    @Test
    void noWaitConfirmsOnTheFirstPress() {
        ConfirmCountdown c = new ConfirmCountdown(T0, 0L);
        assertEquals(0, c.secondsLeft(T0));
        assertTrue(c.press(T0));
    }

    @Test
    void fivePressesAlsoShortenAThreeSecondWait() {
        ConfirmCountdown c = new ConfirmCountdown(T0, 3_000L);
        press(c, 5, T0 + 500);
        assertFalse(c.isReady(T0 + 1_499));
        assertTrue(c.isReady(T0 + 1_500));
    }

    @Test
    void fourPressesChangeNothing() {
        ConfirmCountdown c = new ConfirmCountdown(T0, 10_000L);
        press(c, 4, T0);
        assertEquals(10, c.secondsLeft(T0));
    }

    @Test
    void fifthPressCutsTheWaitToOneSecond() {
        ConfirmCountdown c = new ConfirmCountdown(T0, 10_000L);
        press(c, 5, T0 + 2_000);
        assertEquals(1, c.secondsLeft(T0 + 2_000));
        assertFalse(c.isReady(T0 + 2_999));
        assertTrue(c.press(T0 + 3_000));
    }

    @Test
    void furtherPressesNeitherConfirmNorExtend() {
        ConfirmCountdown c = new ConfirmCountdown(T0, 10_000L);
        press(c, 5, T0);
        press(c, 20, T0 + 900);
        assertTrue(c.isReady(T0 + 1_000));
    }

    @Test
    void aLateFifthPressNeverAddsTime() {
        ConfirmCountdown c = new ConfirmCountdown(T0, 10_000L);
        press(c, 5, T0 + 9_500);
        assertTrue(c.isReady(T0 + 10_000));
    }
}
