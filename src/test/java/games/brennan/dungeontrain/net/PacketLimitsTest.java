package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.hack.ReportLimiter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PacketLimitsTest {

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final long SECOND = 1_000L;
    private static final long MINUTE = 60 * SECOND;
    private static final long HOUR = 60 * MINUTE;

    /** Tries every {@code gapMs} for {@code spanMs}; how many were let through. */
    private static int passed(ReportLimiter limiter, UUID player, long gapMs, long spanMs) {
        int n = 0;
        for (long t = 0; t < spanMs; t += gapMs) if (limiter.tryAcquire(player, t)) n++;
        return n;
    }

    @ParameterizedTest
    @EnumSource(PacketLimits.class)
    void aFloodStopsAndNobodyElseIsHeldUp(PacketLimits kind) {
        ReportLimiter limiter = kind.newLimiter();
        int through = passed(limiter, A, 1, SECOND);
        assertTrue(through >= 4 && through <= 30, kind + " let " + through + " through in a second");
        assertTrue(limiter.tryAcquire(B, SECOND), kind + ": one player's flood must not stop another");
        assertFalse(limiter.tryAcquire(A, SECOND));
        assertTrue(limiter.tryAcquire(A, SECOND + MINUTE + 1), kind + " must let the player in again a minute on");
    }

    @Test
    void anHourOfHeavyPlayNeverMeetsALimit() {
        assertEquals(12, passed(PacketLimits.BUG_LOGS.newLimiter(), A, 5 * MINUTE, HOUR), "a bug every 5 minutes");
        assertEquals(60, passed(PacketLimits.RIDE_GALLERY.newLimiter(), A, MINUTE, HOUR), "a death every minute");
        assertEquals(9, passed(PacketLimits.MOD_RECOMMEND.newLimiter(), A, 6 * SECOND, 54 * SECOND), "nine mods in a row");
        assertEquals(360, passed(PacketLimits.BOOK_READ.newLimiter(), A, 10 * SECOND, HOUR), "a book every 10 seconds");
        assertEquals(360, passed(PacketLimits.BOOK_ACTION.newLimiter(), A, 10 * SECOND, HOUR), "a vote on each of them");
    }

    @Test
    void jpegsAreToldFromOtherBytes() {
        assertTrue(JpegBytes.isJpeg(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}));
        assertFalse(JpegBytes.isJpeg(new byte[] {(byte) 0x89, 'P', 'N', 'G'}));
        assertFalse(JpegBytes.isJpeg(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}));
        assertFalse(JpegBytes.isJpeg(new byte[0]));
        assertFalse(JpegBytes.isJpeg(null));
    }
}
