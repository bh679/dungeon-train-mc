package games.brennan.dungeontrain.item;

import games.brennan.dungeonperks.perks.item.CosmicAppleHoldings;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Taking Cosmic Apples out of echo gear. A vanilla apple stands in for the Cosmic Apple. */
class CosmicAppleStripTest {

    private static final Predicate<ItemStack> APPLE = s -> s.is(Items.APPLE);
    private static final Function<ItemStack, IItemHandler> NO_HANDLER = s -> null;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void theAppleItselfIsRemoved() {
        assertTrue(CosmicAppleStrip.without(new ItemStack(Items.APPLE, 5), APPLE, NO_HANDLER).isEmpty());
    }

    @Test
    void otherStacksAreReturnedUntouched() {
        ItemStack bread = new ItemStack(Items.BREAD, 3);
        assertSame(bread, CosmicAppleStrip.without(bread, APPLE, NO_HANDLER));
        ItemStack box = shulker(new ItemStack(Items.BREAD));
        assertSame(box, CosmicAppleStrip.without(box, APPLE, NO_HANDLER));
    }

    @Test
    void shulkerKeepsEverythingButTheApples() {
        ItemStack box = shulker(new ItemStack(Items.DIRT, 7), new ItemStack(Items.APPLE, 2));
        ItemStack out = CosmicAppleStrip.without(box, APPLE, NO_HANDLER);
        assertTrue(out.is(Items.SHULKER_BOX));
        List<ItemStack> left = out.get(DataComponents.CONTAINER).nonEmptyStream().toList();
        assertEquals(1, left.size());
        assertTrue(left.get(0).is(Items.DIRT));
        assertEquals(7, left.get(0).getCount());
        assertFalse(CosmicAppleHoldings.holds(out, APPLE, NO_HANDLER));
    }

    @Test
    void originalIsNotMutated() {
        ItemStack box = shulker(new ItemStack(Items.APPLE, 2));
        CosmicAppleStrip.without(box, APPLE, NO_HANDLER);
        assertTrue(CosmicAppleHoldings.holds(box, APPLE, NO_HANDLER));
    }

    @Test
    void bundleInsideShulker() {
        ItemStack bundle = bundle(new ItemStack(Items.APPLE), new ItemStack(Items.STRING, 4));
        ItemStack box = shulker(bundle, new ItemStack(Items.APPLE));
        ItemStack out = CosmicAppleStrip.without(box, APPLE, NO_HANDLER);
        assertFalse(CosmicAppleHoldings.holds(out, APPLE, NO_HANDLER));
        ItemStack innerBundle = out.get(DataComponents.CONTAINER).nonEmptyStream().findFirst().orElseThrow();
        List<ItemStack> inBundle = innerBundle.get(DataComponents.BUNDLE_CONTENTS).itemCopyStream().toList();
        assertEquals(1, inBundle.size());
        assertTrue(inBundle.get(0).is(Items.STRING));
    }

    @Test
    void handlerBackedContainer() {
        ItemStack backpack = new ItemStack(Items.CHEST);
        ItemStackHandler inside = new ItemStackHandler(3);
        inside.setStackInSlot(0, new ItemStack(Items.APPLE, 4));
        inside.setStackInSlot(1, new ItemStack(Items.TORCH, 16));
        // The copy shares the handler here, standing in for a capability backed by the stack's data.
        Function<ItemStack, IItemHandler> lookup = s -> s.is(Items.CHEST) ? inside : null;
        ItemStack out = CosmicAppleStrip.without(backpack, APPLE, lookup);
        assertFalse(out.isEmpty());
        assertTrue(inside.getStackInSlot(0).isEmpty());
        assertTrue(inside.getStackInSlot(1).is(Items.TORCH));
    }

    @Test
    void nestingPastTheLimitDropsTheWholeStack() {
        ItemStack stack = new ItemStack(Items.APPLE);
        for (int i = 0; i <= CosmicAppleHoldings.MAX_DEPTH + 1; i++) stack = shulker(stack);
        assertTrue(CosmicAppleStrip.without(stack, APPLE, NO_HANDLER).isEmpty());
    }

    private static ItemStack shulker(ItemStack... items) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(items)));
        return box;
    }

    private static ItemStack bundle(ItemStack... items) {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(items)));
        return bundle;
    }
}
