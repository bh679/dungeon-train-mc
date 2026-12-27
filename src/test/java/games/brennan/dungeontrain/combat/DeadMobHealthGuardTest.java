package games.brennan.dungeontrain.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeadMobHealthGuardTest {

    @Test
    void deadMobCannotBeHealedBackToLife() {
        assertTrue(DeadMobHealthGuard.refuses(false, true, 5.0F));
        assertTrue(DeadMobHealthGuard.refuses(false, true, 0.01F));
    }

    @Test
    void deadMobMayStillBeSetToZeroOrBelow() {
        assertFalse(DeadMobHealthGuard.refuses(false, true, 0.0F));
        assertFalse(DeadMobHealthGuard.refuses(false, true, -1.0F));
    }

    @Test
    void livingMobHealsAsNormal() {
        assertFalse(DeadMobHealthGuard.refuses(false, false, 5.0F));
    }

    @Test
    void playersAreNeverBlocked() {
        assertFalse(DeadMobHealthGuard.refuses(true, true, 20.0F));
        assertFalse(DeadMobHealthGuard.refuses(true, false, 20.0F));
    }
}
