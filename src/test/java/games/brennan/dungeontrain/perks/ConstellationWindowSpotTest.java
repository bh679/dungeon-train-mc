package games.brennan.dungeontrain.perks;

import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstellationWindowSpotTest {

    @Test
    void staysUntilAPointIsSpent() {
        ConstellationWindowSpot s = ConstellationWindowSpot.at(null, 42L);
        assertFalse(ConstellationWindowSpot.shouldRemove(s, false), "walked out without spending: stays");
        assertFalse(ConstellationWindowSpot.shouldRemove(s, true));
    }

    @Test
    void goesWhenSpentAndOut() {
        ConstellationWindowSpot s = ConstellationWindowSpot.at(UUID.randomUUID(), 42L).withSpent();
        assertFalse(ConstellationWindowSpot.shouldRemove(s, true), "spent but still standing in it: stays");
        assertTrue(ConstellationWindowSpot.shouldRemove(s, false));
    }

    @Test
    void nothingPlacedNothingRemoved() {
        assertFalse(ConstellationWindowSpot.shouldRemove(ConstellationWindowSpot.NONE.withSpent(), false));
    }

    @Test
    void keepsItsDimensionThroughItsCodec() {
        ConstellationWindowSpot nether = ConstellationWindowSpot.at(net.minecraft.world.level.Level.NETHER,
            UUID.randomUUID(), 99L, null).withSpent();
        assertEquals(nether, ConstellationWindowSpot.CODEC.parse(JsonOps.INSTANCE,
            ConstellationWindowSpot.CODEC.encodeStart(JsonOps.INSTANCE, nether).getOrThrow()).getOrThrow());
    }

    @Test
    void aSpotSavedWithoutADimensionReadsAsTheOverworld() {
        com.google.gson.JsonObject old = new com.google.gson.JsonObject();
        old.addProperty("placed", true);
        old.addProperty("pos", 7L);
        old.addProperty("spent", false);
        ConstellationWindowSpot read = ConstellationWindowSpot.CODEC.parse(JsonOps.INSTANCE, old).getOrThrow();
        assertEquals(net.minecraft.world.level.Level.OVERWORLD, read.dimension());
        assertEquals(7L, read.pos());
    }

    @Test
    void searchGoesNearestFirst() {
        int[][] o = ConstellationWindowPlacement.aroundOffsets(2);
        assertTrue(o.length == 24);
        assertTrue(o[0][0] * o[0][0] + o[0][1] * o[0][1] == 1, "a side first");
        assertTrue(o[23][0] * o[23][0] + o[23][1] * o[23][1] == 8, "a far corner last");
    }

    @Test
    void carpetSitsOnSlabsAndPlatesButNotFlowersOrFullBlocks() {
        assertTrue(ConstellationWindowPlacement.sitsOnTop(0.5, true), "bottom slab");
        assertTrue(ConstellationWindowPlacement.sitsOnTop(1.0 / 16, false), "pressure plate");
        assertFalse(ConstellationWindowPlacement.sitsOnTop(0.6, false), "a flower is swapped out instead");
        assertFalse(ConstellationWindowPlacement.sitsOnTop(1.0, true), "a full block");
    }
}
