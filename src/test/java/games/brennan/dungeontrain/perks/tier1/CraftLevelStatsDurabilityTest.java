package games.brennan.dungeontrain.perks.tier1;

import games.brennan.dungeonperks.perks.tier1.*;

import games.brennan.dungeontrain.difficulty.ItemStatLevelScaling;
import games.brennan.dungeonperks.perks.tier1.CraftLevelStats.StatRange;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Craft Level Stats rolls max durability too, and the crafting slot's range matches what AIS rolls. */
class CraftLevelStatsDurabilityTest {

    private static final int LEVEL = 20;
    private static final int RANK = 3;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static void assertRange(int min, int max, Item item) {
        assertEquals(new StatRange(min, max), CraftLevelStats.maxDurabilityRange(new ItemStack(item), LEVEL, RANK), item.toString());
    }

    @Test
    void previewAtLevelTwentyRankThree() {
        // Best tier 11: +5.5%, or +11% for armour and shields.
        assertRange(250, 264, Items.IRON_SWORD);
        assertRange(240, 266, Items.IRON_CHESTPLATE);
        assertRange(336, 373, Items.SHIELD);
        assertRange(384, 405, Items.BOW);
    }

    @Test
    void rollsFillExactlyThePreviewedRange() {
        int best = CraftLevelStats.maxTier(LEVEL, RANK);
        RandomSource rng = RandomSource.create(7);
        for (Item item : List.of(Items.IRON_SWORD, Items.IRON_CHESTPLATE, Items.SHIELD, Items.BOW, Items.CROSSBOW,
                Items.FISHING_ROD, Items.SHEARS)) {
            StatRange range = CraftLevelStats.maxDurabilityRange(new ItemStack(item), LEVEL, RANK);
            int min = Integer.MAX_VALUE, max = 0;
            for (int i = 0; i < 8000; i++) {
                ItemStack stack = new ItemStack(item);
                CraftLevelStats.rollMaxDurability(stack, best, rng);
                min = Math.min(min, stack.getMaxDamage());
                max = Math.max(max, stack.getMaxDamage());
            }
            assertEquals(range, new StatRange(min, max), item.toString());
        }
    }

    @Test
    void theRolledTopStaysBelowChestLoot() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        for (int level = 5; level <= 200; level++) {
            for (int rank = 1; rank <= 10; rank++) {
                StatRange range = CraftLevelStats.maxDurabilityRange(sword, level, rank);
                int chest = CraftLevelStats.maxDurabilityTop(1561, ItemStatLevelScaling.maxDurabilityFactor(sword, level));
                assertTrue(range == null || range.max() < chest, "level " + level + " rank " + rank);
            }
        }
    }

    @Test
    void shieldsAndBowsGetDurabilityOnly() {
        for (Item item : List.of(Items.SHIELD, Items.BOW)) {
            ItemStack stack = new ItemStack(item);
            assertTrue(CraftLevelStats.isAffected(stack));
            assertEquals(0, CraftLevelStats.stamp(stack, 50, RandomSource.create(1)));
            assertTrue(stack.getComponentsPatch().isEmpty());
        }
        assertFalse(CraftLevelStats.isAffected(new ItemStack(Items.BREAD)));
        assertFalse(CraftLevelStats.isAffected(ItemStack.EMPTY));
    }

    @Test
    void nothingToRollLeavesTheItemVanilla() {
        ItemStack stack = new ItemStack(Items.IRON_SWORD);
        CraftLevelStats.rollMaxDurability(stack, 0, RandomSource.create(1));
        assertTrue(stack.getComponentsPatch().isEmpty());
        assertNull(CraftLevelStats.maxDurabilityRange(stack, 0, RANK));
        assertNull(CraftLevelStats.maxDurabilityRange(stack, LEVEL, 0));
        assertNull(CraftLevelStats.maxDurabilityRange(new ItemStack(Items.BREAD), LEVEL, RANK));
    }

    @Test
    void aRepeatedRollKeepsTheFirst() {
        RandomSource rng = RandomSource.create(3);
        ItemStack stack = new ItemStack(Items.IRON_SWORD);
        while (stack.getMaxDamage() == 250) CraftLevelStats.rollMaxDurability(stack, 50, rng);
        int first = stack.getMaxDamage();
        for (int i = 0; i < 20; i++) {
            CraftLevelStats.stamp(stack, 50, rng);
            CraftLevelStats.rollMaxDurability(stack, 50, rng);
        }
        assertEquals(first, stack.getMaxDamage());
        assertNull(CraftLevelStats.maxDurabilityRange(stack, LEVEL, RANK));
    }

    @Test
    void craftsThatReworkAnItemAreNotFreshCrafts() {
        ItemStack shield = new ItemStack(Items.SHIELD);
        assertTrue(CraftLevelStats.reworksInput(new SimpleContainer(new ItemStack(Items.WHITE_BANNER), shield.copy()), shield));
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.MAX_DAMAGE, 300);
        assertTrue(CraftLevelStats.reworksInput(new SimpleContainer(sword.copy(), new ItemStack(Items.IRON_SWORD)), sword));
        assertFalse(CraftLevelStats.reworksInput(
            new SimpleContainer(new ItemStack(Items.IRON_INGOT), new ItemStack(Items.STICK)), sword));
        assertFalse(CraftLevelStats.reworksInput(null, sword));
    }
}
