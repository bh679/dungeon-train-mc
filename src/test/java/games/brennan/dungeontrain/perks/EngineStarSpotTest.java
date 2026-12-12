package games.brennan.dungeontrain.perks;

import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineStarSpotTest {

    @Test
    void roundTripsThroughItsCodec() {
        EngineStarSpot spot = EngineStarSpot.at(net.minecraft.world.level.Level.NETHER, UUID.randomUUID(), 123456789L).withSpent();
        EngineStarSpot back = EngineStarSpot.CODEC.parse(JsonOps.INSTANCE,
            EngineStarSpot.CODEC.encodeStart(JsonOps.INSTANCE, spot).getOrThrow()).getOrThrow();
        assertEquals(spot, back);
        EngineStarSpot world = EngineStarSpot.at(net.minecraft.world.level.Level.OVERWORLD, null, 5L);
        assertEquals(world, EngineStarSpot.CODEC.parse(JsonOps.INSTANCE,
            EngineStarSpot.CODEC.encodeStart(JsonOps.INSTANCE, world).getOrThrow()).getOrThrow());
    }

    @Test
    void goesOnlyOnceNoPointsAreLeftAndWalkedOff() {
        EngineStarSpot placed = EngineStarSpot.at(net.minecraft.world.level.Level.OVERWORLD, null, 0L);
        EngineStarSpot spent = placed.withSpent();
        assertFalse(EngineStarSpot.shouldRemove(spent, 20, 20, 1), "spent one, one left: stays");
        assertTrue(EngineStarSpot.shouldRemove(spent, 0, EngineStarSpot.EXPIRE_DISTANCE, 3), "too far: goes anyway");
        assertFalse(EngineStarSpot.shouldRemove(spent, 2.9, 2.9, 0), "still beside it");
        assertFalse(EngineStarSpot.shouldRemove(spent, EngineStarPlacement.AHEAD, EngineStarPlacement.AHEAD, 0),
            "standing where it was put, in front of it: stays after the last point goes in");
        assertTrue(EngineStarSpot.shouldRemove(spent, EngineStarSpot.LEAVE_DISTANCE, 1, 0));
        assertFalse(EngineStarSpot.shouldRemove(EngineStarSpot.NONE, 99, 99, 0));
    }

    @Test
    void unspentGoesOnceMoreThanTenBlocksOff() {
        EngineStarSpot placed = EngineStarSpot.at(net.minecraft.world.level.Level.OVERWORLD, null, 0L);
        double d = EngineStarSpot.UNSPENT_LEAVE_DISTANCE;
        assertFalse(EngineStarSpot.shouldRemove(placed, d, d, 2), "points left, at 10: stays");
        assertTrue(EngineStarSpot.shouldRemove(placed, EngineStarSpot.LEAVE_DISTANCE, 1, 0),
            "no points left: the 6-block rule still applies, nothing put in or not");
        assertFalse(EngineStarSpot.shouldRemove(placed, EngineStarSpot.LEAVE_DISTANCE, 1, 2),
            "points left, at 6: stays");
        assertTrue(EngineStarSpot.shouldRemove(placed, d + 0.1, d + 0.1, 2), "points left, past 10: goes");
        assertTrue(EngineStarSpot.shouldRemove(placed, d + 0.1, d + 0.1, 0), "no points, past 10: goes");
        assertTrue(EngineStarSpot.shouldRemove(placed, 0, EngineStarSpot.EXPIRE_DISTANCE, 3), "too far in the world: goes");
        assertTrue(placed.isAt(net.minecraft.world.level.Level.OVERWORLD, 0L));
        assertFalse(placed.isAt(net.minecraft.world.level.Level.NETHER, 0L));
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

    @Test
    void facesTheNearestSide() {
        assertArrayEquals(new int[] {1, 0}, EngineStarPlacement.snap(0.9, 0.3));
        assertArrayEquals(new int[] {-1, 0}, EngineStarPlacement.snap(-0.8, -0.5));
        assertArrayEquals(new int[] {0, 1}, EngineStarPlacement.snap(0.2, 0.7));
        assertArrayEquals(new int[] {0, -1}, EngineStarPlacement.snap(-0.1, -0.9));
    }

    @Test
    void triesFarthestAheadFirst() {
        int[][] ahead = EngineStarPlacement.aheadOffsets(new int[] {0, -1}, EngineStarPlacement.AHEAD);
        assertEquals(3, ahead.length);
        assertArrayEquals(new int[] {0, -3}, ahead[0]);
        assertArrayEquals(new int[] {0, -2}, ahead[1]);
        assertArrayEquals(new int[] {0, -1}, ahead[2]);
    }
}
