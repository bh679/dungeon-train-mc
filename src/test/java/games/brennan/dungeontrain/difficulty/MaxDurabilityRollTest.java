package games.brennan.dungeontrain.difficulty;

import games.brennan.adventureitemstats.api.StatsModifier;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Unbreakable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** DT's level curve fed through AIS's real max-durability roll, on real items. */
final class MaxDurabilityRollTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static void roll(ItemStack stack, RandomSource rng, int level) {
        StatsModifier.applyMaxDurability(stack, rng, ItemStatLevelScaling.maxDurabilityFactor(stack, level));
    }

    @ParameterizedTest(name = "level {0}")
    @ValueSource(ints = {10, 50, 100})
    @DisplayName("every roll is between vanilla and the level's max, and fills that range")
    void rollsFillTheRange(int level) {
        RandomSource rng = RandomSource.create(level);
        for (Item item : List.of(Items.DIAMOND_SWORD, Items.IRON_CHESTPLATE, Items.BOW, Items.SHIELD,
                Items.ELYTRA, Items.FISHING_ROD)) {
            int vanilla = new ItemStack(item).getMaxDamage();
            int top = (int) Math.round(vanilla * ItemStatLevelScaling.maxDurabilityFactor(new ItemStack(item), level));
            int min = Integer.MAX_VALUE, max = 0;
            for (int i = 0; i < 4000; i++) {
                ItemStack stack = new ItemStack(item);
                roll(stack, rng, level);
                assertTrue(stack.getMaxDamage() >= vanilla && stack.getMaxDamage() <= top);
                min = Math.min(min, stack.getMaxDamage());
                max = Math.max(max, stack.getMaxDamage());
            }
            assertTrue(min <= vanilla + (top - vanilla) / 20 + 1, item + " min " + min);
            assertTrue(max >= top - (top - vanilla) / 20 - 1, item + " max " + max);
        }
    }

    @Test
    @DisplayName("every armour piece and the shield use the double rate; weapons, tools and elytra don't")
    void armourAndShieldsGrowTwiceAsFast() {
        for (Item item : List.of(Items.LEATHER_HELMET, Items.IRON_CHESTPLATE, Items.DIAMOND_LEGGINGS,
                Items.NETHERITE_BOOTS, Items.TURTLE_HELMET, Items.SHIELD)) {
            assertEquals(1.5, ItemStatLevelScaling.maxDurabilityFactor(new ItemStack(item), 50), 1.0e-9, item.toString());
        }
        for (Item item : List.of(Items.DIAMOND_SWORD, Items.IRON_PICKAXE, Items.BOW, Items.ELYTRA, Items.FISHING_ROD)) {
            assertEquals(1.25, ItemStatLevelScaling.maxDurabilityFactor(new ItemStack(item), 50), 1.0e-9, item.toString());
        }
    }

    @Test
    @DisplayName("level 0 leaves the item exactly vanilla")
    void levelZeroIsVanilla() {
        ItemStack stack = new ItemStack(Items.DIAMOND_SWORD);
        roll(stack, RandomSource.create(1), 0);
        assertTrue(stack.getComponentsPatch().isEmpty());
    }

    @Test
    @DisplayName("a second roll changes nothing")
    void doesNotCompound() {
        RandomSource rng = RandomSource.create(3);
        ItemStack stack = new ItemStack(Items.DIAMOND_SWORD);
        roll(stack, rng, 100);
        int once = stack.getMaxDamage();
        assertTrue(once > 1561);
        for (int i = 0; i < 20; i++) roll(stack, rng, 100);
        assertEquals(once, stack.getMaxDamage());
    }

    @Test
    @DisplayName("a half-worn item stays half-worn")
    void wearKeepsItsPercentage() {
        ItemStack stack = new ItemStack(Items.DIAMOND_PICKAXE);
        stack.setDamageValue(780);
        roll(stack, RandomSource.create(5), 100);
        assertEquals(780.0 / 1561.0, stack.getDamageValue() / (double) stack.getMaxDamage(), 0.001);
    }

    @Test
    @DisplayName("items without durability, and unbreakable ones, are skipped")
    void skipsWhatCannotWear() {
        ItemStack bread = new ItemStack(Items.BREAD);
        roll(bread, RandomSource.create(1), 100);
        assertFalse(bread.has(DataComponents.MAX_DAMAGE));
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        roll(sword, RandomSource.create(1), 100);
        assertEquals(1561, sword.get(DataComponents.MAX_DAMAGE));
    }
}
