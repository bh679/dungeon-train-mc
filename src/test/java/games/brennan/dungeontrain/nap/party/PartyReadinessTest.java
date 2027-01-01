package games.brennan.dungeontrain.nap.party;

import games.brennan.dungeontrain.nap.party.PartyRow.State;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartyReadinessTest {

    @Test
    @DisplayName("in the air as the save goes ahead: saved if on the ground in the last 5 seconds")
    void lateJump() {
        assertTrue(PartyReadiness.savedAtTheEnd(State.IN_AIR, 10));
        assertTrue(PartyReadiness.savedAtTheEnd(State.IN_AIR, 99));
        assertFalse(PartyReadiness.savedAtTheEnd(State.IN_AIR, 100));
        assertFalse(PartyReadiness.savedAtTheEnd(State.IN_AIR, 1000));
    }

    @Test
    @DisplayName("a mob near, or still joining, is never excused")
    void onlyTheAir() {
        assertFalse(PartyReadiness.savedAtTheEnd(State.MOBS, 0));
        assertFalse(PartyReadiness.savedAtTheEnd(State.JOINING, 0));
        assertTrue(PartyReadiness.savedAtTheEnd(State.SAFE, 0));
        assertTrue(PartyReadiness.savedAtTheEnd(State.AT_SPOT, 0));
    }
}
