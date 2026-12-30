package games.brennan.dungeontrain.difficulty;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link SavedGearScaling}: gear a template saved on a stand or in a frame follows the carriage's level. */
final class SavedGearScalingTest {

    private static final long SEED = 42L;
    private static final int CARRIAGE = 900;
    private static final int DEEP_TIER = 60;
    private static final BlockPos CELL = new BlockPos(3, 1, 2);
    /** ArmorItems order: feet, legs, chest, head. */
    private static final int CHEST = 2;

    private static RegistryAccess registries;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static CompoundTag saved(ItemStack stack) {
        return (CompoundTag) stack.save(registries);
    }

    /** A stand saved wearing {@code chest}, its other slots empty. */
    private static CompoundTag stand(ItemStack chest) {
        ListTag armor = new ListTag();
        for (int i = 0; i < 4; i++) armor.add(i == CHEST ? saved(chest) : new CompoundTag());
        ListTag hands = new ListTag();
        hands.add(new CompoundTag());
        hands.add(new CompoundTag());
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", "minecraft:armor_stand");
        nbt.put("ArmorItems", armor);
        nbt.put("HandItems", hands);
        return nbt;
    }

    private static CompoundTag frame(ItemStack item) {
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", "minecraft:item_frame");
        nbt.put("Item", saved(item));
        return nbt;
    }

    private static CompoundTag scaled(CompoundTag entityNbt, int tier) {
        return SavedGearScaling.scaled(entityNbt, registries, SEED, CARRIAGE, CELL, tier);
    }

    private static ItemStack chestOf(CompoundTag standNbt) {
        return ItemStack.parse(registries, standNbt.getList("ArmorItems", Tag.TAG_COMPOUND).getCompound(CHEST))
            .orElseThrow();
    }

    private static double armour(ItemStack stack) {
        return stack.getAttributeModifiers().modifiers().stream()
            .filter(e -> e.attribute().is(Attributes.ARMOR))
            .map(ItemAttributeModifiers.Entry::modifier).findFirst().orElseThrow().amount();
    }

    private static double vanillaArmour(Item item) {
        return armour(new ItemStack(item));
    }

    private static CompoundTag scaledAt(CompoundTag entityNbt, int carriage) {
        return SavedGearScaling.scaled(entityNbt, registries, SEED, carriage, CELL, DEEP_TIER);
    }

    @Test
    @DisplayName("a piece's level runs from 0 up to the carriage's own")
    void rolledTierBounds() {
        assertEquals(0, SavedGearScaling.rolledTier(DEEP_TIER, 0.0));
        assertEquals(DEEP_TIER, SavedGearScaling.rolledTier(DEEP_TIER, 0.9999999));
        assertEquals(0, SavedGearScaling.rolledTier(0, 0.9));
        for (int i = 0; i < 1000; i++) {
            int rolled = SavedGearScaling.rolledTier(DEEP_TIER, i / 1000.0);
            assertTrue(rolled >= 0 && rolled <= DEEP_TIER, "rolled " + rolled);
        }
    }

    @Test
    @DisplayName("most pieces come out well below the carriage's level")
    void rolledTierLeansLow() {
        assertTrue(SavedGearScaling.rolledTier(DEEP_TIER, 0.5) <= DEEP_TIER / 3);
        int atLeastHalf = 0;
        for (int i = 0; i < 1000; i++) {
            if (SavedGearScaling.rolledTier(DEEP_TIER, i / 1000.0) >= DEEP_TIER / 2) atLeastHalf++;
        }
        assertTrue(atLeastHalf < 400, atLeastHalf + " of 1000 reached half the level");
        assertTrue(atLeastHalf > 100, atLeastHalf + " of 1000 reached half the level");
    }

    @Test
    @DisplayName("the deeper the carriage, the wider the spread of levels")
    void spreadGrowsWithDepth() {
        assertTrue(SavedGearScaling.rolledTier(100, 0.95) - SavedGearScaling.rolledTier(100, 0.05)
            > SavedGearScaling.rolledTier(10, 0.95) - SavedGearScaling.rolledTier(10, 0.05));
    }

    @Test
    @DisplayName("deep in the run the same chestplate varies from stand to stand, some far above plain")
    void savedArmourVariesDeepInTheRun() {
        double plain = vanillaArmour(Items.LEATHER_CHESTPLATE);
        java.util.Set<Double> seen = new java.util.HashSet<>();
        double best = 0;
        for (int carriage = CARRIAGE; carriage < CARRIAGE + 200; carriage++) {
            ItemStack chest = chestOf(scaledAt(stand(new ItemStack(Items.LEATHER_CHESTPLATE)), carriage));
            assertTrue(chest.getMaxDamage() >= new ItemStack(Items.LEATHER_CHESTPLATE).getMaxDamage());
            seen.add(armour(chest));
            best = Math.max(best, armour(chest));
        }
        assertTrue(seen.size() > 20, "only " + seen.size() + " different armour values");
        // The best of 200 sits near the level's full bonus (0.10 a level).
        assertTrue(best > plain + 3.0, "best armour was " + best);
    }

    @Test
    @DisplayName("gear saved with an editor roll on it is rolled afresh, not on top of that roll")
    void editorRollIsReplaced() {
        CompoundTag onceDeep = scaled(stand(new ItemStack(Items.LEATHER_CHESTPLATE)), DEEP_TIER);
        CompoundTag twiceDeep = scaled(onceDeep, DEEP_TIER);
        assertEquals(armour(chestOf(onceDeep)), armour(chestOf(twiceDeep)), 1.0e-9);
    }

    @Test
    @DisplayName("the same stand in the same carriage always gets the same gear")
    void repeatable() {
        CompoundTag a = scaled(stand(new ItemStack(Items.IRON_CHESTPLATE)), DEEP_TIER);
        CompoundTag b = scaled(stand(new ItemStack(Items.IRON_CHESTPLATE)), DEEP_TIER);
        assertEquals(a, b);
    }

    @Test
    @DisplayName("each slot and each carriage seeds its own roll")
    void seedsDiffer() {
        long base = SavedGearScaling.seedFor(SEED, CARRIAGE, CELL, 0);
        assertNotEquals(base, SavedGearScaling.seedFor(SEED, CARRIAGE, CELL, 1));
        assertNotEquals(base, SavedGearScaling.seedFor(SEED, CARRIAGE + 1, CELL, 0));
        assertNotEquals(base, SavedGearScaling.seedFor(SEED, CARRIAGE, CELL.above(), 0));
    }

    @Test
    @DisplayName("the name, enchant glint and wear the author saved are kept")
    void keepsWhatTheAuthorSaved() {
        ItemStack saved = new ItemStack(Items.LEATHER_CHESTPLATE);
        saved.set(DataComponents.CUSTOM_NAME, Component.literal("Glory of Magic Stopper"));
        saved.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        saved.setDamageValue(10);
        ItemStack chest = chestOf(scaled(stand(saved), DEEP_TIER));
        assertEquals(Items.LEATHER_CHESTPLATE, chest.getItem());
        assertEquals("Glory of Magic Stopper", chest.getHoverName().getString());
        assertEquals(Boolean.TRUE, chest.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE));
        assertTrue(chest.isDamaged());
    }

    @Test
    @DisplayName("at level 0 the gear is exactly as saved")
    void levelZeroIsUntouched() {
        CompoundTag nbt = stand(new ItemStack(Items.LEATHER_CHESTPLATE));
        assertSame(nbt, scaled(nbt, 0));
    }

    @Test
    @DisplayName("the template's own tag is never written to")
    void inputIsNotMutated() {
        CompoundTag nbt = stand(new ItemStack(Items.LEATHER_CHESTPLATE));
        CompoundTag before = nbt.copy();
        CompoundTag out = scaled(nbt, DEEP_TIER);
        assertEquals(before, nbt);
        assertNotSame(nbt, out);
    }

    @Test
    @DisplayName("a sword in an item frame scales; a diamond in one is left alone")
    void framesScaleGearOnly() {
        CompoundTag sword = frame(new ItemStack(Items.IRON_SWORD));
        assertNotSame(sword, scaled(sword, DEEP_TIER));
        CompoundTag diamond = frame(new ItemStack(Items.DIAMOND));
        assertSame(diamond, scaled(diamond, DEEP_TIER));
    }

    @Test
    @DisplayName("an empty stand and other entities are left alone")
    void nothingToScale() {
        CompoundTag zombie = new CompoundTag();
        zombie.putString("id", "minecraft:zombie");
        assertSame(zombie, scaled(zombie, DEEP_TIER));
        CompoundTag bare = new CompoundTag();
        bare.putString("id", "minecraft:armor_stand");
        assertSame(bare, scaled(bare, DEEP_TIER));
        // Every slot the empty compound, as vanilla saves a stand wearing nothing.
        ListTag armor = new ListTag();
        for (int i = 0; i < 4; i++) armor.add(new CompoundTag());
        CompoundTag empty = bare.copy();
        empty.put("ArmorItems", armor);
        assertSame(empty, scaled(empty, DEEP_TIER));
    }
}
