package games.brennan.dungeontrain.player;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a new run leaves in an Ender Chest that held things before perks. */
class EnderChestKeepTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack of(Item item, int count) {
        return new ItemStack(item, count);
    }

    private static ItemStack box(ItemStack... inside) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(inside)));
        return box;
    }

    private static void same(List<ItemStack> expected, List<ItemStack> actual) {
        assertTrue(ItemStack.listMatches(expected, actual), () -> "expected " + expected + " but got " + actual);
    }

    @Test
    @DisplayName("An untouched chest stays whole, slot for slot")
    void untouched() {
        List<ItemStack> chest = List.of(of(Items.DIAMOND, 5), ItemStack.EMPTY, box(of(Items.EMERALD, 7), ItemStack.EMPTY, of(Items.DIRT, 2)));
        EnderChestKeep keep = EnderChestKeep.of(chest, chest);
        same(chest, keep.kept());
        assertTrue(keep.lost().isEmpty());
    }

    @Test
    @DisplayName("What was added goes: new kinds, and more of an old kind")
    void addedGoes() {
        EnderChestKeep keep = EnderChestKeep.of(
            List.of(of(Items.DIAMOND, 9), of(Items.EMERALD, 4), of(Items.DIAMOND, 2)), List.of(of(Items.DIAMOND, 5)));
        same(List.of(of(Items.DIAMOND, 5), ItemStack.EMPTY, ItemStack.EMPTY), keep.kept());
        same(List.of(of(Items.DIAMOND, 4), of(Items.EMERALD, 4), of(Items.DIAMOND, 2)), keep.lost());
        assertEquals(5, keep.keptCount());
    }

    @Test
    @DisplayName("A worn, renamed item is still the old one")
    void changedItemStays() {
        ItemStack worn = of(Items.DIAMOND_SWORD, 1);
        worn.setDamageValue(300);
        worn.set(DataComponents.CUSTOM_NAME, Component.literal("Bob"));
        EnderChestKeep keep = EnderChestKeep.of(List.of(worn), List.of(of(Items.DIAMOND_SWORD, 1)));
        same(List.of(worn), keep.kept());
    }

    @Test
    @DisplayName("A new one of the same kind never pushes the old one out, wherever it lies")
    void oldOneFirst() {
        ItemStack old = of(Items.DIAMOND_SWORD, 1);
        old.set(DataComponents.CUSTOM_NAME, Component.literal("Bob"));
        ItemStack fresh = of(Items.DIAMOND_SWORD, 1);
        EnderChestKeep keep = EnderChestKeep.of(List.of(fresh, old), List.of(old));
        same(List.of(ItemStack.EMPTY, old), keep.kept());
        same(List.of(fresh), keep.lost());
    }

    @Test
    @DisplayName("A shulker box stays, what was put in it goes")
    void boxContents() {
        List<ItemStack> older = List.of(box(of(Items.DIAMOND, 3)));
        EnderChestKeep keep = EnderChestKeep.of(List.of(box(of(Items.EMERALD, 64), of(Items.DIAMOND, 3))), older);
        same(List.of(box(ItemStack.EMPTY, of(Items.DIAMOND, 3))), keep.kept());
        same(List.of(of(Items.EMERALD, 64)), keep.lost());
    }

    @Test
    @DisplayName("Old items may move in and out of boxes")
    void movedBetweenBoxes() {
        EnderChestKeep keep = EnderChestKeep.of(List.of(box(), of(Items.DIAMOND, 3)), List.of(box(of(Items.DIAMOND, 3))));
        assertTrue(keep.lost().isEmpty());
    }

    @Test
    @DisplayName("A new box goes with everything new in it")
    void newBoxGoes() {
        EnderChestKeep keep = EnderChestKeep.of(List.of(box(of(Items.EMERALD, 3))), List.of(of(Items.DIRT, 1)));
        assertEquals(0, keep.keptCount());
    }

    @Test
    @DisplayName("A new box stays for the old items moved into it, with only those")
    void oldItemsInANewBox() {
        EnderChestKeep keep = EnderChestKeep.of(
            List.of(box(of(Items.EMERALD, 2), of(Items.DIAMOND, 3))), List.of(of(Items.DIAMOND, 3)));
        same(List.of(box(ItemStack.EMPTY, of(Items.DIAMOND, 3))), keep.kept());
        same(List.of(of(Items.EMERALD, 2)), keep.lost());
    }

    @Test
    @DisplayName("A new loose item never pushes out an old one in a box that was added to")
    void oldOneInAChangedBoxFirst() {
        ItemStack old = of(Items.DIAMOND_SWORD, 1);
        old.set(DataComponents.CUSTOM_NAME, Component.literal("Bob"));
        ItemStack fresh = of(Items.DIAMOND_SWORD, 1);
        EnderChestKeep keep = EnderChestKeep.of(List.of(fresh, box(old, of(Items.DIRT, 1))), List.of(box(old)));
        same(List.of(ItemStack.EMPTY, box(old)), keep.kept());
    }

    @Test
    @DisplayName("What stays and what goes add up to what was there")
    void nothingUnaccountedFor() {
        List<ItemStack> chest = List.of(of(Items.DIAMOND, 9), box(of(Items.DIAMOND, 4), of(Items.EMERALD, 3)), box(of(Items.DIRT, 5)));
        EnderChestKeep keep = EnderChestKeep.of(chest, List.of(of(Items.DIAMOND, 11)));
        for (Item item : List.of(Items.DIAMOND, Items.EMERALD, Items.DIRT, Items.SHULKER_BOX)) {
            assertEquals(count(chest, item), count(keep.kept(), item) + count(keep.lost(), item), item.toString());
        }
        assertEquals(11, count(keep.kept(), Items.DIAMOND));
    }

    private static int count(List<ItemStack> stacks, Item item) {
        int n = 0;
        for (ItemStack stack : stacks) {
            if (stack.is(item)) n += stack.getCount();
            ItemContainerContents in = stack.get(DataComponents.CONTAINER);
            if (in != null) n += count(in.stream().toList(), item);
        }
        return n;
    }

    @Test
    @DisplayName("Bundles are judged like boxes")
    void bundles() {
        ItemStack older = new ItemStack(Items.BUNDLE);
        older.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(of(Items.DIAMOND, 1))));
        ItemStack now = new ItemStack(Items.BUNDLE);
        now.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(of(Items.EMERALD, 2), of(Items.DIAMOND, 1))));
        EnderChestKeep keep = EnderChestKeep.of(List.of(now), List.of(older));
        same(List.of(older), keep.kept());
        same(List.of(of(Items.EMERALD, 2)), keep.lost());
    }

    @Test
    @DisplayName("It never grows: what stayed is all the next run can keep")
    void neverGrows() {
        List<ItemStack> after = EnderChestKeep.of(List.of(of(Items.DIAMOND, 2)), List.of(of(Items.DIAMOND, 5))).older();
        assertEquals(2, EnderChestKeep.of(List.of(of(Items.DIAMOND, 64)), after).keptCount());
    }

    @Test
    @DisplayName("Nor by putting old items in new boxes: the box is not old the next time")
    void newBoxesDoNotPileUp() {
        EnderChestKeep first = EnderChestKeep.of(List.of(box(of(Items.DIAMOND, 3))), List.of(of(Items.DIAMOND, 3)));
        EnderChestKeep second = EnderChestKeep.of(List.of(first.kept().get(0), box()), first.older());
        same(List.of(box(of(Items.DIAMOND, 3)), ItemStack.EMPTY), second.kept());
        EnderChestKeep emptied = EnderChestKeep.of(List.of(box(), of(Items.DIAMOND, 3)), first.older());
        same(List.of(ItemStack.EMPTY, of(Items.DIAMOND, 3)), emptied.kept());
    }

    @Test
    @DisplayName("An old box and what is in it are both still old the next time")
    void oldBoxStaysOld() {
        List<ItemStack> chest = List.of(box(of(Items.DIAMOND, 3)));
        List<ItemStack> next = EnderChestKeep.of(chest, EnderChestKeep.of(chest, chest).older()).kept();
        same(chest, next);
        same(List.of(box(), of(Items.DIAMOND, 3)),
            EnderChestKeep.of(List.of(box(), of(Items.DIAMOND, 3)), EnderChestKeep.of(chest, chest).older()).kept());
    }
}
