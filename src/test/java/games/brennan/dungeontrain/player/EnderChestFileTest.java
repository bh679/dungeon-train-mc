package games.brennan.dungeontrain.player;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class EnderChestFileTest {

    @Test
    @DisplayName("the live chest is the chosen difficulty's, or the shared one when chests aren't kept apart")
    void liveSlot() {
        assertEquals("survival", EnderChestFile.liveSlot(Difficulty.NORMAL, true));
        assertEquals("survival|hard", EnderChestFile.liveSlot(Difficulty.HARD, true));
        assertEquals("survival", EnderChestFile.liveSlot(Difficulty.HARD, false));
        assertEquals("survival|perktest", EnderChestFile.testSlot());
    }

    @Test
    @DisplayName("a copy loses backpack ids, nested ones too, and leaves the original as it was")
    void backpackIds() throws Exception {
        CompoundTag root = TagParser.parseTag("""
            {survival:[{Slot:0b,id:"a:pack",count:1,components:{"sophisticatedcore:storage_uuid":[I;1,2,3,4],"a:dye":5}},
            {Slot:1b,id:"minecraft:shulker_box",count:1,components:{"minecraft:container":[{slot:0,item:{id:"a:pack",count:1,
            components:{"sophisticatedcore:storage_uuid":[I;5,6,7,8]}}}]}}]}""");
        CompoundTag before = root.copy();
        String copy = EnderChestFile.copyOf(root, "survival").toString();
        assertFalse(copy.contains("storage_uuid"), copy);
        assertTrue(copy.contains("a:dye"), copy);
        assertEquals(before, root);
        assertTrue(EnderChestFile.copyOf(root, "survival|hard").isEmpty());
    }
}
