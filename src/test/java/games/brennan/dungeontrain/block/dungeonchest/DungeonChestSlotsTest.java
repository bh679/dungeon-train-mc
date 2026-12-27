package games.brennan.dungeontrain.block.dungeonchest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonChestSlotsTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static boolean takes(DungeonChestSlots.Kind kind, Item item) {
        return DungeonChestSlots.accepts(kind, new ItemStack(item));
    }

    @Test
    void layoutIsArmourWeaponsToolsThenKeys() {
        assertEquals(12, DungeonChestSlots.BASE);
        assertEquals(48, DungeonChestSlots.SIZE);
        assertEquals(DungeonChestSlots.Kind.HELMET, DungeonChestSlots.kind(0));
        assertEquals(DungeonChestSlots.Kind.BOOTS, DungeonChestSlots.kind(3));
        assertEquals(DungeonChestSlots.Kind.WEAPON, DungeonChestSlots.kind(4));
        assertEquals(DungeonChestSlots.Kind.WEAPON, DungeonChestSlots.kind(5));
        assertEquals(DungeonChestSlots.Kind.HOE, DungeonChestSlots.kind(8));
        assertEquals(DungeonChestSlots.Kind.TRIAL_KEY, DungeonChestSlots.kind(9));
        assertEquals(DungeonChestSlots.Kind.OMINOUS_KEY, DungeonChestSlots.kind(10));
        assertEquals(DungeonChestSlots.Kind.DUNGEON_KEY, DungeonChestSlots.kind(11));
        assertTrue(DungeonChestSlots.isKeySlot(11));
        assertFalse(DungeonChestSlots.isKeySlot(12));
    }

    @Test
    void everyFurtherSetHasTheFirstOnesSlots() {
        assertEquals(-1, DungeonChestSlots.set(9));
        int next = DungeonChestSlots.BASE;
        for (int set = 0; set < DungeonChestSets.MAX; set++) {
            for (int column = 0; column < DungeonChestSlots.SET_SIZE; column++) {
                int index = DungeonChestSlots.index(set, column);
                assertEquals(set == 0 ? column : next++, index);
                assertEquals(set, DungeonChestSlots.set(index));
                assertEquals(column, DungeonChestSlots.column(index));
                assertEquals(DungeonChestSlots.kind(column), DungeonChestSlots.kind(index));
                assertEquals(column < 4, DungeonChestSlots.isArmour(index));
            }
        }
        assertEquals(DungeonChestSlots.SIZE, next);
    }

    @Test
    void everySlotHasAHoverLabel() throws IOException {
        JsonObject lang;
        try (var in = DungeonChestSlotsTest.class.getResourceAsStream("/assets/dungeontrain/lang/en_us.json")) {
            lang = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        for (DungeonChestSlots.Kind kind : DungeonChestSlots.Kind.values()) {
            assertTrue(lang.has(DungeonChestSlots.labelKey(kind)), DungeonChestSlots.labelKey(kind));
        }
        assertTrue(lang.has(DungeonChestSlots.EMERALD_LABEL_KEY));
    }

    @Test
    void eachArmourSlotTakesOnlyItsOwnPiece() {
        assertTrue(takes(DungeonChestSlots.Kind.HELMET, Items.DIAMOND_HELMET));
        assertTrue(takes(DungeonChestSlots.Kind.HELMET, Items.TURTLE_HELMET));
        assertFalse(takes(DungeonChestSlots.Kind.HELMET, Items.DIAMOND_BOOTS));
        assertTrue(takes(DungeonChestSlots.Kind.CHESTPLATE, Items.NETHERITE_CHESTPLATE));
        assertFalse(takes(DungeonChestSlots.Kind.CHESTPLATE, Items.IRON_LEGGINGS));
        assertTrue(takes(DungeonChestSlots.Kind.LEGGINGS, Items.IRON_LEGGINGS));
        assertTrue(takes(DungeonChestSlots.Kind.BOOTS, Items.LEATHER_BOOTS));
        assertFalse(takes(DungeonChestSlots.Kind.BOOTS, Items.STONE));
    }

    @Test
    void noSlotTakesElytraThoughTheyAreStillWorn() {
        for (DungeonChestSlots.Kind kind : DungeonChestSlots.Kind.values()) {
            assertFalse(takes(kind, Items.ELYTRA), kind.toString());
        }
        assertTrue(DungeonChestSlots.wornIn(new ItemStack(Items.ELYTRA), EquipmentSlot.CHEST));
    }

    @Test
    void weaponSlotsTakeWeaponsShieldsArrowsAndTotems() {
        for (Item item : List.of(Items.IRON_SWORD, Items.DIAMOND_AXE, Items.TRIDENT, Items.MACE, Items.BOW,
                Items.CROSSBOW, Items.ARROW, Items.SPECTRAL_ARROW, Items.TIPPED_ARROW, Items.SHIELD,
                Items.TOTEM_OF_UNDYING)) {
            assertTrue(takes(DungeonChestSlots.Kind.WEAPON, item), item.toString());
        }
        for (Item item : List.of(Items.IRON_PICKAXE, Items.STONE_SHOVEL, Items.WOODEN_HOE, Items.DIAMOND_HELMET,
                Items.BREAD, Items.TRIAL_KEY)) {
            assertFalse(takes(DungeonChestSlots.Kind.WEAPON, item), item.toString());
        }
    }

    @Test
    void toolSlotsTakeOnlyTheirTool() {
        assertTrue(takes(DungeonChestSlots.Kind.PICKAXE, Items.NETHERITE_PICKAXE));
        assertFalse(takes(DungeonChestSlots.Kind.PICKAXE, Items.IRON_SHOVEL));
        assertTrue(takes(DungeonChestSlots.Kind.SHOVEL, Items.WOODEN_SHOVEL));
        assertFalse(takes(DungeonChestSlots.Kind.SHOVEL, Items.IRON_SWORD));
        assertTrue(takes(DungeonChestSlots.Kind.HOE, Items.GOLDEN_HOE));
        assertFalse(takes(DungeonChestSlots.Kind.HOE, Items.IRON_AXE));
    }

    @Test
    void eachKeySlotTakesOnlyItsOwnKey() {
        assertTrue(takes(DungeonChestSlots.Kind.TRIAL_KEY, Items.TRIAL_KEY));
        assertFalse(takes(DungeonChestSlots.Kind.TRIAL_KEY, Items.OMINOUS_TRIAL_KEY));
        assertTrue(takes(DungeonChestSlots.Kind.OMINOUS_KEY, Items.OMINOUS_TRIAL_KEY));
        assertFalse(takes(DungeonChestSlots.Kind.OMINOUS_KEY, Items.TRIAL_KEY));
        assertEquals("dungeontrain:dungeon_trial_key", DungeonChestSlots.KEY_IDS.get(2));
        assertFalse(takes(DungeonChestSlots.Kind.DUNGEON_KEY, Items.TRIAL_KEY));
        assertEquals(3, DungeonChestSlots.KEY_IDS.size());
        assertFalse(takes(DungeonChestSlots.Kind.TRIAL_KEY, Items.TRIPWIRE_HOOK));
        assertFalse(takes(DungeonChestSlots.Kind.TRIAL_KEY, Items.EMERALD));
    }

    @Test
    void emptyFitsAnywhere() {
        for (int i = 0; i < DungeonChestSlots.SIZE; i++) {
            assertTrue(DungeonChestSlots.accepts(i, ItemStack.EMPTY));
        }
    }

    @Test
    void spearsAreWeaponsByTheVanillaSpearsTag() {
        assertEquals("minecraft:spears", DungeonChestSlots.SPEARS.location().toString());
    }
}
