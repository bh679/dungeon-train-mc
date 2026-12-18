package games.brennan.dungeontrain.item;

import games.brennan.dungeonperks.perks.item.CosmicAppleHoldings;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Whether something is packed inside a stack: a shulker box, a bundle, or a modded container with an item
 * handler (backpacks), nested ones included. Nesting past {@link #MAX_DEPTH} counts as a match (fails closed),
 * so wrapping can't hide an item. The same walk as {@link CosmicAppleHoldings}, for any target.
 */
public final class NestedItems {

    /** Deepest nesting walked; bundle weight allows about 14 bundles around one item. */
    public static final int MAX_DEPTH = 16;

    private NestedItems() {}

    /** True when something inside {@code stack} (not the stack itself) matches {@code target}, at any depth. */
    public static boolean holdsInside(ItemStack stack, Predicate<ItemStack> target) {
        return holdsInside(stack, target, NestedItems::itemHandler);
    }

    /** {@link #holdsInside(ItemStack, Predicate)} with the item-handler lookup given (tests). */
    public static boolean holdsInside(ItemStack stack, Predicate<ItemStack> target,
                                      Function<ItemStack, IItemHandler> handlerOf) {
        if (stack == null || stack.isEmpty()) return false;
        return walkContents(stack, target, handlerOf, 1);
    }

    private static boolean holds(ItemStack stack, Predicate<ItemStack> target,
                                 Function<ItemStack, IItemHandler> handlerOf, int depth) {
        if (stack == null || stack.isEmpty()) return false;
        if (target.test(stack)) return true;
        return walkContents(stack, target, handlerOf, depth + 1);
    }

    private static boolean walkContents(ItemStack stack, Predicate<ItemStack> target,
                                        Function<ItemStack, IItemHandler> handlerOf, int depth) {
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        IItemHandler handler = handlerOf.apply(stack);
        boolean container = (box != null && box.nonEmptyItems().iterator().hasNext())
            || (bundle != null && !bundle.isEmpty()) || handler != null;
        if (!container) return false;
        if (depth > MAX_DEPTH) return true;
        if (box != null) {
            for (ItemStack inner : box.nonEmptyItems()) {
                if (holds(inner, target, handlerOf, depth)) return true;
            }
        }
        if (bundle != null) {
            for (ItemStack inner : bundle.items()) {
                if (holds(inner, target, handlerOf, depth)) return true;
            }
        }
        if (handler != null) {
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                if (holds(handler.getStackInSlot(slot), target, handlerOf, depth)) return true;
            }
        }
        return false;
    }

    private static IItemHandler itemHandler(ItemStack stack) {
        return stack.getCapability(Capabilities.ItemHandler.ITEM);
    }
}
