package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

class UpsideDownFallUpCreditTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final long WINDOW = UpsideDownFallUpCredit.FALL_WINDOW_TICKS;

    @AfterEach
    void reset() {
        UpsideDownFallUpCredit.clear();
    }

    @Test
    void fallSoonAfterPlacementCreditsThePlacer() {
        UpsideDownFallUpCredit.record(42L, PLAYER, 1000L);
        assertEquals(PLAYER, UpsideDownFallUpCredit.claim(42L, 1002L));
    }

    @Test
    void fallAtWindowEdgeCounts() {
        UpsideDownFallUpCredit.record(42L, PLAYER, 1000L);
        assertEquals(PLAYER, UpsideDownFallUpCredit.claim(42L, 1000L + WINDOW));
    }

    @Test
    void staleFallIsNotCredited() {
        UpsideDownFallUpCredit.record(42L, PLAYER, 1000L);
        assertNull(UpsideDownFallUpCredit.claim(42L, 1001L + WINDOW));
    }

    @Test
    void placementIsClaimedOnce() {
        UpsideDownFallUpCredit.record(42L, PLAYER, 1000L);
        UpsideDownFallUpCredit.claim(42L, 1002L);
        assertNull(UpsideDownFallUpCredit.claim(42L, 1003L));
    }

    @Test
    void unplacedBlockCreditsNobody() {
        assertNull(UpsideDownFallUpCredit.claim(7L, 1000L));
    }

    @Test
    void pendingPlacementIsSeenWithoutBeingForgotten() {
        UpsideDownFallUpCredit.record(42L, PLAYER, 1000L);
        assertTrue(UpsideDownFallUpCredit.isPending(42L, 1002L));
        assertEquals(PLAYER, UpsideDownFallUpCredit.claim(42L, 1002L));
    }

    @Test
    void stalePlacementIsNotPending() {
        UpsideDownFallUpCredit.record(42L, PLAYER, 1000L);
        assertFalse(UpsideDownFallUpCredit.isPending(42L, 1001L + WINDOW));
        assertFalse(UpsideDownFallUpCredit.isPending(7L, 1000L));
    }
}
