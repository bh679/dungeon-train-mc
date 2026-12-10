package games.brennan.dungeontrain.block.engine;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What coal going into a Drifting Engine Block earns: the engine, and the carriage or room it brings back to life. */
class EngineFuelAdvancementsTest {

    @Test
    void fuellingAColdCarriageEarnsTheEngineAndTheCarriage() {
        assertEquals(List.of(EngineFuelAdvancements.ENGINE, EngineFuelAdvancements.CARRIAGE),
                EngineFuelAdvancements.actions(0, 3, 0, 3, false));
    }

    @Test
    void aColdRoomEarnsTheRoomOneInstead() {
        assertEquals(List.of(EngineFuelAdvancements.ENGINE, EngineFuelAdvancements.ROOM),
                EngineFuelAdvancements.actions(0, 1, 0, 1, true));
    }

    @Test
    void anEmptyEngineBesideABurningOneEarnsOnlyTheEngine() {
        assertEquals(List.of(EngineFuelAdvancements.ENGINE), EngineFuelAdvancements.actions(0, 2, 5, 7, false));
    }

    @Test
    void toppingUpALitEngineEarnsNothing() {
        assertEquals(List.of(), EngineFuelAdvancements.actions(2, 5, 2, 5, false));
    }

    @Test
    void takingCoalOutEarnsNothing() {
        assertEquals(List.of(), EngineFuelAdvancements.actions(3, 0, 3, 0, false));
    }

    @Test
    void theFireCatchesOnlyFromAKnownZero() {
        assertTrue(EngineFuelAdvancements.caught(0, 1));
        assertFalse(EngineFuelAdvancements.caught(2, 3));
        assertFalse(EngineFuelAdvancements.caught(0, 0));
    }

    @Test
    void anUnknownBuildFuelIsWorkedBackFromTheEngine() {
        // Tracked count known: used as is.
        assertEquals(4, EngineFuelAdvancements.buildBefore(4, 6, 0, 2));
        // Unknown (-1): the new total less this engine's rise.
        assertEquals(0, EngineFuelAdvancements.buildBefore(-1, 2, 0, 2));
        assertEquals(5, EngineFuelAdvancements.buildBefore(-1, 7, 0, 2));
    }
}
