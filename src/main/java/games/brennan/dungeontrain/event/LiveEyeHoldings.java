package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.item.LiveHeadpiecePendingTag;
import games.brennan.dungeontrain.registry.ModItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Real Live Eyes a player holds, looking inside carried containers too: a Live Eye packed in a
 * shulker box (or a bundle) in the inventory, ender chest or Edible Backpack still counts. {@link #cap} walks the same
 * places and turns every Live Eye past the allowance into a TV, wherever it sits.
 */
public final class LiveEyeHoldings {

    /** Deepest nesting walked; vanilla stops shulkers inside shulkers, so 4 is generous. */
    private static final int MAX_DEPTH = 4;

    private LiveEyeHoldings() {}

    /** A resolved (not pending) Live Eye. */
    public static boolean isRealEye(ItemStack stack) {
        return stack.is(ModItems.LIVE_HEADPIECE.get()) && !LiveHeadpiecePendingTag.isPending(stack);
    }

    /** Real Live Eyes in {@code stack}: itself, plus any packed inside it. */
    public static int count(ItemStack stack) {
        return count(stack, 0);
    }

    /** Real Live Eyes in every slot of {@code container}, nested ones included. */
    public static int count(Container container) {
        int n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) n += count(container.getItem(i));
        return n;
    }

    /** Real Live Eyes in every slot of {@code handler} (the Edible Backpack), locked slots included. */
    public static int count(IItemHandler handler) {
        int n = 0;
        for (int i = 0; i < handler.getSlots(); i++) n += count(handler.getStackInSlot(i));
        return n;
    }

    private static int count(ItemStack stack, int depth) {
        if (stack.isEmpty() || depth > MAX_DEPTH) return 0;
        int n = isRealEye(stack) ? 1 : 0;
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box != null) for (ItemStack inner : box.nonEmptyItems()) n += count(inner, depth + 1);
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) for (ItemStack inner : bundle.items()) n += count(inner, depth + 1);
        return n;
    }

    /**
     * Keep the first {@code allowance[0]} real Live Eyes met in slot {@code slot} of {@code container}
     * and turn the rest into {@code tv}, decrementing the allowance as eyes are kept. Returns how many
     * were converted.
     */
    public static int cap(Container container, int slot, int[] allowance, Supplier<ItemStack> tv) {
        ItemStack stack = container.getItem(slot);
        int[] converted = {0};
        ItemStack capped = cap(stack, allowance, tv, converted, 0);
        if (capped != stack) container.setItem(slot, capped);
        return converted[0];
    }

    /** As {@link #cap(Container, int, int[], Supplier)}, for slot {@code slot} of {@code handler}. */
    public static int cap(IItemHandlerModifiable handler, int slot, int[] allowance, Supplier<ItemStack> tv) {
        ItemStack stack = handler.getStackInSlot(slot);
        int[] converted = {0};
        ItemStack capped = cap(stack, allowance, tv, converted, 0);
        if (capped != stack) handler.setStackInSlot(slot, capped);
        return converted[0];
    }

    /** The stack with extras turned to TVs: {@code stack} itself when nothing changed, else a new copy. */
    private static ItemStack cap(ItemStack stack, int[] allowance, Supplier<ItemStack> tv, int[] converted, int depth) {
        return mapNested(stack, item -> {
            if (!isRealEye(item)) return item;
            if (allowance[0] > 0) {
                allowance[0]--;
                return item;
            }
            converted[0]++;
            return tv.get();
        }, depth);
    }

    /**
     * {@code stack} with every real Live Eye, itself or packed inside it, turned into {@code tv}. The same
     * instance when it held none, else a new copy.
     */
    public static ItemStack withoutEyes(ItemStack stack, Supplier<ItemStack> tv) {
        return cap(stack, new int[] {0}, tv, new int[] {0}, 0);
    }

    /**
     * {@code stack} with the first item {@code which} picks, itself or packed inside it, swapped for
     * {@code with} (empty takes it out). The same instance when nothing matched, else a new copy.
     */
    static ItemStack replaceFirst(ItemStack stack, Predicate<ItemStack> which, ItemStack with) {
        boolean[] done = {false};
        return mapNested(stack, item -> {
            if (done[0] || !which.test(item)) return item;
            done[0] = true;
            return with;
        }, 0);
    }

    /**
     * {@code change} applied to {@code stack}, or, when it leaves that alone, to everything packed inside.
     * {@code stack} itself when nothing changed, else a new copy.
     */
    private static ItemStack mapNested(ItemStack stack, UnaryOperator<ItemStack> change, int depth) {
        if (stack.isEmpty() || depth > MAX_DEPTH) return stack;
        ItemStack out = change.apply(stack);
        if (out != stack) return out;
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box != null) {
            List<ItemStack> items = new ArrayList<>();
            if (mapAll(box.stream().toList(), items, change, depth)) {
                out = out.copy();
                out.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
            }
        }
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> items = new ArrayList<>();
            if (mapAll(bundle.items(), items, change, depth)) {
                items.removeIf(ItemStack::isEmpty); // a bundle has no empty slots
                if (out == stack) out = out.copy();
                out.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(items));
            }
        }
        return out;
    }

    /** {@link #mapNested} over a container's items into {@code to}. True when any changed. */
    private static boolean mapAll(Iterable<ItemStack> from, List<ItemStack> to, UnaryOperator<ItemStack> change, int depth) {
        boolean changed = false;
        for (ItemStack inner : from) {
            ItemStack next = mapNested(inner, change, depth + 1);
            changed |= next != inner;
            to.add(next == inner ? inner.copy() : next);
        }
        return changed;
    }
}
