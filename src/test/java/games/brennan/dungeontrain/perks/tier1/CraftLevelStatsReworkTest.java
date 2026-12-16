package games.brennan.dungeontrain.perks.tier1;

import net.minecraft.SharedConstants;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Craft Level Stats rolls on fresh crafts only: recolouring an item leaves its stats alone. */
class CraftLevelStatsReworkTest {

    private static final int LEVEL = 50;
    private static final int RANK = 5;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static CraftingContainer grid(ItemStack... cells) {
        NonNullList<ItemStack> items = NonNullList.withSize(9, ItemStack.EMPTY);
        for (int i = 0; i < cells.length; i++) items.set(i, cells[i]);
        return new TransientCraftingContainer(null, 3, 3, items);
    }

    /** A leather chestplate as looted at {@code tier}. */
    private static ItemStack found(int tier, long seed) {
        ItemStack stack = new ItemStack(Items.LEATHER_CHESTPLATE);
        RandomSource rng = RandomSource.create(seed);
        CraftLevelStats.stamp(stack, tier, rng);
        CraftLevelStats.rollMaxDurability(stack, tier, rng);
        return stack;
    }

    /**
     * What the dye recipe makes: a copy of the armour, recoloured. Built by hand because vanilla's
     * {@code applyDyes} gives an empty stack without the dyeable tag, which tests don't load.
     */
    private static ItemStack dyed(ItemStack armour) {
        ItemStack out = armour.copy();
        out.set(DataComponents.DYED_COLOR, new DyedItemColor(0xB02E26, true));
        return out;
    }

    private static double armour(ItemStack stack) {
        return CraftLevelStats.effectiveModifiers(stack).modifiers().stream()
            .filter(e -> e.attribute().value() == Attributes.ARMOR.value())
            .mapToDouble(e -> e.modifier().amount()).sum();
    }

    @Test
    void dyeingKeepsStatsAndDurability() {
        ItemStack found = found(80, 1);
        for (int seed = 0; seed < 50; seed++) {
            ItemStack dyed = dyed(found);
            ItemStack expected = dyed.copy();
            CraftLevelStats.applyTo(dyed, grid(found.copy(), new ItemStack(Items.RED_DYE)), LEVEL, RANK, RandomSource.create(seed));
            assertTrue(ItemStack.matches(expected, dyed), "seed " + seed + ": armour " + armour(expected) + " -> " + armour(dyed));
        }
    }

    @Test
    void dyeingPlainArmourGivesItNothing() {
        ItemStack plain = new ItemStack(Items.LEATHER_CHESTPLATE);
        ItemStack dyed = dyed(plain);
        CraftLevelStats.applyTo(dyed, grid(plain, new ItemStack(Items.RED_DYE)), LEVEL, RANK, RandomSource.create(1));
        assertEquals(3.0, armour(dyed), 1e-9);
        assertEquals(80, dyed.getMaxDamage());
    }

    @Test
    void aFreshCraftStillRolls() {
        ItemStack leather = new ItemStack(Items.LEATHER);
        ItemStack stack = new ItemStack(Items.LEATHER_CHESTPLATE);
        CraftLevelStats.applyTo(stack, grid(leather, ItemStack.EMPTY, leather, leather, leather, leather, leather, leather, leather),
            LEVEL, RANK, RandomSource.create(2));
        assertTrue(armour(stack) > 3.0);
        assertTrue(stack.getMaxDamage() > 80);
    }

    @Test
    void combiningStillMergesStats() {
        ItemStack plain = new ItemStack(Items.LEATHER_CHESTPLATE);
        ItemStack found = found(80, 1);
        ItemStack result = new ItemStack(Items.LEATHER_CHESTPLATE);
        result.set(DataComponents.MAX_DAMAGE, found.getMaxDamage());
        CraftLevelStats.applyTo(result, grid(plain, found), LEVEL, RANK, RandomSource.create(3));
        assertTrue(armour(result) > armour(plain) && armour(result) <= armour(found));
        assertEquals(found.getMaxDamage(), result.getMaxDamage());
    }
}
