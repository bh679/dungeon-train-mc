package games.brennan.dungeontrain.player;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SafeLeaveTest {

    /** A guest in survival, alive, on the train of an ordinary run world. */
    private static boolean guest(boolean dedicated, boolean owner, boolean stopping, boolean alive, boolean survival,
                                 boolean freePlay, boolean runWorld, boolean visiting, boolean onTrain,
                                 boolean peaceful, boolean deathOwed) {
        return SafeLeave.leavesBody(dedicated, owner, stopping, alive, survival, freePlay, runWorld, visiting,
            onTrain, peaceful, deathOwed);
    }

    @Test
    void guestOnALanWorldLeavesABody() {
        assertTrue(guest(false, false, false, true, true, false, true, false, true, false, false));
    }

    @Test
    void anyoneOnADedicatedServerLeavesABody() {
        assertTrue(guest(true, false, false, true, true, false, true, false, true, false, false));
    }

    @Test
    void theHostLeavesNone_theirLeavingClosesTheWorld() {
        assertFalse(guest(false, true, false, true, true, false, true, false, true, false, false));
    }

    @Test
    void aStoppingServerLeavesNone() {
        assertFalse(guest(true, false, true, true, true, false, true, false, true, false, false));
    }

    @Test
    void deadSpectatorAndCreativePlayersLeaveNone() {
        assertFalse(guest(true, false, false, false, true, false, true, false, true, false, false));
        assertFalse(guest(true, false, false, true, false, false, true, false, true, false, false));
    }

    @Test
    void freePlayLeavesNone() {
        assertFalse(guest(true, false, false, true, true, true, true, false, true, false, false));
    }

    @Test
    void editorAndBuilderWorldsLeaveNone() {
        assertFalse(guest(true, false, false, true, true, false, false, false, true, false, false));
    }

    @Test
    void aTributeRoomVisitLeavesNone() {
        assertFalse(guest(true, false, false, true, true, false, true, true, true, false, false));
    }

    @Test
    void offTheTrainLeavesNone() {
        assertFalse(guest(true, false, false, true, true, false, true, false, false, false, false));
    }

    @Test
    void peacefulLeavesNone() {
        assertFalse(guest(true, false, false, true, true, false, true, false, true, true, false));
    }

    @Test
    void aPlayerWhoStillOwesADeathLeavesNoNewBody() {
        assertFalse(guest(true, false, false, true, true, false, true, false, true, false, true));
    }
}
