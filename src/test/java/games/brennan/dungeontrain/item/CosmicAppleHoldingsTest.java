package games.brennan.dungeontrain.item;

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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The container walk behind the Ender Chest's Cosmic Apple refusal. A vanilla apple stands in for the
 * Cosmic Apple (DT's items aren't registered in a unit test).
 */
class CosmicAppleHoldingsTest {

    private static final Predicate<ItemStack> APPLE = s -> s.is(Items.APPLE);
    private static final Function<ItemStack, IItemHandler> NO_HANDLER = s -> null;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final java.util.function.ToLongFunction<ItemStack> APPLE_POINTS =
            s -> s.is(Items.APPLE) ? 2L * s.getCount() : 0L;

    @Test
    void sumCountsEveryAppleNestedOrNot() {
        assertEquals(6, CosmicAppleHoldings.sum(new ItemStack(Items.APPLE, 3), APPLE_POINTS, NO_HANDLER, 0));
        ItemStack box = shulker(new ItemStack(Items.BREAD), new ItemStack(Items.APPLE, 2));
        assertEquals(4 + 2, CosmicAppleHoldings.sum(bundle(box, new ItemStack(Items.APPLE)), APPLE_POINTS, NO_HANDLER, 0));
        assertEquals(0, CosmicAppleHoldings.sum(shulker(new ItemStack(Items.BREAD)), APPLE_POINTS, NO_HANDLER, 0));
    }

    @Test
    void theAppleItself() {
        assertTrue(CosmicAppleHoldings.holds(new ItemStack(Items.APPLE), APPLE, NO_HANDLER));
        assertFalse(CosmicAppleHoldings.holds(new ItemStack(Items.BREAD), APPLE, NO_HANDLER));
        assertFalse(CosmicAppleHoldings.holds(ItemStack.EMPTY, APPLE, NO_HANDLER));
    }

    @Test
    void shulkerBox() {
        assertFalse(CosmicAppleHoldings.holds(shulker(), APPLE, NO_HANDLER));
        assertFalse(CosmicAppleHoldings.holds(shulker(new ItemStack(Items.BREAD)), APPLE, NO_HANDLER));
        assertTrue(CosmicAppleHoldings.holds(
                shulker(new ItemStack(Items.BREAD), new ItemStack(Items.APPLE, 3)), APPLE, NO_HANDLER));
    }

    @Test
    void bundle() {
        assertFalse(CosmicAppleHoldings.holds(bundle(new ItemStack(Items.BREAD)), APPLE, NO_HANDLER));
        assertTrue(CosmicAppleHoldings.holds(bundle(new ItemStack(Items.APPLE)), APPLE, NO_HANDLER));
    }

    @Test
    void nestedContainers() {
        ItemStack box = shulker(new ItemStack(Items.APPLE));
        assertTrue(CosmicAppleHoldings.holds(bundle(bundle(box)), APPLE, NO_HANDLER));
    }

    @Test
    void deepBundleWrapsStillFindTheApple() {
        ItemStack stack = new ItemStack(Items.APPLE);
        for (int i = 0; i < 14; i++) stack = bundle(stack);
        assertTrue(CosmicAppleHoldings.holds(stack, APPLE, NO_HANDLER));
    }

    @Test
    void nestingPastTheCapFailsClosed() {
        ItemStack stack = new ItemStack(Items.BREAD);
        for (int i = 0; i <= CosmicAppleHoldings.MAX_DEPTH + 1; i++) stack = bundle(stack);
        assertTrue(CosmicAppleHoldings.holds(stack, APPLE, NO_HANDLER));
    }

    @Test
    void ordinaryNestingWithoutAnAppleIsFine() {
        ItemStack stack = new ItemStack(Items.BREAD);
        for (int i = 0; i < 5; i++) stack = bundle(stack);
        assertFalse(CosmicAppleHoldings.holds(stack, APPLE, NO_HANDLER));
    }

    @Test
    void moddedContainerWithItemHandler() {
        ItemStack pouch = new ItemStack(Items.LEATHER);
        ItemStackHandler inside = new ItemStackHandler(2);
        inside.setStackInSlot(1, new ItemStack(Items.APPLE));
        Function<ItemStack, IItemHandler> handlerOf = s -> s.is(Items.LEATHER) ? inside : null;
        assertTrue(CosmicAppleHoldings.holds(pouch, APPLE, handlerOf));
        assertFalse(CosmicAppleHoldings.holds(pouch, APPLE, NO_HANDLER));
    }

    private static ItemStack shulker(ItemStack... items) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(items)));
        return box;
    }

    private static ItemStack bundle(ItemStack... items) {
        ItemStack bag = new ItemStack(Items.BUNDLE);
        bag.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(items)));
        return bag;
    }
}
