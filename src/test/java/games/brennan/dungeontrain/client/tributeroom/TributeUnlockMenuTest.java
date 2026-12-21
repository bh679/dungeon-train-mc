package games.brennan.dungeontrain.client.tributeroom;

import games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.Phase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** When a perks menu being opened becomes the unlock menu: only in the room after a death. */
class TributeUnlockMenuTest {

    @Test
    void onlyWhileInTheRoom() {
        for (Phase phase : Phase.values()) {
            assertEquals(phase == Phase.WATCHING, TributeTvVisit.opensUnlockMenu(phase, false), phase.name());
        }
    }

    @Test
    void theUnlockMenuIsLeftAlone() {
        for (Phase phase : Phase.values()) assertFalse(TributeTvVisit.opensUnlockMenu(phase, true), phase.name());
    }
}
