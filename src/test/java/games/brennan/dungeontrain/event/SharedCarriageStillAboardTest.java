package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.net.relay.SharedCarriageClient.Credits;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.Deaths;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Losing the floor is not leaving the carriage; leaving its box is. */
class SharedCarriageStillAboardTest {

    private static final UUID SUB = UUID.randomUUID();

    @AfterEach
    void tidy() {
        SharedCarriageRegistry.clear();
    }

    /** x:[x0,x0+9) y:[64,71) z:[0,7), its floor row at y=64. */
    private static void carriage(int pIdx, int x0) {
        SharedCarriageRegistry.register(null, SUB, UUID.randomUUID(), pIdx, new BlockPos(x0, 64, 0),
                new CarriageDims(9, 7, 7), "shared", false, false, "", null, null, 0, "stone",
                Credits.EMPTY, Deaths.EMPTY);
    }

    private static boolean aboardFirst(int x, int y, int z) {
        return SharedCarriageEnterEvents.stillAboard(SUB + ":0", SharedCarriageRegistry.resolve(SUB, x, y, z));
    }

    @Test
    void overOrDownInAFloorHoleIsStillAboard() {
        carriage(0, 0);
        assertTrue(aboardFirst(4, 65, 3));
        assertTrue(aboardFirst(4, 64, 3));
    }

    @Test
    void theRoofTheSidesAndTheTrackAreOutside() {
        carriage(0, 0);
        assertFalse(aboardFirst(4, 71, 3));
        assertFalse(aboardFirst(4, 65, 7));
        assertFalse(aboardFirst(-1, 65, 3));
        assertFalse(aboardFirst(4, 63, 3));
    }

    @Test
    void theNextCarriageIsNotTheOneTheyWereOn() {
        carriage(0, 0);
        carriage(1, 9);
        assertFalse(aboardFirst(12, 65, 3));
    }

    @Test
    void someoneWhoWasOnNoneIsNotAboard() {
        carriage(0, 0);
        assertFalse(SharedCarriageEnterEvents.stillAboard(null, SharedCarriageRegistry.resolve(SUB, 4, 65, 3)));
    }
}
