package games.brennan.dungeontrain.perks.item;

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

    /**
     * Deepest nesting walked. Bundle weight allows about 14 bundles around one item; anything
     * nested deeper than this is treated as holding an apple (fails closed), so wrapping can't hide one.
     */
    public static final int MAX_DEPTH = 16;

    private CosmicAppleHoldings() {}

    /** True when {@code stack} is a Cosmic Apple or holds one at any depth. */
    public static boolean holdsApple(ItemStack stack) {
        return holds(stack, CosmicAppleItem::isCosmicApple, CosmicAppleHoldings::itemHandler);
    }

    /**
     * True when {@code stack} matches {@code target} or holds a match, looking through the container
     * and bundle components and whatever {@code handlerOf} exposes (null when nothing).
     */
    public static boolean holds(ItemStack stack, Predicate<ItemStack> target, Function<ItemStack, IItemHandler> handlerOf) {
        return holds(stack, target, handlerOf, 0);
    }

    private static boolean holds(ItemStack stack, Predicate<ItemStack> target,
                                 Function<ItemStack, IItemHandler> handlerOf, int depth) {
        if (stack.isEmpty()) return false;
        if (depth > MAX_DEPTH) return true;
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

    /** Perk points in {@code stack}: its apples (count × points each), nested containers included. */
    public static long applePoints(ItemStack stack) {
        return sum(stack, CosmicAppleHoldings::ownPoints, CosmicAppleHoldings::itemHandler, 0);
    }

    private static long ownPoints(ItemStack stack) {
        return stack.getItem() instanceof CosmicAppleItem apple ? (long) apple.points() * stack.getCount() : 0;
    }

    /**
     * {@code value} of {@code stack} plus everything inside it, walked like {@link #holds}. Past
     * {@link #MAX_DEPTH} nothing more is counted: an undercount only means apples keep turning up.
     * A stack with a container or bundle component is counted from that component alone: NeoForge
     * gives every shulker box an item handler over that same component, so walking both counted
     * each apple twice. Only containers without either component are read through their handler.
     */
    static long sum(ItemStack stack, java.util.function.ToLongFunction<ItemStack> value,
                    Function<ItemStack, IItemHandler> handlerOf, int depth) {
        if (stack.isEmpty() || depth > MAX_DEPTH) return 0;
        long total = value.applyAsLong(stack);
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box != null) {
            for (ItemStack inner : box.nonEmptyItems()) total += sum(inner, value, handlerOf, depth + 1);
        }
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            for (ItemStack inner : bundle.items()) total += sum(inner, value, handlerOf, depth + 1);
        }
        if (box != null || bundle != null) return total;
        IItemHandler handler = handlerOf.apply(stack);
        if (handler != null) {
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                total += sum(handler.getStackInSlot(slot), value, handlerOf, depth + 1);
            }
        }
        return total;
    }

    /** True when {@code stack} can hold items: a shulker box, a bundle, or a modded container. */
    public static boolean isContainer(ItemStack stack) {
        return stack.has(DataComponents.CONTAINER) || stack.has(DataComponents.BUNDLE_CONTENTS)
                || itemHandler(stack) != null;
    }

    /** A modded container's item handler, if it has one. */
    private static IItemHandler itemHandler(ItemStack stack) {
        return stack.getCapability(Capabilities.ItemHandler.ITEM);
    }
}
