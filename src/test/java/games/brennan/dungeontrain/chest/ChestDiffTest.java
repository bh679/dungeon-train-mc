package games.brennan.dungeontrain.chest;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What may change in an Ender Chest while its screen is open, and what is put back. */
final class ChestDiffTest {

    private static final ItemStack NONE = ItemStack.EMPTY;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack bread(int n) {
        return new ItemStack(Items.BREAD, n);
    }

    private static ItemStack sword() {
        return new ItemStack(Items.NETHERITE_SWORD);
    }

    private static ItemStack box(ItemStack... inside) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(Arrays.asList(inside)));
        return box;
    }

    private static ItemStack marked(ItemStack stack) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put("dungeontrain_verified", new CompoundTag()));
        return stack;
    }

    private static void assertChest(List<ItemStack> expected, ChestDiff.Repair r) {
        assertTrue(ItemStack.listMatches(expected, r.chest()), expected + " != " + r.chest());
    }

    private static void assertFine(List<ItemStack> copy, List<ItemStack> live, List<ItemStack> before, List<ItemStack> after) {
        ChestDiff.Repair r = ChestDiff.repairOpen(copy, live, before, after);
        assertTrue(r.isClean(), "stripped " + r.stripped());
        assertChest(live, r);
    }

    @Test
    @DisplayName("sorting, stacking and splitting pass")
    void rearranged() {
        assertFine(List.of(bread(5), sword(), bread(7)), List.of(sword(), bread(12), NONE), List.of(), List.of());
        assertFine(List.of(bread(12), NONE), List.of(bread(4), bread(8)), List.of(), List.of());
        assertFine(List.of(box(sword()), NONE), List.of(NONE, box(sword())), List.of(), List.of());
    }

    @Test
    @DisplayName("what the player had to hand may go in, and anything may come out")
    void movedByThePlayer() {
        assertFine(List.of(bread(5), NONE), List.of(bread(9), sword()), List.of(bread(4), sword()), List.of());
        assertFine(List.of(sword(), bread(5)), List.of(NONE, bread(1)), List.of(), List.of());
        assertFine(List.of(sword(), NONE), List.of(box(sword()), NONE), List.of(box(sword())), List.of(sword()));
    }

    @Test
    @DisplayName("what nobody put there comes out, and the rest stays as the player has it")
    void slippedIn() {
        ChestDiff.Repair r = ChestDiff.repairOpen(List.of(bread(5), NONE, NONE), List.of(NONE, bread(5), sword()), List.of(), List.of());
        assertChest(List.of(NONE, bread(5), NONE), r);
        assertEquals(1, r.stripped().size());
        assertEquals(2, r.stripped().get(0).slot());
        // Only the part of a stack that came from nowhere.
        assertChest(List.of(bread(6)), ChestDiff.repairOpen(List.of(bread(5)), List.of(bread(64)), List.of(bread(1)), List.of()));
    }

    @Test
    @DisplayName("the player's own deposit of the same moment is kept")
    void depositBesideAnEdit() {
        ChestDiff.Repair r = ChestDiff.repairOpen(List.of(NONE, NONE), List.of(bread(3), sword()), List.of(bread(3)), List.of());
        assertChest(List.of(bread(3), NONE), r);
    }

    @Test
    @DisplayName("a swapped item comes back, unless the player took it out")
    void replaced() {
        ItemStack forged = marked(sword());
        ChestDiff.Repair r = ChestDiff.repairOpen(List.of(sword(), NONE), List.of(forged, NONE), List.of(), List.of());
        assertChest(List.of(sword(), NONE), r);
        assertEquals(1, r.restored().size());
        ChestDiff.Repair taken = ChestDiff.repairOpen(List.of(sword(), NONE), List.of(forged, NONE), List.of(), List.of(sword()));
        assertChest(List.of(NONE, NONE), taken);
    }

    @Test
    @DisplayName("one of several same stacks comes back to its own slot, and no slot is overfilled")
    void sameStacks() {
        List<ItemStack> copy = List.of(bread(64), bread(64), bread(64), NONE);
        assertChest(copy, ChestDiff.repairOpen(copy, List.of(sword(), bread(64), bread(64), NONE), List.of(), List.of()));
        // Its slot was filled again in the same moment: what does not fit there goes elsewhere.
        ChestDiff.Repair r = ChestDiff.repairOpen(List.of(bread(64), bread(10)), List.of(bread(10), sword()), List.of(), List.of());
        assertChest(List.of(bread(64), bread(10)), r);
    }

    @Test
    @DisplayName("a forged mark and a changed box count as another item")
    void changedInside() {
        assertEquals(1, ChestDiff.repairOpen(List.of(box(sword())), List.of(box(sword(), sword())), List.of(), List.of()).stripped().size());
        assertEquals(1, ChestDiff.repairOpen(List.of(sword()), List.of(marked(sword())), List.of(sword()), List.of(sword())).stripped().size());
    }

    @Test
    @DisplayName("the slots that differ, whatever the sizes")
    void differing() {
        List<ChestDiff.Placed> d = ChestDiff.differing(List.of(bread(5), sword(), bread(1)), List.of(bread(5), NONE));
        assertEquals(List.of(1, 2), d.stream().map(ChestDiff.Placed::slot).toList());
    }
}
