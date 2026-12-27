package games.brennan.dungeontrain.advancement;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class RoomPlaceAdvancementGateTest {

    private static final ResourceLocation TRIALS =
        ResourceLocation.parse("minecraft:adventure/minecraft_trials_edition");

    @Test
    void placeAdvancementsAreRefusedOnlyInsideARoom() {
        assertEquals(8, RoomPlaceAdvancementGate.PLACE_ADVANCEMENTS.size());
        assertTrue(RoomPlaceAdvancementGate.PLACE_ADVANCEMENTS.contains(TRIALS));
        for (ResourceLocation id : RoomPlaceAdvancementGate.PLACE_ADVANCEMENTS) {
            assertTrue(RoomPlaceAdvancementGate.refuses(id, false, () -> true), id + " inside");
            assertFalse(RoomPlaceAdvancementGate.refuses(id, false, () -> false), id + " outside");
        }
    }

    @Test
    void earnedOnesAreStillRestoredInsideARoom() {
        assertFalse(RoomPlaceAdvancementGate.refuses(TRIALS, true, () -> true));
    }

    @Test
    void everythingElseCountsInsideARoomWithoutAskingWhereThePlayerIs() {
        for (String id : new String[] {
            "minecraft:adventure/kill_a_mob",
            "minecraft:adventure/under_lock_and_key",
            "minecraft:nether/uneasy_alliance",
            "minecraft:recipes/misc/stick",
            "dungeontrain:dungeon_train/reached_nether",
            "dungeontrain:adventure/adventuring_time",
        }) {
            assertFalse(RoomPlaceAdvancementGate.refuses(ResourceLocation.parse(id), false,
                () -> fail("asked for " + id)), id);
        }
    }
}
