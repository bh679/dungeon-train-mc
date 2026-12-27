package games.brennan.dungeontrain.item;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Finds Mending on a stack and takes it off, items packed inside shulker boxes, bundles and modded
 * containers (item handlers) included. Everything else about each item stays. An enchanted book left
 * with no enchantment becomes a plain book. Used by the one-Mending-drop rule for echoes
 * ({@code echo.EchoMending}).
 */
public final class MendingStrip {

    private static final Function<ItemStack, IItemHandler> HANDLERS =
        stack -> stack.getCapability(Capabilities.ItemHandler.ITEM);

    private MendingStrip() {}

    /** Mending as an enchantment, or stored in a book, on {@code stack} itself. */
    public static boolean hasMending(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && (carries(stack, DataComponents.ENCHANTMENTS) || carries(stack, DataComponents.STORED_ENCHANTMENTS));
    }

    /** Every item with Mending in {@code stack}: the stack itself, then whatever is packed inside. */
    public static List<ItemStack> mendingItems(ItemStack stack) {
        return mendingItems(stack, HANDLERS);
    }

    static List<ItemStack> mendingItems(ItemStack stack, Function<ItemStack, IItemHandler> handlerOf) {
        List<ItemStack> out = new ArrayList<>();
        collect(stack, handlerOf, out);
        return List.copyOf(out);
    }

    /** A copy of {@code stack} with Mending taken off every item in it that {@code pick} accepts. */
    public static ItemStack without(ItemStack stack, Predicate<ItemStack> pick) {
        return without(stack, pick, HANDLERS);
    }

    static ItemStack without(ItemStack stack, Predicate<ItemStack> pick, Function<ItemStack, IItemHandler> handlerOf) {
        if (stack.isEmpty()) return stack;
        ItemStack out = stack.copy();
        if (hasMending(out) && pick.test(out)) out = unmended(out);
        ItemContainerContents box = out.get(DataComponents.CONTAINER);
        BundleContents bundle = out.get(DataComponents.BUNDLE_CONTENTS);
        if (box != null) {
            out.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
                box.stream().map(inner -> without(inner, pick, handlerOf)).toList()));
        } else if (bundle != null) {
            List<ItemStack> inside = new ArrayList<>();
            bundle.items().forEach(inner -> inside.add(without(inner, pick, handlerOf)));
            out.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.copyOf(inside)));
        } else {
            stripHandler(handlerOf.apply(out), pick, handlerOf);
        }
        return out;
    }

    /** Rewrites the slots of a modded container (on the copy) that hold Mending. */
    private static void stripHandler(IItemHandler handler, Predicate<ItemStack> pick,
                                     Function<ItemStack, IItemHandler> handlerOf) {
        if (handler == null) return;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack inner = handler.getStackInSlot(slot);
            if (mendingItems(inner, handlerOf).isEmpty()) continue;
            ItemStack plain = without(inner, pick, handlerOf);
            if (handler instanceof IItemHandlerModifiable modifiable) {
                modifiable.setStackInSlot(slot, plain);
            } else {
                handler.extractItem(slot, inner.getCount(), false);
                handler.insertItem(slot, plain, false);
            }
        }
    }

    /** Walks the vanilla container components first: a box or bundle also answers as an item handler. */
    private static void collect(ItemStack stack, Function<ItemStack, IItemHandler> handlerOf, List<ItemStack> out) {
        if (stack == null || stack.isEmpty()) return;
        if (hasMending(stack)) out.add(stack);
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (box != null) {
            box.nonEmptyItems().forEach(inner -> collect(inner, handlerOf, out));
        } else if (bundle != null) {
            bundle.items().forEach(inner -> collect(inner, handlerOf, out));
        } else {
            IItemHandler handler = handlerOf.apply(stack);
            for (int slot = 0; handler != null && slot < handler.getSlots(); slot++) {
                collect(handler.getStackInSlot(slot), handlerOf, out);
            }
        }
    }

    private static boolean carries(ItemStack stack, DataComponentType<ItemEnchantments> type) {
        ItemEnchantments enchants = stack.get(type);
        return enchants != null && enchants.keySet().stream().anyMatch(e -> e.is(Enchantments.MENDING));
    }

    private static ItemStack unmended(ItemStack stack) {
        ItemStack out = stack.copy();
        remove(out, DataComponents.ENCHANTMENTS);
        remove(out, DataComponents.STORED_ENCHANTMENTS);
        if (!out.is(Items.ENCHANTED_BOOK)
                || !out.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty()) {
            return out;
        }
        ItemStack book = out.transmuteCopy(Items.BOOK, out.getCount());
        book.remove(DataComponents.STORED_ENCHANTMENTS);
        return book;
    }

    private static void remove(ItemStack stack, DataComponentType<ItemEnchantments> type) {
        ItemEnchantments enchants = stack.get(type);
        if (enchants == null) return;
        ItemEnchantments.Mutable left = new ItemEnchantments.Mutable(enchants);
        left.removeIf(e -> e.is(Enchantments.MENDING));
        stack.set(type, left.toImmutable());
    }
}
