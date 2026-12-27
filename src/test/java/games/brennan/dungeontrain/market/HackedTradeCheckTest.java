package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.hack.HackVerified;
import games.brennan.dungeontrain.provenance.HackedItem;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.Unbreakable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HackedTradeCheckTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** Carries the hacked flag (no enchant signal of its own). */
    private static ItemStack flagged() {
        ItemStack s = new ItemStack(Items.NETHERITE_SHOVEL);
        CompoundTag f = new CompoundTag();
        f.putString("id", "test-id");
        CompoundTag root = new CompoundTag();
        root.put(HackedItem.TAG, f);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        return s;
    }

    /** Reads as hacked by its content (unbreakable), without the flag. */
    private static ItemStack unbreakable() {
        ItemStack s = new ItemStack(Items.NETHERITE_PICKAXE);
        s.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        return s;
    }

    private static ItemStack shulkerWith(ItemStack... inside) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(inside)));
        return box;
    }

    @Test
    @DisplayName("Plain items trade; flagged or hacked-by-content items don't")
    void plainAndHacked() {
        assertFalse(HackedTradeCheck.holdsUnverifiedHack(new ItemStack(Items.DIAMOND_SWORD)));
        assertFalse(HackedTradeCheck.holdsUnverifiedHack(ItemStack.EMPTY));
        assertTrue(HackedTradeCheck.holdsUnverifiedHack(flagged()));
        assertTrue(HackedTradeCheck.holdsUnverifiedHack(unbreakable()));
    }

    @Test
    @DisplayName("A verified hacked item trades")
    void verifiedTrades() {
        ItemStack f = flagged();
        HackVerified.mark(f, 7);
        assertFalse(HackedTradeCheck.holdsUnverifiedHack(f));
        ItemStack u = unbreakable();
        HackVerified.mark(u, 8);
        assertFalse(HackedTradeCheck.holdsUnverifiedHack(u));
    }

    @Test
    @DisplayName("A box holding an unverified hacked item is refused, even if the box is verified")
    void insideABox() {
        ItemStack verified = flagged();
        HackVerified.mark(verified, 7);
        assertFalse(HackedTradeCheck.holdsUnverifiedHack(shulkerWith(new ItemStack(Items.DIRT), verified)));
        assertTrue(HackedTradeCheck.holdsUnverifiedHack(shulkerWith(new ItemStack(Items.DIRT), unbreakable())));
        ItemStack outer = shulkerWith(flagged());
        HackVerified.mark(outer, 9);
        assertTrue(HackedTradeCheck.holdsUnverifiedHack(outer));
    }

    @Test
    @DisplayName("Checking never changes the stack")
    void readOnly() {
        ItemStack box = shulkerWith(flagged());
        ItemStack before = box.copy();
        HackedTradeCheck.holdsUnverifiedHack(box);
        assertTrue(ItemStack.isSameItemSameComponents(before, box));
    }
}
