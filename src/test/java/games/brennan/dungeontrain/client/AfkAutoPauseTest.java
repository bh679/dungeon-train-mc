package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.client.AfkAutoPause.IDLE_PAUSE_MS;
import static games.brennan.dungeontrain.client.AfkAutoPause.IDLE_PAUSE_SCREEN_MS;
import static games.brennan.dungeontrain.client.AfkAutoPause.lookMoved;
import static games.brennan.dungeontrain.client.AfkAutoPause.shouldPause;
import static games.brennan.dungeontrain.client.AfkAutoPause.thresholdMs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic coverage for {@link AfkAutoPause}. */
final class AfkAutoPauseTest {

    private static final long SECOND = 1_000L;

    /** In the world, no screen, setting on, nothing suppressing it. */
    private static boolean inWorld(long idleMs) {
        return shouldPause(idleMs, false, false, false, true, false, false);
    }

    /** A book, chest, inventory or photo open. */
    private static boolean onScreen(long idleMs) {
        return shouldPause(idleMs, true, false, false, true, false, false);
    }

    @Test
    @DisplayName("thresholds are 2 minutes in the world and 5 minutes on a screen")
    void thresholds() {
        assertEquals(120 * SECOND, IDLE_PAUSE_MS);
        assertEquals(300 * SECOND, IDLE_PAUSE_SCREEN_MS);
        assertEquals(IDLE_PAUSE_MS, thresholdMs(false));
        assertEquals(IDLE_PAUSE_SCREEN_MS, thresholdMs(true));
    }

    @Test
    @DisplayName("in the world: no pause before 2 minutes idle, pause at 2 minutes")
    void inWorldWaitsTwoMinutes() {
        assertFalse(inWorld(30 * SECOND));
        assertFalse(inWorld(119 * SECOND));
        assertTrue(inWorld(120 * SECOND));
        assertTrue(inWorld(600 * SECOND));
    }

    @Test
    @DisplayName("on a screen: no pause before 5 minutes idle, pause at 5 minutes")
    void onScreenWaitsFiveMinutes() {
        assertFalse(onScreen(120 * SECOND));
        assertFalse(onScreen(299 * SECOND));
        assertTrue(onScreen(300 * SECOND));
    }

    @Test
    @DisplayName("once per idle spell")
    void oncePerSpell() {
        assertFalse(shouldPause(600 * SECOND, false, false, true, true, false, false));
        assertFalse(shouldPause(600 * SECOND, true, false, true, true, false, false));
    }

    @Test
    @DisplayName("never over the pause menu or its settings")
    void notOverPauseMenu() {
        assertFalse(shouldPause(600 * SECOND, true, true, false, true, false, false));
    }

    @Test
    @DisplayName("disabled, Free Play, or VR suppresses the pause")
    void suppressed() {
        assertFalse(shouldPause(600 * SECOND, false, false, false, false, false, false));
        assertFalse(shouldPause(600 * SECOND, false, false, false, true, true, false));
        assertFalse(shouldPause(600 * SECOND, false, false, false, true, false, true));
    }

    @Test
    @DisplayName("camera turns past half a degree count as the mouse, on the shortest arc")
    void lookMovement() {
        assertFalse(lookMoved(Float.NaN, Float.NaN, 10f, 0f));
        assertFalse(lookMoved(10f, 0f, 10.4f, 0.4f));
        assertTrue(lookMoved(10f, 0f, 11f, 0f));
        assertTrue(lookMoved(10f, 0f, 10f, -1f));
        assertFalse(lookMoved(359.8f, 0f, 0.1f, 0f));
        assertTrue(lookMoved(359f, 0f, 1f, 0f));
    }

    @Test
    @DisplayName("ranked single player: the pause comes even with the setting off")
    void forcedIgnoresSetting() {
        assertTrue(shouldPause(120 * SECOND, false, false, false, false, false, false, true));
        assertFalse(shouldPause(120 * SECOND, false, false, false, false, false, false, false),
            "multiplayer still obeys the setting");
        assertFalse(shouldPause(119 * SECOND, false, false, false, false, false, false, true),
            "the threshold is unchanged");
        assertFalse(shouldPause(300 * SECOND, false, false, false, true, true, false, true), "never in Free Play");
        assertFalse(shouldPause(300 * SECOND, false, false, false, true, false, true, true), "never in VR");
        assertFalse(shouldPause(300 * SECOND, false, false, true, true, false, false, true), "once per spell");
        assertTrue(AfkAutoPause.isForced(true, false));
        assertFalse(AfkAutoPause.isForced(true, true));
        assertFalse(AfkAutoPause.isForced(false, false));
        assertTrue(AfkAutoPause.worldPauses(true, false), "the player's own world, not shared");
        assertFalse(AfkAutoPause.worldPauses(true, true), "open to LAN: it runs behind every menu");
        assertFalse(AfkAutoPause.worldPauses(false, false), "a remote server");
    }

    @Test
    @DisplayName("focus loss pauses only where forced, only with vanilla's focus pause off, once")
    void focusLoss() {
        assertTrue(AfkAutoPause.shouldPauseOnFocusLoss(true, false, false, false, false, false));
        assertFalse(AfkAutoPause.shouldPauseOnFocusLoss(false, false, false, false, false, false), "not forced");
        assertFalse(AfkAutoPause.shouldPauseOnFocusLoss(true, true, false, false, false, false), "window focused");
        assertFalse(AfkAutoPause.shouldPauseOnFocusLoss(true, false, true, false, false, false), "vanilla pauses itself");
        assertFalse(AfkAutoPause.shouldPauseOnFocusLoss(true, false, false, true, false, false), "already paused");
        assertFalse(AfkAutoPause.shouldPauseOnFocusLoss(true, false, false, false, true, false), "once per spell");
        assertFalse(AfkAutoPause.shouldPauseOnFocusLoss(true, false, false, false, false, true), "VR");
    }
}
