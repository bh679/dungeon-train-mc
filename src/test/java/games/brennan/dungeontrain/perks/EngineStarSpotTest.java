package games.brennan.dungeontrain.perks;

import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineStarSpotTest {

    @Test
    void roundTripsThroughItsCodec() {
        EngineStarSpot spot = EngineStarSpot.at(UUID.randomUUID(), 123456789L).withSpent();
        EngineStarSpot back = EngineStarSpot.CODEC.parse(JsonOps.INSTANCE,
            EngineStarSpot.CODEC.encodeStart(JsonOps.INSTANCE, spot).getOrThrow()).getOrThrow();
        assertEquals(spot, back);
        EngineStarSpot world = EngineStarSpot.at(null, 5L);
        assertEquals(world, EngineStarSpot.CODEC.parse(JsonOps.INSTANCE,
            EngineStarSpot.CODEC.encodeStart(JsonOps.INSTANCE, world).getOrThrow()).getOrThrow());
    }

    @Test
    void goesOnlyOnceSpentAndWalkedOff() {
        EngineStarSpot placed = EngineStarSpot.at(null, 0L);
        assertFalse(EngineStarSpot.shouldRemove(placed, 10), "unspent stays");
        EngineStarSpot spent = placed.withSpent();
        assertFalse(EngineStarSpot.shouldRemove(spent, 2.9), "still beside it");
        assertTrue(EngineStarSpot.shouldRemove(spent, EngineStarSpot.LEAVE_DISTANCE));
        assertFalse(EngineStarSpot.shouldRemove(EngineStarSpot.NONE, 99));
    }

    @Test
    void sitsOnTopOfSlabsAndPlatesOnly() {
        assertTrue(EngineStarPlacement.sitsOnTop(0.5, true));
        assertTrue(EngineStarPlacement.sitsOnTop(0.0625, false));
        assertFalse(EngineStarPlacement.sitsOnTop(0.5, false));
        assertFalse(EngineStarPlacement.sitsOnTop(1.0, true));
    }

    @Test
    void searchesNearestCellsFirst() {
        int[][] around = EngineStarPlacement.aroundOffsets(2);
        assertEquals(24, around.length);
        assertEquals(1, around[0][0] * around[0][0] + around[0][1] * around[0][1]);
    }
}
