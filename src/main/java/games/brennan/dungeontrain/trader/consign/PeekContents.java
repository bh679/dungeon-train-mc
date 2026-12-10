package games.brennan.dungeontrain.trader.consign;

import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.List;

/**
 * What a shulker box (any item with a {@code container}) or a bundle holds, laid out for looking at:
 * a container's stacks in their slots (gaps stay gaps, at least a shulker's 27), a bundle's in its order.
 * Copies only, so nothing drawn from them can reach the real item. Pure, for tests.
 */
public final class PeekContents {

    /** A shulker box's slots: the fewest a container shows. */
    public static final int CONTAINER_SLOTS = 27;
    /** The most slots shown (a container component holds at most 256). */
    public static final int MAX_SLOTS = 256;

    private PeekContents() {}

    /** Whether {@code stack} holds items that can be looked at (an empty box opens, empty). */
    public static boolean canOpen(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && (stack.has(DataComponents.CONTAINER) || stack.has(DataComponents.BUNDLE_CONTENTS));
    }

    /** The slots to draw, as copies; empty when {@code stack} holds nothing that can be looked at. */
    public static List<ItemStack> slots(ItemStack stack) {
        if (!canOpen(stack)) return List.of();
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null) {
            int size = (int) Math.min(MAX_SLOTS, Math.max(CONTAINER_SLOTS, container.stream().count()));
            NonNullList<ItemStack> out = NonNullList.withSize(size, ItemStack.EMPTY);
            container.copyInto(out);
            return List.copyOf(out);
        }
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        List<ItemStack> out = new ArrayList<>();
        if (bundle != null) bundle.itemCopyStream().limit(MAX_SLOTS).forEach(out::add);
        return List.copyOf(out);
    }
}
