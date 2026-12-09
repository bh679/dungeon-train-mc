package games.brennan.dungeontrain.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Whether a stack is a Cosmic Apple or carries one inside it: a shulker box, a bundle, or a modded
 * container with an item handler, nested ones included. The Ender Chest refuses all of them
 * ({@code EnderChestSlotCosmicAppleMixin}), so apples can't ride over to the next life in a box.
 */
public final class CosmicAppleHoldings {

    /** Deepest nesting walked; vanilla stops shulkers inside shulkers, so 4 is generous. */
    static final int MAX_DEPTH = 4;

    private CosmicAppleHoldings() {}

    /** True when {@code stack} is a Cosmic Apple or holds one at any depth. */
    public static boolean holdsApple(ItemStack stack) {
        return holds(stack, CosmicAppleItem::isCosmicApple, CosmicAppleHoldings::itemHandler);
    }

    /**
     * True when {@code stack} matches {@code target} or holds a match, looking through the container
     * and bundle components and whatever {@code handlerOf} exposes (null when nothing).
     */
    static boolean holds(ItemStack stack, Predicate<ItemStack> target, Function<ItemStack, IItemHandler> handlerOf) {
        return holds(stack, target, handlerOf, 0);
    }

    private static boolean holds(ItemStack stack, Predicate<ItemStack> target,
                                 Function<ItemStack, IItemHandler> handlerOf, int depth) {
        if (stack.isEmpty() || depth > MAX_DEPTH) return false;
        if (target.test(stack)) return true;
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box != null) {
            for (ItemStack inner : box.nonEmptyItems()) {
                if (holds(inner, target, handlerOf, depth + 1)) return true;
            }
        }
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            for (ItemStack inner : bundle.items()) {
                if (holds(inner, target, handlerOf, depth + 1)) return true;
            }
        }
        IItemHandler handler = handlerOf.apply(stack);
        if (handler != null) {
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                if (holds(handler.getStackInSlot(slot), target, handlerOf, depth + 1)) return true;
            }
        }
        return false;
    }

    /** A modded container's item handler, if it has one. */
    private static IItemHandler itemHandler(ItemStack stack) {
        return stack.getCapability(Capabilities.ItemHandler.ITEM);
    }
}
