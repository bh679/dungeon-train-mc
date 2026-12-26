package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.client.PunchyShieldJoltGuard.NO_JOLT;
import static games.brennan.dungeontrain.client.PunchyShieldJoltGuard.isStale;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic coverage for {@link PunchyShieldJoltGuard}. */
final class PunchyShieldJoltGuardTest {

    @Test
    @DisplayName("a hit saved ahead of the world clock is stale")
    void aheadOfClockIsStale() {
        assertTrue(isStale(238L, 168L));
        assertTrue(isStale(200_000L, 0L));
        assertTrue(isStale(101L, 100L));
    }

    @Test
    @DisplayName("a hit at or before the clock is left to play")
    void atOrBeforeClockIsKept() {
        assertFalse(isStale(100L, 100L));
        assertFalse(isStale(100L, 103L));
        assertFalse(isStale(100L, 1_000_000L));
    }

    @Test
    @DisplayName("no jolt running is never stale")
    void noJoltIsKept() {
        assertFalse(isStale(NO_JOLT, 0L));
        assertFalse(isStale(NO_JOLT, 500L));
    }
}
