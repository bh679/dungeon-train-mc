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
    void steppingOffWaitsLongerTheLongerTheRun() {
        long minute = 60L;
        long hour = 60L * minute;
        assertEquals(0L, ConfirmCountdown.stepOffWaitMs(true, 0L));
        assertEquals(0L, ConfirmCountdown.stepOffWaitMs(true, 15L * minute - 1L));
        assertEquals(3_000L, ConfirmCountdown.stepOffWaitMs(true, 15L * minute));
        assertEquals(3_000L, ConfirmCountdown.stepOffWaitMs(true, hour - 1L));
        assertEquals(5_000L, ConfirmCountdown.stepOffWaitMs(true, hour));
        assertEquals(5_000L, ConfirmCountdown.stepOffWaitMs(true, 10L * hour - 1L));
        assertEquals(10_000L, ConfirmCountdown.stepOffWaitMs(true, 10L * hour));
    }

    @Test
    void anUnknownRunLengthStillWaits() {
        assertEquals(3_000L, ConfirmCountdown.stepOffWaitMs(true, -1L));
    }

    @Test
    void countdownsOffNeverWaits() {
        for (long aliveSec : new long[] {-1L, 0L, 3_600L, 360_000L}) {
            assertEquals(0L, ConfirmCountdown.stepOffWaitMs(false, aliveSec));
        }
    }

    @Test
    void hadWaitRemembersHowTheScreenOpened() {
        ConfirmCountdown c = new ConfirmCountdown(T0, 3_000L);
        assertTrue(c.isReady(T0 + 3_000));
        assertTrue(c.hadWait());
        assertFalse(new ConfirmCountdown(T0, 0L).hadWait());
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

    @Test
    void leavingTheTributeRoomWaitsByWhatIsLostNextToWhatIsKept() {
        long[][] lostAndWait = {
            {0, 0}, {5_000, 0}, {5_001, 3_000}, {15_000, 3_000}, {15_001, 5_000}, {30_000, 5_000}, {30_001, 7_000},
            {100_000, 7_000}, {100_001, 10_000}, {499_999, 10_000}, {500_000, 20_000}, {90_000_000, 20_000}};
        for (long[] row : lostAndWait) {
            assertEquals(row[1], ConfirmCountdown.tributeLeaveWaitMs(true, row[0], 100_000), "lost " + row[0]);
        }
    }

    @Test
    void withNothingKeptOnlyATrifleSkipsTheWait() {
        assertEquals(0, ConfirmCountdown.tributeLeaveWaitMs(true, 15, 0));
        assertEquals(7_000, ConfirmCountdown.tributeLeaveWaitMs(true, 16, 0));
        assertEquals(20_000, ConfirmCountdown.tributeLeaveWaitMs(true, 8_000, 0));
    }

    @Test
    void losingUnderAHundredEmeraldsNeverWaitsPastSevenSeconds() {
        assertEquals(7_000, ConfirmCountdown.tributeLeaveWaitMs(true, 1_599, 1));
        assertEquals(7_000, ConfirmCountdown.tributeLeaveWaitMs(true, 1_599, 1_000));
        assertEquals(10_000, ConfirmCountdown.tributeLeaveWaitMs(true, 1_600, 1));
        assertEquals(10_000, ConfirmCountdown.tributeLeaveWaitMs(true, 1_600, 1_000));
        assertEquals(3_000, ConfirmCountdown.tributeLeaveWaitMs(true, 100, 1_000), "a shorter wait stays");
    }

    @Test
    void losingUnderFiveHundredEmeraldsNeverWaitsPastTenSeconds() {
        assertEquals(10_000, ConfirmCountdown.tributeLeaveWaitMs(true, 7_999, 0));
        assertEquals(10_000, ConfirmCountdown.tributeLeaveWaitMs(true, 7_999, 1));
        assertEquals(20_000, ConfirmCountdown.tributeLeaveWaitMs(true, 8_000, 1));
        assertEquals(7_000, ConfirmCountdown.tributeLeaveWaitMs(true, 7_999, 8_000), "a shorter wait stays");
    }

    @Test
    void turnedOffLosingItemsNeverWaits() {
        assertEquals(0, ConfirmCountdown.tributeLeaveWaitMs(false, 900_000, 1));
        assertEquals(0, ConfirmCountdown.newRunWaitMs(false));
        assertEquals(10_000, ConfirmCountdown.newRunWaitMs(true));
    }
}
