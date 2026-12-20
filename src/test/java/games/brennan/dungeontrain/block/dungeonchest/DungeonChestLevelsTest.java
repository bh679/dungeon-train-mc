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
    void theMoreItIsWorthTheLaterItIsFree() {
        int[][] emeraldsAndFree = {{0, 0}, {1, 2}, {10, 14}, {25, 25}, {100, 48}, {225, 63}, {316, 70}, {420, 75},
            {1_000, 92}, {1_645, 102}, {7_280, 132}, {10_000, 138}};
        for (int[] pair : emeraldsAndFree) {
            assertEquals(pair[1], DungeonChestLevels.freeFrom(pair[0] * 16L), "worth " + pair[0]);
        }
    }

    @Test
    void dearerIsNeverFreeSooner() {
        for (long sixteenths = 1; sixteenths <= 1_000_000; sixteenths += 7) {
            assertTrue(DungeonChestLevels.freeFrom(sixteenths) >= DungeonChestLevels.freeFrom(sixteenths - 1),
                "worth " + sixteenths);
        }
    }

    @Test
    void somethingNobodyBuysIsFree() {
        assertEquals(0, DungeonChestLevels.freeFrom(-1));
        assertEquals(0, DungeonChestLevels.price(-1, DungeonChestLevels.freeFrom(-1), 0));
    }

    @Test
    void whereItWasFoundMakesNoDifference() {
        ItemStack unrecorded = new ItemStack(Items.NETHERITE_SWORD);
        for (int level : new int[] {0, 40, 500}) {
            ItemStack found = foundAt(Items.NETHERITE_SWORD, level);
            assertEquals(DungeonChestLevels.of(unrecorded), DungeonChestLevels.of(found), "found at " + level);
            assertEquals(DungeonChestLevels.price(unrecorded, 0), DungeonChestLevels.price(found, 0), "found at " + level);
        }
    }

    @Test
    void wearMakesNoDifferenceAndTheStackIsLeftAlone() {
        ItemStack worn = new ItemStack(Items.NETHERITE_SWORD);
        worn.setDamageValue(worn.getMaxDamage() - 1);
        ItemStack before = worn.copy();
        assertEquals(DungeonChestLevels.price(new ItemStack(Items.NETHERITE_SWORD), 0), DungeonChestLevels.price(worn, 0));
        assertTrue(ItemStack.matches(before, worn));
    }

    @Test
    void arrowsTotemsAndKeysAreAlwaysFree() {
        assertEquals(0, DungeonChestLevels.of(foundAt(Items.ARROW, 50)));
        assertEquals(0, DungeonChestLevels.of(foundAt(Items.TOTEM_OF_UNDYING, 50)));
        assertEquals(0, DungeonChestLevels.of(new ItemStack(Items.TRIAL_KEY)));
        assertEquals(0, DungeonChestLevels.of(new ItemStack(Items.OMINOUS_TRIAL_KEY)));
        assertEquals(0, DungeonChestLevels.price(new ItemStack(Items.TRIAL_KEY, 64), 0));
        assertEquals(0, DungeonChestLevels.of(ItemStack.EMPTY));
    }

    @Test
    void thePriceIsHalfTheWorthFallingEvenlyToNothing() {
        long worth = 400 * 16;
        assertEquals(200, DungeonChestLevels.price(worth, 100, 0));
        assertEquals(200, DungeonChestLevels.price(worth, 100, -3));
        assertEquals(100, DungeonChestLevels.price(worth, 100, 50));
        assertEquals(2, DungeonChestLevels.price(worth, 100, 99));
        assertEquals(0, DungeonChestLevels.price(worth, 100, 100));
        assertEquals(0, DungeonChestLevels.price(worth, 100, 180));
        assertEquals(0, DungeonChestLevels.price(worth, 0, 0));
    }

    @Test
    void somethingNearlyWorthlessStillCostsAnEmeraldEarly() {
        assertEquals(1, DungeonChestLevels.price(1, 100, 0));
        assertEquals(1, DungeonChestLevels.price(1, 100, 99));
    }

    @Test
    void theDearestItemsDoNotOverflow() {
        assertEquals(31_250, DungeonChestLevels.price(1_000_000, 6000, 0));
        assertEquals(2_000_000, DungeonChestLevels.price(64_000_000, 6000, 0));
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
