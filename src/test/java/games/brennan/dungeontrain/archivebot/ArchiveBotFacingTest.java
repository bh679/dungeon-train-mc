package games.brennan.dungeontrain.archivebot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveBotFacingTest {

    private static final float TOL = ArchiveBotFacing.OPEN_TOLERANCE_DEGREES;

    @Test
    void yawZeroFacesSouth() {
        assertEquals(0f, ArchiveBotFacing.yawTo(0, 1), 1e-3);
        assertEquals(90f, Math.abs(ArchiveBotFacing.yawTo(-1, 0)), 1e-3);
    }

    @Test
    void facingWithinToleranceOpens() {
        assertTrue(ArchiveBotFacing.facing(0f, 0, 3, TOL));
        assertTrue(ArchiveBotFacing.facing(10f, 0, 3, TOL));
        assertFalse(ArchiveBotFacing.facing(30f, 0, 3, TOL));
    }

    @Test
    void backTurnedIsNotFacing() {
        assertFalse(ArchiveBotFacing.facing(180f, 0, 3, TOL));
    }

    @Test
    void wrapsAroundMinus180() {
        float yaw = ArchiveBotFacing.yawTo(0, -3);
        assertTrue(ArchiveBotFacing.facing(yaw + 360f - 5f, 0, -3, TOL));
    }

    @Test
    void standingOnTheBotCountsAsFacing() {
        assertTrue(ArchiveBotFacing.facing(123f, 0, 0, TOL));
    }
}
