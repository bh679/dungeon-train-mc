package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The level gear is free at, and what it costs before that. */
class DungeonChestLevelsTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack foundAt(Item item, int level) {
        ItemStack stack = new ItemStack(item);
        CompoundTag record = new CompoundTag();
        record.putInt("level", level);
        CompoundTag custom = new CompoundTag();
        custom.put("dungeontrain_provenance", record);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(custom));
        return stack;
    }

    @Test
    void materialsFollowTheMobs() {
        assertEquals(0, DungeonChestLevels.of(new ItemStack(Items.LEATHER_BOOTS)));
        assertEquals(0, DungeonChestLevels.of(new ItemStack(Items.WOODEN_SWORD)));
        assertEquals(0, DungeonChestLevels.of(new ItemStack(Items.GOLDEN_AXE)));
        assertEquals(13, DungeonChestLevels.of(new ItemStack(Items.STONE_PICKAXE)));
        assertEquals(15, DungeonChestLevels.material("copper_sword"));
        assertEquals(23, DungeonChestLevels.of(new ItemStack(Items.CHAINMAIL_HELMET)));
        assertEquals(33, DungeonChestLevels.of(new ItemStack(Items.IRON_SWORD)));
        assertEquals(45, DungeonChestLevels.of(new ItemStack(Items.DIAMOND_CHESTPLATE)));
        assertEquals(63, DungeonChestLevels.of(new ItemStack(Items.NETHERITE_HOE)));
    }

    @Test
    void theLaterOfMaterialAndFindCounts() {
        assertEquals(45, DungeonChestLevels.of(foundAt(Items.DIAMOND_SWORD, 1)));
        assertEquals(54, DungeonChestLevels.of(foundAt(Items.DIAMOND_SWORD, 60)));
        assertEquals(26, DungeonChestLevels.of(foundAt(Items.BOW, 28)));
        assertEquals(0, DungeonChestLevels.of(new ItemStack(Items.BOW)));
    }

    @Test
    void findsAreFreeEarlierTheDeeperTheyWere() {
        assertEquals(0, DungeonChestLevels.freeFrom(0));
        assertEquals(0, DungeonChestLevels.freeFrom(2));
        assertEquals(37, DungeonChestLevels.freeFrom(40));
        assertEquals(120, DungeonChestLevels.freeFrom(150));
        assertEquals(200, DungeonChestLevels.freeFrom(300));
        assertEquals(300, DungeonChestLevels.freeFrom(600));
    }

    @Test
    void aDeeperFindIsNeverFreeSooner() {
        for (int level = 1; level < 2000; level++) {
            assertTrue(DungeonChestLevels.freeFrom(level) >= DungeonChestLevels.freeFrom(level - 1), "level " + level);
        }
    }

    @Test
    void arrowsTotemsAndKeysAreAlwaysFree() {
        assertEquals(0, DungeonChestLevels.of(foundAt(Items.ARROW, 50)));
        assertEquals(0, DungeonChestLevels.of(foundAt(Items.TOTEM_OF_UNDYING, 50)));
        assertEquals(0, DungeonChestLevels.of(new ItemStack(Items.TRIAL_KEY)));
        assertEquals(0, DungeonChestLevels.of(ItemStack.EMPTY));
    }

    @Test
    void eachMissingLevelCostsTwo() {
        assertEquals(124, DungeonChestLevels.price(63, 1));
        assertEquals(20, DungeonChestLevels.price(45, 35));
        assertEquals(0, DungeonChestLevels.price(45, 45));
        assertEquals(0, DungeonChestLevels.price(45, 80));
        assertEquals(90, DungeonChestLevels.price(45, -3));
    }

    @Test
    void onlyAPriceOverFivePercentOfTheBankIsAskedAbout() {
        assertFalse(DungeonChestLevels.asksFirst(20, 400), "exactly 5%");
        assertTrue(DungeonChestLevels.asksFirst(20, 399));
        assertFalse(DungeonChestLevels.asksFirst(20, 5_000_000_000L));
        assertTrue(DungeonChestLevels.asksFirst(20, 20));
        assertFalse(DungeonChestLevels.asksFirst(20, 19), "it can't be paid, so there is nothing to ask");
        assertFalse(DungeonChestLevels.asksFirst(0, 0));
    }
}
