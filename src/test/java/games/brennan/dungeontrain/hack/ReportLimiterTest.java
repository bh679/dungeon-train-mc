package games.brennan.dungeontrain.hack;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The hack-report limits: a flood from one player is bounded, others are not blocked by it. */
class ReportLimiterTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    @Test
    void floodFromOnePlayerIsBoundedPerMinute() {
        ReportLimiter limiter = new ReportLimiter(3, 10, 30);
        int taken = 0;
        for (int i = 0; i < 10_000; i++) {
            if (limiter.tryAcquire(A, 1_000L + i)) taken++;
        }
        assertEquals(3, taken);
    }

    @Test
    void windowFreesUpAfterAMinute() {
        ReportLimiter limiter = new ReportLimiter(3, 10, 30);
        for (int i = 0; i < 3; i++) assertTrue(limiter.tryAcquire(A, 0L));
        assertFalse(limiter.tryAcquire(A, ReportLimiter.MINUTE_MS - 1));
        assertTrue(limiter.tryAcquire(A, ReportLimiter.MINUTE_MS + 1));
    }

    @Test
    void hourlyCapHoldsAcrossMinutes() {
        ReportLimiter limiter = new ReportLimiter(3, 10, 30);
        int taken = 0;
        for (long t = 0; t < ReportLimiter.HOUR_MS - 1; t += 1_000L) {
            if (limiter.tryAcquire(A, t)) taken++;
        }
        assertEquals(10, taken);
    }

    @Test
    void onePlayersFloodDoesNotBlockAnother() {
        ReportLimiter limiter = new ReportLimiter(3, 10, 30);
        for (int i = 0; i < 100; i++) limiter.tryAcquire(A, 5L);
        assertTrue(limiter.tryAcquire(B, 5L));
    }

    @Test
    void globalCapBoundsManyPlayers() {
        ReportLimiter limiter = new ReportLimiter(3, 10, 30);
        int taken = 0;
        for (int i = 0; i < 500; i++) {
            if (limiter.tryAcquire(UUID.randomUUID(), 10L)) taken++;
        }
        assertEquals(30, taken);
    }

    @Test
    void tenFloodingAccountsLeaveRoomForOthers() {
        ReportLimiter limiter = HackReports.LIMITER; // the shipped limits
        long t = Long.MAX_VALUE / 2; // far from any real clock reading another test may have used
        for (int a = 0; a < 10; a++) {
            UUID flooder = UUID.randomUUID();
            for (int i = 0; i < 100; i++) limiter.tryAcquire(flooder, t);
        }
        assertTrue(limiter.tryAcquire(UUID.randomUUID(), t + 1),
            "ten accounts at their own limit must not block another player");
    }

    @Test
    void idlePlayersAreForgotten() {
        ReportLimiter limiter = new ReportLimiter(3, 10, 1_000);
        for (int i = 0; i < 200; i++) limiter.tryAcquire(UUID.randomUUID(), 0L);
        limiter.tryAcquire(A, ReportLimiter.HOUR_MS + 1);
        assertEquals(1, limiter.trackedPlayers());
        assertFalse(limiter.tryAcquire(null, 0L));
    }
}
