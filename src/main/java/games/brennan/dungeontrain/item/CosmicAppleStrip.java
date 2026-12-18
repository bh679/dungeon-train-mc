package games.brennan.dungeontrain.item;

import games.brennan.dungeonperks.perks.item.CosmicAppleHoldings;
import games.brennan.dungeonperks.perks.item.CosmicAppleItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A stack with every Cosmic Apple taken out of it: the apple itself becomes empty, and a shulker box,
 * bundle or modded container keeps everything else it holds, nested ones included. Echoes go through
 * this when they first enter the world ({@code compat.PlayerMobAppleStripEvents}), so apples can't
 * cross lives inside an echo's gear. The same walk as {@link CosmicAppleHoldings}; past
 * {@link CosmicAppleHoldings#MAX_DEPTH} the whole stack is dropped (fails closed).
 */
public final class CosmicAppleStrip {

    private CosmicAppleStrip() {}

    /**
     * {@code stack} without its Cosmic Apples. Returns {@code stack} itself when there are none, so a
     * caller can tell by identity whether anything changed; otherwise a new stack. Never mutates
     * {@code stack}.
     */
    public static ItemStack withoutApples(ItemStack stack) {
        return without(stack, CosmicAppleItem::isCosmicApple, CosmicAppleStrip::itemHandler);
    }

    /** {@link #withoutApples} for any {@code target}, with the item-handler lookup given (tests). */
    static ItemStack without(ItemStack stack, Predicate<ItemStack> target,
                             Function<ItemStack, IItemHandler> handlerOf) {
        if (stack.isEmpty() || !CosmicAppleHoldings.holds(stack, target, handlerOf)) return stack;
        try {
            return strip(stack, target, handlerOf, 0);
        } catch (TooDeep e) {
            return ItemStack.EMPTY;
        }
    }

    /** Nesting past the walk's limit: the whole outer stack goes, so wrapping can't hide an apple. */
    private static final class TooDeep extends RuntimeException {
        TooDeep() {
            super(null, null, false, false);
        }
    }

    private static ItemStack strip(ItemStack stack, Predicate<ItemStack> target,
                                   Function<ItemStack, IItemHandler> handlerOf, int depth) {
        if (stack.isEmpty()) return stack;
        if (depth > CosmicAppleHoldings.MAX_DEPTH) throw new TooDeep();
        if (target.test(stack)) return ItemStack.EMPTY;
        if (!CosmicAppleHoldings.holds(stack, target, handlerOf)) return stack;
        ItemStack out = stack.copy();
        ItemContainerContents box = out.get(DataComponents.CONTAINER);
        if (box != null) {
            List<ItemStack> items = box.stream().map(i -> strip(i, target, handlerOf, depth + 1)).toList();
            out.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        }
        BundleContents bundle = out.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> items = new ArrayList<>();
            for (ItemStack inner : bundle.items()) {
                ItemStack kept = strip(inner, target, handlerOf, depth + 1);
                if (!kept.isEmpty()) items.add(kept);
            }
            out.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(items));
        }
        stripHandler(handlerOf.apply(out), target, handlerOf, depth);
        // Fail closed: a container whose handler would not give its apple up does not survive.
        return CosmicAppleHoldings.holds(out, target, handlerOf) ? ItemStack.EMPTY : out;
    }

    /** Rewrites each slot of a modded container (on the copy) that holds a target. */
    private static void stripHandler(IItemHandler handler, Predicate<ItemStack> target,
                                     Function<ItemStack, IItemHandler> handlerOf, int depth) {
        if (handler == null) return;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack inner = handler.getStackInSlot(slot);
            if (inner.isEmpty() || !CosmicAppleHoldings.holds(inner, target, handlerOf)) continue;
            ItemStack kept = strip(inner, target, handlerOf, depth + 1);
            if (handler instanceof IItemHandlerModifiable modifiable) {
                modifiable.setStackInSlot(slot, kept);
            } else {
                handler.extractItem(slot, inner.getCount(), false);
                if (!kept.isEmpty()) handler.insertItem(slot, kept, false);
            }
        }
    }

    private static IItemHandler itemHandler(ItemStack stack) {
        return stack.getCapability(Capabilities.ItemHandler.ITEM);
    }
}
