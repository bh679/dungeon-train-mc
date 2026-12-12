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
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A reported container gets every item inside it checked: a shulker box, a bundle or a modded container with an
 * item handler (backpacks), nested ones included, down to {@link NestedItems#MAX_DEPTH}. The hack sweep only
 * looks at inventory slots, so gear packed in a box is never flagged until someone reports the box.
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
     * Check every item inside {@code stack} (not the stack itself) with {@code check}, which flags a hacked
     * item in place. Returns the items inside that carry the flag afterwards ({@code flagged}), as stored.
     */
    public static List<ItemStack> checkInside(ItemStack stack, Predicate<ItemStack> check, Predicate<ItemStack> flagged) {
        return checkInside(stack, check, flagged, HackContainerCheck::itemHandler);
    }

    /** {@link #checkInside(ItemStack, Predicate, Predicate)} with the item-handler lookup given (tests). */
    public static List<ItemStack> checkInside(ItemStack stack, Predicate<ItemStack> check, Predicate<ItemStack> flagged,
                                              Function<ItemStack, IItemHandler> handlerOf) {
        List<ItemStack> found = new ArrayList<>();
        if (stack == null || stack.isEmpty()) return found;
        walk(stack, new Walk(check, flagged, handlerOf, found), 1);
        return found;
    }

    /** Whether {@code stack} holds anything to walk. Pure. */
    public static boolean isContainer(ItemStack stack, Function<ItemStack, IItemHandler> handlerOf) {
        if (stack == null || stack.isEmpty()) return false;
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        return (box != null && box.nonEmptyItems().iterator().hasNext())
            || (bundle != null && !bundle.isEmpty()) || handlerOf.apply(stack) != null;
    }

    private record Walk(Predicate<ItemStack> check, Predicate<ItemStack> flagged,
                        Function<ItemStack, IItemHandler> handlerOf, List<ItemStack> found) {}

    /** Walks what {@code stack} holds; true when it changed something inside (its components were rewritten). */
    private static boolean walk(ItemStack stack, Walk w, int depth) {
        if (depth > NestedItems.MAX_DEPTH) return false;
        boolean changed = walkBox(stack, w, depth);
        changed |= walkBundle(stack, w, depth);
        walkHandler(stack, w, depth);
        return changed;
    }

    private static boolean walkBox(ItemStack stack, Walk w, int depth) {
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box == null || !box.nonEmptyItems().iterator().hasNext()) return false;
        NonNullList<ItemStack> items = NonNullList.withSize(box.getSlots(), ItemStack.EMPTY);
        box.copyInto(items);
        boolean changed = false;
        for (ItemStack inner : items) changed |= visit(inner, w, depth);
        if (changed) stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        return changed;
    }

    private static boolean walkBundle(ItemStack stack, Walk w, int depth) {
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle == null || bundle.isEmpty()) return false;
        List<ItemStack> items = new ArrayList<>();
        bundle.itemsCopy().forEach(items::add);
        boolean changed = false;
        for (ItemStack inner : items) changed |= visit(inner, w, depth);
        if (changed) stack.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(items));
        return changed;
    }

    private static void walkHandler(ItemStack stack, Walk w, int depth) {
        IItemHandler handler = w.handlerOf().apply(stack);
        if (handler == null) return;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack inner = handler.getStackInSlot(slot).copy();
            if (visit(inner, w, depth) && handler instanceof IItemHandlerModifiable writable) {
                writable.setStackInSlot(slot, inner);
            }
        }
    }

    /** Check one item inside (a copy, ours to change) and what it holds. True when it changed. */
    private static boolean visit(ItemStack inner, Walk w, int depth) {
        if (inner.isEmpty()) return false;
        boolean before = w.flagged().test(inner);
        if (!before) w.check().test(inner);
        boolean after = w.flagged().test(inner);
        if (after && w.found().size() < MAX_FOUND) w.found().add(inner);
        boolean changed = after != before;
        return walk(inner, w, depth + 1) || changed;
    }

    private static IItemHandler itemHandler(ItemStack stack) {
        try {
            return stack.getCapability(Capabilities.ItemHandler.ITEM);
        } catch (Throwable t) {
            return null;
        }
    }
}
