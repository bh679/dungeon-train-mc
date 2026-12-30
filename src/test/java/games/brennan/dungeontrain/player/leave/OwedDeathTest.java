package games.brennan.dungeontrain.player.leave;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwedDeathTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    @Test
    void aDeadPlayerHasPaid() {
        assertTrue(OwedDeath.paid(true, false));
    }

    @Test
    void damageThatLandedOnAPlayerWhoLivedHasPaid_aTotemTookIt() {
        assertTrue(OwedDeath.paid(true, true));
    }

    @Test
    void refusedDamageLeavesTheDeathOwed() {
        assertFalse(OwedDeath.paid(false, true));
    }

    @Test
    void anOwedDeathReadsAsWhatKilledTheBody() {
        OwedDeath.remember(PLAYER, "arrow");
        try {
            assertEquals("arrow", OwedDeath.realCause(PLAYER, OwedDeath.MSG_ID));
        } finally {
            OwedDeath.forget(PLAYER);
        }
    }

    @Test
    void anyOtherDeathKeepsItsOwnCause() {
        OwedDeath.remember(PLAYER, "arrow");
        try {
            assertEquals("fall", OwedDeath.realCause(PLAYER, "fall"));
        } finally {
            OwedDeath.forget(PLAYER);
        }
    }

    @Test
    void anOwedDeathWithNoKnownCauseKeepsItsOwnName() {
        OwedDeath.remember(PLAYER, "");
        assertEquals(OwedDeath.MSG_ID, OwedDeath.realCause(PLAYER, OwedDeath.MSG_ID));
    }
}
