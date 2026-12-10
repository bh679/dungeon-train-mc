package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.train.SharedCarriageMessage.Pool;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which entry line a drifting build gets: no fuel comes first, since a cold build goes nowhere. */
class SharedCarriageFuelLinesTest {

    @Test
    void aFreshCarriageWithNoFuelReadsCold() {
        assertEquals(Pool.COLD, SharedCarriageMessage.pool(false, false, 0));
    }

    @Test
    void aTravelledBuildWithNoFuelIsOnItsLastStop() {
        assertEquals(Pool.LAST, SharedCarriageMessage.pool(false, true, 0), "a stranger's");
        assertEquals(Pool.LAST, SharedCarriageMessage.pool(true, true, 0), "the player's own, come back");
    }

    @Test
    void fuelledBuildsKeepTheirUsualLines() {
        assertEquals(Pool.NEW, SharedCarriageMessage.pool(false, false, 2));
        assertEquals(Pool.SEEN, SharedCarriageMessage.pool(false, true, 2));
        assertEquals(Pool.OWN, SharedCarriageMessage.pool(true, true, 2));
    }

    @Test
    void anUnknownFuelCountIsNotHeldAgainstIt() {
        assertEquals(Pool.SEEN, SharedCarriageMessage.pool(false, true, -1));
        assertEquals(Pool.NEW, SharedCarriageMessage.pool(false, false, -1));
    }
}
