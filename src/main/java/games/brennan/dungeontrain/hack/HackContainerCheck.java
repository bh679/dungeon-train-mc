package games.brennan.dungeontrain.hack;

import games.brennan.dungeontrain.item.NestedItems;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A reported container gets every item inside it checked: a shulker box, a bundle or a modded container with an
 * item handler (backpacks), nested ones included, down to {@link NestedItems#MAX_DEPTH}. The once-a-second hack
 * sweeps walk the same way ({@link #checkDeep}), so gear packed in a box is flagged like loose gear.
 *
 * <p>Components are immutable: the walk checks copies and, when one is newly flagged, writes the container's
 * component back with the copies. An item handler that can't be written keeps its items as they were; the
 * flagged copies are still returned, so the report carries them.</p>
 */
public final class HackContainerCheck {

    /** Most flagged items one container walk returns. */
    public static final int MAX_FOUND = 64;

    private HackContainerCheck() {}

    /**
     * One item inside a container, handed over as a copy that is the visitor's to change. Returns whether it
     * changed it; a changed copy is written back into its container. Emptying it deletes the item.
     */
    @FunctionalInterface
    public interface Visitor {
        boolean visit(ItemStack inner);
    }

    /**
     * Check every item inside {@code stack} (not the stack itself) with {@code check}, which flags a hacked
     * item in place. Returns the items inside that carry the flag afterwards ({@code flagged}), as stored;
     * {@code onFound} may change each before it is written back (true when it did).
     */
    public static List<ItemStack> checkInside(ItemStack stack, Predicate<ItemStack> check, Predicate<ItemStack> flagged,
                                              Predicate<ItemStack> onFound) {
        return checkInside(stack, check, flagged, onFound, HackContainerCheck::itemHandler);
    }

    /** {@link #checkInside(ItemStack, Predicate, Predicate, Predicate)} with the item-handler lookup given (tests). */
    public static List<ItemStack> checkInside(ItemStack stack, Predicate<ItemStack> check, Predicate<ItemStack> flagged,
                                              Predicate<ItemStack> onFound, Function<ItemStack, IItemHandler> handlerOf) {
        List<ItemStack> found = new ArrayList<>();
        forEachInside(stack, inner -> {
            boolean before = flagged.test(inner);
            if (!before) check.test(inner);
            boolean after = flagged.test(inner);
            boolean changed = after != before;
            if (after && found.size() < MAX_FOUND) {
                found.add(inner);
                changed |= onFound.test(inner);
            }
            return changed;
        }, handlerOf);
        return found;
    }

    /**
     * Run {@code check} (which may flag in place) on {@code stack} and on every item inside it, nested ones
     * included, writing changed copies back. True when {@code flagged} changed for any of them. Used by the
     * once-a-second sweeps, so gear packed in a shulker box, bundle or backpack is flagged like loose gear.
     */
    public static boolean checkDeep(ItemStack stack, Predicate<ItemStack> flagged, Consumer<ItemStack> check) {
        return checkDeep(stack, flagged, check, HackContainerCheck::itemHandler);
    }

    /** {@link #checkDeep(ItemStack, Predicate, Consumer)} with the item-handler lookup given (tests). */
    public static boolean checkDeep(ItemStack stack, Predicate<ItemStack> flagged, Consumer<ItemStack> check,
                                    Function<ItemStack, IItemHandler> handlerOf) {
        if (stack == null || stack.isEmpty()) return false;
        Visitor one = s -> {
            boolean before = flagged.test(s);
            check.accept(s);
            return flagged.test(s) != before;
        };
        boolean changed = one.visit(stack);
        boolean[] inside = {false};
        forEachInside(stack, inner -> {
            boolean c = one.visit(inner);
            inside[0] |= c;
            return c;
        }, handlerOf);
        return changed || inside[0];
    }

    /** Visit every item inside {@code stack}, nested ones included; changed copies are written back. */
    public static void forEachInside(ItemStack stack, Visitor visitor) {
        forEachInside(stack, visitor, HackContainerCheck::itemHandler);
    }

    /** {@link #forEachInside(ItemStack, Visitor)} with the item-handler lookup given (tests). */
    public static void forEachInside(ItemStack stack, Visitor visitor, Function<ItemStack, IItemHandler> handlerOf) {
        if (stack == null || stack.isEmpty()) return;
        walk(stack, visitor, handlerOf, 1);
    }

    /** Walks what {@code stack} holds; true when it changed something inside (its components were rewritten). */
    private static boolean walk(ItemStack stack, Visitor v, Function<ItemStack, IItemHandler> handlerOf, int depth) {
        if (depth > NestedItems.MAX_DEPTH) return false;
        // A shulker box also offers an item handler over the same CONTAINER component: walk it once.
        if (stack.has(DataComponents.CONTAINER) || stack.has(DataComponents.BUNDLE_CONTENTS)) {
            return walkBox(stack, v, handlerOf, depth) | walkBundle(stack, v, handlerOf, depth);
        }
        return walkHandler(stack, v, handlerOf, depth);
    }

    private static boolean walkBox(ItemStack stack, Visitor v, Function<ItemStack, IItemHandler> handlerOf, int depth) {
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box == null || !box.nonEmptyItems().iterator().hasNext()) return false;
        NonNullList<ItemStack> items = NonNullList.withSize(box.getSlots(), ItemStack.EMPTY);
        box.copyInto(items);
        boolean changed = false;
        for (ItemStack inner : items) changed |= visit(inner, v, handlerOf, depth);
        if (changed) stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        return changed;
    }

    private static boolean walkBundle(ItemStack stack, Visitor v, Function<ItemStack, IItemHandler> handlerOf, int depth) {
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle == null || bundle.isEmpty()) return false;
        List<ItemStack> items = new ArrayList<>();
        bundle.itemsCopy().forEach(items::add);
        boolean changed = false;
        for (ItemStack inner : items) changed |= visit(inner, v, handlerOf, depth);
        // An emptied stack must not stay: a bundle saves every entry it has.
        if (changed) stack.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(items.stream().filter(s -> !s.isEmpty()).toList()));
        return changed;
    }

    /** True when something was written: a box holding {@code stack} must then be rewritten too. */
    private static boolean walkHandler(ItemStack stack, Visitor v, Function<ItemStack, IItemHandler> handlerOf, int depth) {
        IItemHandler handler = handlerOf.apply(stack);
        if (handler == null) return false;
        boolean written = false;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack inner = handler.getStackInSlot(slot).copy();
            if (visit(inner, v, handlerOf, depth) && handler instanceof IItemHandlerModifiable writable) {
                writable.setStackInSlot(slot, inner.isEmpty() ? ItemStack.EMPTY : inner);
                written = true;
            }
        }
        return written;
    }

    /** One item inside (a copy, ours to change) and what it holds. True when it changed. */
    private static boolean visit(ItemStack inner, Visitor v, Function<ItemStack, IItemHandler> handlerOf, int depth) {
        if (inner.isEmpty()) return false;
        boolean changed = v.visit(inner);
        if (inner.isEmpty()) return changed;
        return walk(inner, v, handlerOf, depth + 1) || changed;
    }

    private static IItemHandler itemHandler(ItemStack stack) {
        try {
            return stack.getCapability(Capabilities.ItemHandler.ITEM);
        } catch (Throwable t) {
            return null;
        }
    }
}
