package games.brennan.dungeontrain.trader.consign;

import net.minecraft.SharedConstants;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PeekContentsTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack box(int slot, ItemStack in) {
        NonNullList<ItemStack> slots = NonNullList.withSize(27, ItemStack.EMPTY);
        slots.set(slot, in);
        ItemStack box = new ItemStack(Items.RED_SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(slots));
        return box;
    }

    @Test
    void aShulkerShowsItsSlotsWhereTheyAre() {
        List<ItemStack> slots = PeekContents.slots(box(13, new ItemStack(Items.DIAMOND_SWORD)));
        assertEquals(27, slots.size());
        assertTrue(slots.get(0).isEmpty(), "a gap stays a gap");
        assertTrue(slots.get(13).is(Items.DIAMOND_SWORD));
    }

    @Test
    void anEmptyBoxOpensEmpty() {
        ItemStack empty = new ItemStack(Items.SHULKER_BOX);
        empty.set(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        assertTrue(PeekContents.canOpen(empty));
        assertEquals(27, PeekContents.slots(empty).size());
        assertTrue(PeekContents.slots(empty).stream().allMatch(ItemStack::isEmpty));
    }

    @Test
    void aBundleShowsWhatItHolds() {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS,
            new BundleContents(List.of(new ItemStack(Items.APPLE, 3), new ItemStack(Items.ARROW, 8))));
        List<ItemStack> slots = PeekContents.slots(bundle);
        assertEquals(2, slots.size());
        assertEquals(8, slots.stream().filter(s -> s.is(Items.ARROW)).findFirst().orElseThrow().getCount());
    }

    @Test
    void ordinaryItemsHoldNothingToLookAt() {
        assertFalse(PeekContents.canOpen(new ItemStack(Items.DIAMOND)));
        assertFalse(PeekContents.canOpen(ItemStack.EMPTY));
        assertTrue(PeekContents.slots(new ItemStack(Items.DIAMOND)).isEmpty());
    }

    @Test
    void whatIsShownIsACopy() {
        ItemStack box = box(0, new ItemStack(Items.APPLE, 5));
        PeekContents.slots(box).get(0).setCount(1);
        assertEquals(5, PeekContents.slots(box).get(0).getCount());
    }
}
