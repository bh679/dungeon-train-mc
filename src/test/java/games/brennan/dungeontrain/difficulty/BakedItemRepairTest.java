package games.brennan.dungeontrain.difficulty;

import games.brennan.adventureitemstats.api.StatsModifier;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Repair half of {@link BakedItemStats}: a corrupt stack comes back as a normal one, not a bare one. */
final class BakedItemRepairTest {

    private static final int TIER = 20;
    private static final double CORRUPT_BONUS = 4.0e6;
    private static final List<Item> WEAPONS = List.of(Items.DIAMOND_SWORD, Items.IRON_AXE, Items.DIAMOND_PICKAXE,
        Items.STONE_SHOVEL, Items.NETHERITE_HOE, Items.TRIDENT, Items.MACE);
    private static final List<Item> ARMOUR = List.of(Items.DIAMOND_CHESTPLATE, Items.LEATHER_HELMET);

    private static RegistryAccess registries;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static CompoundTag corrupt(Item item) {
        ItemStack stack = new ItemStack(item);
        StatsModifier.applyStats(stack, RandomSource.create(1L), CORRUPT_BONUS);
        CompoundTag tag = (CompoundTag) stack.save(registries);
        assertTrue(BakedItemStats.isCorrupt(tag), item + " should start corrupt");
        return tag;
    }

    private static ItemStack repaired(Item item) {
        CompoundTag tag = BakedItemStats.reroll(corrupt(item), registries, 1L, new BlockPos(5, 6, 7), TIER);
        assertFalse(BakedItemStats.isCorrupt(tag), item + " is still corrupt");
        return ItemStack.parse(registries, tag).orElseThrow();
    }

    private static Set<String> attributes(ItemStack stack) {
        return stack.getAttributeModifiers().modifiers().stream()
            .map(e -> e.attribute().getRegisteredName()).collect(Collectors.toSet());
    }

    private static double amount(ItemStack stack, Holder<Attribute> attribute) {
        return stack.getAttributeModifiers().modifiers().stream()
            .filter(e -> e.attribute().is(attribute))
            .map(ItemAttributeModifiers.Entry::modifier).findFirst().orElseThrow().amount();
    }

    @Test
    @DisplayName("a repaired weapon keeps its attack damage and speed")
    void weaponsKeepTheirStats() {
        for (Item item : WEAPONS) {
            ItemStack fixed = repaired(item);
            assertEquals(attributes(new ItemStack(item)), attributes(fixed), item.toString());
            assertTrue(amount(fixed, Attributes.ATTACK_DAMAGE) > 0, item + " has no attack damage");
        }
    }

    @Test
    @DisplayName("repaired armour keeps its armour")
    void armourKeepsItsStats() {
        for (Item item : ARMOUR) {
            ItemStack fixed = repaired(item);
            assertEquals(attributes(new ItemStack(item)), attributes(fixed), item.toString());
            assertTrue(amount(fixed, Attributes.ARMOR) > 0, item + " has no armour");
        }
    }

    @Test
    @DisplayName("repairing the same stack in the same place gives the same item")
    void repairIsRepeatable() {
        assertTrue(ItemStack.isSameItemSameComponents(repaired(Items.DIAMOND_SWORD), repaired(Items.DIAMOND_SWORD)));
    }
}
