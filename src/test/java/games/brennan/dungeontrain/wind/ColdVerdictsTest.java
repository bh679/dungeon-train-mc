package games.brennan.dungeontrain.wind;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ColdVerdictsTest {

    private static final UUID A = new UUID(0L, 1L);
    private static final UUID B = new UUID(0L, 2L);
    private static final long BLOCK = 42L;
    private static final long NOW = 1000L;

    private final ColdVerdicts verdicts = new ColdVerdicts();
    private int scans;

    /** Asks with a scan that answers {@code truth}; {@link #scans} counts how often it really ran. */
    private boolean ask(UUID player, long block, long now, boolean truth) {
        return verdicts.get(player, block, now, () -> {
            scans++;
            return truth;
        });
    }

    @Test
    void sameBlockReusesTheAnswerUntilItExpires() {
        assertTrue(ask(A, BLOCK, NOW, true));
        for (long t = 1; t < ColdVerdicts.RECHECK_TICKS; t++) assertTrue(ask(A, BLOCK, NOW + t, false));
        assertEquals(1, scans);
        assertFalse(ask(A, BLOCK, NOW + ColdVerdicts.RECHECK_TICKS, false));
        assertEquals(2, scans);
    }

    @Test
    void reuseDoesNotExtendTheAnswer() {
        for (long t = 0; t < 20; t++) ask(A, BLOCK, NOW + t, true);
        assertEquals(20 / ColdVerdicts.RECHECK_TICKS, scans);
    }

    @Test
    void newBlockScansAtOnce() {
        assertTrue(ask(A, BLOCK, NOW, true));
        assertFalse(ask(A, BLOCK + 1, NOW + 1, false));
        assertEquals(2, scans);
    }

    @Test
    void clockGoingBackScansAtOnce() {
        assertTrue(ask(A, BLOCK, NOW, true));
        assertFalse(ask(A, BLOCK, 0L, false));
        assertEquals(2, scans);
    }

    @Test
    void playersAreKeptApart() {
        assertTrue(ask(A, BLOCK, NOW, true));
        assertFalse(ask(B, BLOCK, NOW, false));
        assertTrue(ask(A, BLOCK, NOW + 1, false));
        assertEquals(2, scans);
    }

    @Test
    void forgetDropsOnlyThatPlayer() {
        ask(A, BLOCK, NOW, true);
        ask(B, BLOCK, NOW, true);
        verdicts.forget(A);
        assertFalse(ask(A, BLOCK, NOW + 1, false));
        assertTrue(ask(B, BLOCK, NOW + 1, false));
    }

    @Test
    void clearDropsEveryone() {
        ask(A, BLOCK, NOW, true);
        ask(B, BLOCK, NOW, true);
        verdicts.clear();
        assertFalse(ask(A, BLOCK, NOW + 1, false));
        assertFalse(ask(B, BLOCK, NOW + 1, false));
    }
}
