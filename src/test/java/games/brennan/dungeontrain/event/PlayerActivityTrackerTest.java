package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.PlayerActivityTracker.Reason;
import games.brennan.dungeontrain.net.ClientInputPacket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rules behind "is this player actually playing, and are they getting anywhere?" — the two idle
 * clocks, what counts as a look change, the carriage-traversal measure, and which reasons stop
 * which counter. All pure statics over plain arguments, so no server or player is needed; the
 * wiring around them (event subscriptions, the paused set, the HUD packet) is exercised in-game.
 */
class PlayerActivityTrackerTest {

    private static final long LOOK = PlayerActivityTracker.LOOK_IDLE_TICKS;
    private static final long INPUT = PlayerActivityTracker.INPUT_IDLE_TICKS;
    private static final float EPS = 0.5f;

    private static Deque<long[]> history(long[]... samples) {
        Deque<long[]> deque = new ArrayDeque<>();
        for (long[] sample : samples) deque.addLast(sample);
        return deque;
    }

    // ------------------------------------------------------------- thresholds

    @Test
    @DisplayName("the mouse clock is 30 seconds and the input clock is 5 minutes")
    void thresholdsAreThirtySecondsAndFiveMinutes() {
        assertEquals(30L * 20L, LOOK);
        assertEquals(5L * 60L * 20L, INPUT);
        assertEquals(10L * 60L * 20L, PlayerActivityTracker.PROGRESS_WINDOW_TICKS);
        assertEquals(3, PlayerActivityTracker.MIN_CARRIAGES_PER_WINDOW);
    }

    @Test
    @DisplayName("just under a threshold is still active; exactly at it is idle")
    void thresholdBoundaries() {
        assertFalse(PlayerActivityTracker.isIdle(1_000L, 1_000L + LOOK - 1L, LOOK));
        assertTrue(PlayerActivityTracker.isIdle(1_000L, 1_000L + LOOK, LOOK));
        assertFalse(PlayerActivityTracker.isIdle(1_000L, 1_000L + INPUT - 1L, INPUT));
        assertTrue(PlayerActivityTracker.isIdle(1_000L, 1_000L + INPUT, INPUT));
    }

    @Test
    @DisplayName("activity stamped this tick is active")
    void sameTickIsActive() {
        assertFalse(PlayerActivityTracker.isIdle(5_000L, 5_000L, LOOK));
    }

    @Test
    @DisplayName("a player looking around for four minutes has still gone quiet on the input clock")
    void lookingAroundDoesNotFeedTheInputClock() {
        // The whole point of two clocks: at tick 5000 the mouse is fresh but no key has been
        // pressed since tick 0, so only the input rule can catch this player — at 6000.
        assertFalse(PlayerActivityTracker.isIdle(4_990L, 5_000L, LOOK));
        assertFalse(PlayerActivityTracker.isIdle(0L, 5_000L, INPUT));
        assertTrue(PlayerActivityTracker.isIdle(0L, 6_000L, INPUT));
    }

    // ----------------------------------------------------------- look changes

    @Test
    @DisplayName("mouse jitter below the epsilon is not a look change")
    void jitterIsNotALookChange() {
        assertFalse(PlayerActivityTracker.lookChanged(90.0f, 10.0f, 90.2f, 10.3f, EPS));
    }

    @Test
    @DisplayName("a yaw or pitch glance past the epsilon is a look change")
    void glanceIsALookChange() {
        assertTrue(PlayerActivityTracker.lookChanged(90.0f, 10.0f, 95.0f, 10.0f, EPS));
        assertTrue(PlayerActivityTracker.lookChanged(90.0f, 10.0f, 90.0f, 25.0f, EPS));
    }

    @Test
    @DisplayName("359 degrees to 1 degree reads as a 2-degree turn, not 358")
    void yawWrapIsShortestArc() {
        assertTrue(PlayerActivityTracker.lookChanged(359.0f, 0.0f, 1.0f, 0.0f, EPS));
        assertFalse(PlayerActivityTracker.lookChanged(359.0f, 0.0f, 1.0f, 0.0f, 5.0f));
    }

    @Test
    @DisplayName("an unchanged look is not activity")
    void unchangedLookIsNotActivity() {
        assertFalse(PlayerActivityTracker.lookChanged(-140.5f, -3.25f, -140.5f, -3.25f, EPS));
    }

    // ------------------------------------------------------ carriage progress

    @Test
    @DisplayName("carriages traversed is the span of the window, so three forward counts")
    void forwardTraversalCounts() {
        assertEquals(3, PlayerActivityTracker.carriageSpan(
            history(new long[] {0, 10}, new long[] {100, 11}, new long[] {200, 13})));
    }

    @Test
    @DisplayName("three carriages forward and back again is still three traversed")
    void backtrackingStillCounts() {
        assertEquals(3, PlayerActivityTracker.carriageSpan(
            history(new long[] {0, 10}, new long[] {100, 13}, new long[] {200, 10})));
    }

    @Test
    @DisplayName("standing in one carriage all window is no progress")
    void standingStillIsNoProgress() {
        assertEquals(0, PlayerActivityTracker.carriageSpan(
            history(new long[] {0, 42}, new long[] {6_000L, 42}, new long[] {12_000L, 42})));
    }

    @Test
    @DisplayName("negative carriage indices span correctly")
    void negativeIndicesSpan() {
        assertEquals(4, PlayerActivityTracker.carriageSpan(
            history(new long[] {0, -2}, new long[] {100, 2})));
    }

    @Test
    @DisplayName("an empty or absent window spans nothing")
    void emptyWindowSpansNothing() {
        assertEquals(0, PlayerActivityTracker.carriageSpan(history()));
        assertEquals(0, PlayerActivityTracker.carriageSpan(null));
    }

    @Test
    @DisplayName("a player who has never entered a dimensional carriage is judged on carriages alone")
    void noRoomPresenceIsNotProgress() {
        assertFalse(PlayerActivityTracker.roomPresenceInWindow(null, 50_000L));
    }

    @Test
    @DisplayName("standing inside a dimensional carriage is progress for the whole window after")
    void roomPresenceIsProgressWithinTheWindow() {
        long window = PlayerActivityTracker.PROGRESS_WINDOW_TICKS;
        assertTrue(PlayerActivityTracker.roomPresenceInWindow(1_000L, 1_000L));
        assertTrue(PlayerActivityTracker.roomPresenceInWindow(1_000L, 1_000L + window));
        assertFalse(PlayerActivityTracker.roomPresenceInWindow(1_000L, 1_000L + window + 1));
    }

    // ----------------------------------------------------------- the two tiers

    @Test
    @DisplayName("only TRACKING banks time on the train")
    void onlyTrackingBanksTrainTime() {
        assertTrue(PlayerActivityTracker.countsTrain(Reason.TRACKING));
        assertFalse(PlayerActivityTracker.countsTrain(Reason.NO_PROGRESS));
        assertFalse(PlayerActivityTracker.countsTrain(Reason.MOUSE_IDLE));
        assertFalse(PlayerActivityTracker.countsTrain(Reason.INPUT_IDLE));
        assertFalse(PlayerActivityTracker.countsTrain(Reason.PAUSED));
    }

    @Test
    @DisplayName("paused, mouse idle and input idle are AFK; not getting anywhere stops train time only")
    void afkReasonsBlockAdvancements() {
        assertTrue(PlayerActivityTracker.isAfk(Reason.PAUSED));
        assertTrue(PlayerActivityTracker.isAfk(Reason.MOUSE_IDLE));
        assertTrue(PlayerActivityTracker.isAfk(Reason.INPUT_IDLE));
        assertFalse(PlayerActivityTracker.isAfk(Reason.NO_PROGRESS));
        assertFalse(PlayerActivityTracker.isAfk(Reason.TRACKING));
        // Two tiers: the train clock still stops for it.
        assertFalse(PlayerActivityTracker.countsTrain(Reason.NO_PROGRESS));
    }

    // -------------------------------------------------------- off the train

    /** Boarded at tick 0, then nothing: the progress rule starts judging a window later. */
    private static UUID boardedThenWentQuiet() {
        UUID uuid = UUID.randomUUID();
        PlayerActivityTracker.recordCarriage(uuid, 5, 0L);
        return uuid;
    }

    @Test
    @DisplayName("an off-train player who is looking and pressing keys is NO_PROGRESS, not AFK")
    void offTrainButPresentIsNotAfk() {
        UUID uuid = boardedThenWentQuiet();
        long now = PlayerActivityTracker.PROGRESS_WINDOW_TICKS + 1_000L;
        PlayerActivityTracker.markLook(uuid, now - 100L);
        PlayerActivityTracker.markInput(uuid, now - 2_000L, "use item");
        assertEquals(Reason.NO_PROGRESS, PlayerActivityTracker.reason(uuid, now));
        assertFalse(PlayerActivityTracker.countsTrain(PlayerActivityTracker.reason(uuid, now)));
        assertFalse(PlayerActivityTracker.isAfk(uuid, now, 1_000_000L));
    }

    @Test
    @DisplayName("off the train with the mouse still for 30 s is MOUSE_IDLE: idle still outranks")
    void offTrainAndIdleIsStillAfk() {
        UUID uuid = boardedThenWentQuiet();
        long now = PlayerActivityTracker.PROGRESS_WINDOW_TICKS + 1_000L;
        PlayerActivityTracker.markLook(uuid, now - LOOK);
        PlayerActivityTracker.markInput(uuid, now - 2_000L, "use item");
        assertEquals(Reason.MOUSE_IDLE, PlayerActivityTracker.reason(uuid, now));
        assertTrue(PlayerActivityTracker.isAfk(uuid, now, 1_000_000L));
    }

    @Test
    @DisplayName("a photo or hand-earned advancement opens a fresh progress window and refreshes both clocks")
    void creditedProgressRestartsTheWindow() {
        UUID uuid = boardedThenWentQuiet();
        long window = PlayerActivityTracker.PROGRESS_WINDOW_TICKS;
        long shot = window + 5_000L;
        // Idle on both clocks and out of progress when the shot lands.
        PlayerActivityTracker.markLook(uuid, shot - LOOK);
        PlayerActivityTracker.markInput(uuid, shot - INPUT, "use item");
        assertEquals(Reason.MOUSE_IDLE, PlayerActivityTracker.reason(uuid, shot));

        PlayerActivityTracker.creditProgress(uuid, shot, "took a photo");
        assertEquals(Reason.TRACKING, PlayerActivityTracker.reason(uuid, shot));
        assertTrue(PlayerActivityTracker.hasCarriageProgress(uuid, shot + window));
        assertFalse(PlayerActivityTracker.hasCarriageProgress(uuid, shot + window + 1));
    }

    @Test
    @DisplayName("the HUD reads reasons by ordinal — the wire contract must not drift")
    void reasonOrdinalsMatchTheHudSwitch() {
        assertEquals(0, Reason.TRACKING.ordinal());
        assertEquals(1, Reason.PAUSED.ordinal());
        assertEquals(2, Reason.MOUSE_IDLE.ordinal());
        assertEquals(3, Reason.INPUT_IDLE.ordinal());
        assertEquals(4, Reason.NO_PROGRESS.ordinal());
    }

    @Test
    @DisplayName("a click on a pause screen counts as present for 10 s, then lapses")
    void menuPresenceWindow() {
        long window = PlayerActivityTracker.MENU_PRESENCE_MS;
        assertFalse(PlayerActivityTracker.menuPresent(null, 50_000L));
        assertTrue(PlayerActivityTracker.menuPresent(50_000L, 50_000L));
        assertTrue(PlayerActivityTracker.menuPresent(50_000L, 50_000L + window - 1));
        assertFalse(PlayerActivityTracker.menuPresent(50_000L, 50_000L + window));
    }

    @Test
    @DisplayName("screen input proves presence for 2 min on the pause menu, 5 min elsewhere, never unpaused")
    void menuPresenceCaps() {
        byte menu = ClientInputPacket.PAUSE_GAME_MENU;
        byte screen = ClientInputPacket.PAUSE_SCREEN;
        assertTrue(PlayerActivityTracker.countsAsMenuPresence(menu, 0));
        assertTrue(PlayerActivityTracker.countsAsMenuPresence(menu, 120_000));
        assertFalse(PlayerActivityTracker.countsAsMenuPresence(menu, 120_001));
        assertTrue(PlayerActivityTracker.countsAsMenuPresence(screen, 240_000));
        assertTrue(PlayerActivityTracker.countsAsMenuPresence(screen, 300_000));
        assertFalse(PlayerActivityTracker.countsAsMenuPresence(screen, 300_001));
        assertFalse(PlayerActivityTracker.countsAsMenuPresence(ClientInputPacket.PAUSE_NONE, 0));
        assertFalse(PlayerActivityTracker.countsAsMenuPresence(menu, -1));
    }

    @Test
    @DisplayName("a dimensional carriage is progress while inside and one window after, so it never auto-pauses for NO_PROGRESS")
    void roomPresenceIsProgress() {
        UUID uuid = UUID.randomUUID();
        long window = PlayerActivityTracker.PROGRESS_WINDOW_TICKS;
        PlayerActivityTracker.recordCarriage(uuid, 5, 0L);
        long inRoom = window + 8_000L;
        PlayerActivityTracker.recordPortalRoom(uuid, inRoom);
        assertTrue(PlayerActivityTracker.hasCarriageProgress(uuid, inRoom));
        assertTrue(PlayerActivityTracker.hasCarriageProgress(uuid, inRoom + window));
        assertFalse(PlayerActivityTracker.hasCarriageProgress(uuid, inRoom + window + 1));
    }

    @Test
    @DisplayName("building time stops for every AFK reason, but not for getting nowhere on the train")
    void buildingStopsOnlyWhenAway() {
        assertTrue(PlayerActivityTracker.countsBuilding(Reason.TRACKING));
        assertTrue(PlayerActivityTracker.countsBuilding(Reason.NO_PROGRESS));
        assertFalse(PlayerActivityTracker.countsBuilding(Reason.PAUSED));
        assertFalse(PlayerActivityTracker.countsBuilding(Reason.MOUSE_IDLE));
        assertFalse(PlayerActivityTracker.countsBuilding(Reason.INPUT_IDLE));
    }
}
