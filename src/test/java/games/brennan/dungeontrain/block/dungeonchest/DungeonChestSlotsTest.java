package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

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
    void layoutIsArmourWeaponsToolsThenKey() {
        assertEquals(10, DungeonChestSlots.SIZE);
        assertEquals(DungeonChestSlots.Kind.HELMET, DungeonChestSlots.kind(0));
        assertEquals(DungeonChestSlots.Kind.BOOTS, DungeonChestSlots.kind(3));
        assertEquals(DungeonChestSlots.Kind.WEAPON, DungeonChestSlots.kind(4));
        assertEquals(DungeonChestSlots.Kind.WEAPON, DungeonChestSlots.kind(5));
        assertEquals(DungeonChestSlots.Kind.HOE, DungeonChestSlots.kind(8));
        assertEquals(DungeonChestSlots.Kind.KEY, DungeonChestSlots.kind(DungeonChestSlots.KEY_SLOT));
    }

    @Test
    void eachArmourSlotTakesOnlyItsOwnPiece() {
        assertTrue(takes(DungeonChestSlots.Kind.HELMET, Items.DIAMOND_HELMET));
        assertTrue(takes(DungeonChestSlots.Kind.HELMET, Items.TURTLE_HELMET));
        assertFalse(takes(DungeonChestSlots.Kind.HELMET, Items.DIAMOND_BOOTS));
        assertTrue(takes(DungeonChestSlots.Kind.CHESTPLATE, Items.NETHERITE_CHESTPLATE));
        assertTrue(takes(DungeonChestSlots.Kind.CHESTPLATE, Items.ELYTRA));
        assertFalse(takes(DungeonChestSlots.Kind.CHESTPLATE, Items.IRON_LEGGINGS));
        assertTrue(takes(DungeonChestSlots.Kind.LEGGINGS, Items.IRON_LEGGINGS));
        assertTrue(takes(DungeonChestSlots.Kind.BOOTS, Items.LEATHER_BOOTS));
        assertFalse(takes(DungeonChestSlots.Kind.BOOTS, Items.STONE));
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
    void keySlotTakesVaultKeysOnly() {
        assertTrue(takes(DungeonChestSlots.Kind.KEY, Items.TRIAL_KEY));
        assertTrue(takes(DungeonChestSlots.Kind.KEY, Items.OMINOUS_TRIAL_KEY));
        assertTrue(DungeonChestSlots.KEY_IDS.contains("dungeontrain:dungeon_trial_key"));
        assertFalse(takes(DungeonChestSlots.Kind.KEY, Items.TRIPWIRE_HOOK));
        assertFalse(takes(DungeonChestSlots.Kind.KEY, Items.IRON_SWORD));
    }

    @Test
    void emptyFitsAnywhere() {
        for (int i = 0; i < DungeonChestSlots.SIZE; i++) {
            assertTrue(DungeonChestSlots.accepts(i, ItemStack.EMPTY));
        }
    }
}
