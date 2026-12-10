package games.brennan.dungeontrain.echo;

import games.brennan.dungeontrain.item.NestedItems;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A container holding a flagged item is held on the echo, however deep the item is packed. */
class HackedEchoNestedTest {

    private static final Function<ItemStack, IItemHandler> NO_HANDLER = s -> null;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void flagDiamondSwords() {
        HackedEchoItems.installKeyFunction(s -> s.is(Items.DIAMOND_SWORD) ? Optional.of("k") : Optional.empty());
    }

    @AfterEach
    void reset() {
        HackedEchoItems.installKeyFunction(null);
    }

    private static ItemStack flagged() {
        return new ItemStack(Items.DIAMOND_SWORD);
    }

    @Test
    void depthOneShulkerAndBundle() {
        assertTrue(HackedEchoItems.holdsFlagged(shulker(flagged()), NO_HANDLER));
        assertTrue(HackedEchoItems.holdsFlagged(bundle(flagged()), NO_HANDLER));
    }

    @Test
    void depthTwoBundleInShulker() {
        assertTrue(HackedEchoItems.holdsFlagged(shulker(bundle(flagged())), NO_HANDLER));
    }

    @Test
    void depthFive() {
        ItemStack stack = flagged();
        for (int i = 0; i < 5; i++) stack = bundle(stack);
        assertTrue(HackedEchoItems.holdsFlagged(stack, NO_HANDLER));
    }

    @Test
    void insideABackpackItemHandler() {
        ItemStackHandler inside = new ItemStackHandler(3);
        inside.setStackInSlot(2, shulker(flagged()));
        Function<ItemStack, IItemHandler> handlerOf = s -> s.is(Items.LEATHER) ? inside : null;
        assertTrue(HackedEchoItems.holdsFlagged(new ItemStack(Items.LEATHER), handlerOf));
        assertTrue(HackedEchoItems.holdsFlagged(bundle(new ItemStack(Items.LEATHER)), handlerOf));
    }

    @Test
    void nestingPastTheCapIsHeld() {
        ItemStack stack = new ItemStack(Items.BREAD);
        for (int i = 0; i <= NestedItems.MAX_DEPTH + 1; i++) stack = bundle(stack);
        assertTrue(HackedEchoItems.holdsFlagged(stack, NO_HANDLER));
    }

    @Test
    void unflaggedNestingIsReleased() {
        ItemStack stack = new ItemStack(Items.IRON_SWORD);
        for (int i = 0; i < 5; i++) stack = bundle(stack);
        assertFalse(HackedEchoItems.holdsFlagged(shulker(stack), NO_HANDLER));
        assertFalse(HackedEchoItems.holdsFlagged(shulker(), NO_HANDLER));
        assertFalse(HackedEchoItems.holdsFlagged(ItemStack.EMPTY, NO_HANDLER));
    }

    @Test
    void aCheckThatThrowsHoldsTheContainer() {
        Function<ItemStack, IItemHandler> broken = s -> {
            throw new IllegalStateException("broken handler");
        };
        assertTrue(HackedEchoItems.holdsFlagged(new ItemStack(Items.LEATHER), broken));
    }

    @Test
    void theFlaggedItemItselfIsNotNested() {
        assertFalse(HackedEchoItems.holdsFlagged(flagged(), NO_HANDLER));
    }

    private static ItemStack shulker(ItemStack... contents) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(contents)));
        return box;
    }

    private static ItemStack bundle(ItemStack... contents) {
        ItemStack bag = new ItemStack(Items.BUNDLE);
        bag.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(contents)));
        return bag;
    }
}
