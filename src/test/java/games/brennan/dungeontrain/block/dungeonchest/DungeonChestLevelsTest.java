package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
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

    /** An item with no recorded level whose main stat is {@code amount}. */
    private static ItemStack unrecorded(Item item, Holder<Attribute> stat, double amount) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder().add(stat,
            new AttributeModifier(ResourceLocation.withDefaultNamespace("test"), amount,
                AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.ANY).build());
        return stack;
    }

    @Test
    void onlyTheFindCountsNotTheMaterial() {
        assertEquals(0, DungeonChestLevels.of(foundAt(Items.NETHERITE_SWORD, 2)));
        assertEquals(22, DungeonChestLevels.of(foundAt(Items.DIAMOND_SWORD, 40)));
        assertEquals(22, DungeonChestLevels.of(foundAt(Items.BOW, 40)));
        assertEquals(0, DungeonChestLevels.of(new ItemStack(Items.NETHERITE_HOE)));
        assertEquals(0, DungeonChestLevels.of(new ItemStack(Items.BOW)));
    }

    @Test
    void gearWithoutARecordedLevelGoesByItsStats() {
        assertEquals(182, DungeonChestLevels.of(unrecorded(Items.NETHERITE_HELMET, Attributes.ARMOR, 48.4717)));
        assertEquals(179, DungeonChestLevels.of(unrecorded(Items.NETHERITE_CHESTPLATE, Attributes.ARMOR, 52.8338)));
        assertEquals(185, DungeonChestLevels.of(unrecorded(Items.NETHERITE_AXE, Attributes.ATTACK_DAMAGE, 78.7190)));
        assertEquals(0, DungeonChestLevels.of(unrecorded(Items.NETHERITE_SWORD, Attributes.ATTACK_DAMAGE, 5)),
            "weaker than plain");
    }

    @Test
    void aRecordedLevelBeatsTheStats() {
        ItemStack strong = unrecorded(Items.NETHERITE_HELMET, Attributes.ARMOR, 48.4717);
        strong.set(DataComponents.CUSTOM_DATA, foundAt(Items.NETHERITE_HELMET, 40).get(DataComponents.CUSTOM_DATA));
        assertEquals(22, DungeonChestLevels.of(strong));
    }

    @Test
    void findsAreFreeEarlierTheDeeperTheyWere() {
        int[][] foundAndFree = {{0, 0}, {2, 0}, {5, 0}, {10, 3}, {20, 9}, {40, 22}, {60, 33}, {100, 52}, {150, 74},
            {200, 93}, {300, 130}, {400, 164}, {500, 196}};
        for (int[] pair : foundAndFree) {
            assertEquals(pair[1], DungeonChestLevels.freeFrom(pair[0]), "found at " + pair[0]);
        }
    }

    @Test
    void aDeeperFindIsNeverFreeSoonerAndAlwaysBeforeItsLevel() {
        for (int level = 1; level <= 20_000; level++) {
            assertTrue(DungeonChestLevels.freeFrom(level) >= DungeonChestLevels.freeFrom(level - 1), "level " + level);
            assertTrue(DungeonChestLevels.freeFrom(level) < level, "level " + level);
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

    /** Trade Everything's gear prices need the running mod, so here only that there is one until the level. */
    @Test
    void gearCostsSomethingUntilItsLevel() {
        ItemStack sword = foundAt(Items.NETHERITE_SWORD, 100);
        assertTrue(DungeonChestLevels.price(sword, 0) >= 1);
        assertTrue(DungeonChestLevels.price(sword, 51) >= 1);
        assertEquals(0, DungeonChestLevels.price(sword, 52));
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
