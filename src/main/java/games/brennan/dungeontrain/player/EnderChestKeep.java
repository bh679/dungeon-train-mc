package games.brennan.dungeontrain.player;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What an Ender Chest keeps when a new run wipes it: up to as many of each item as {@code older} held, the
 * rest goes. Counted by item type, not by exact item, since wear, enchanting and our own stamps all change
 * an item, and an old one must never be taken for a new one. Among items of a type, the ones still exactly as
 * they were are kept first, so a newer one can't push an old one out.
 *
 * <p>Items in shulker boxes and bundles are judged one by one like any other: an old box stays but what was
 * added to it goes, and a new box stays only if something old is in it, holding just that. Pure: changes
 * nothing it is given.</p>
 *
 * @param kept  the chest afterwards, slot for slot
 * @param lost  what goes
 * @param older what of it is old, one by one without the contents of boxes: all that the next run may keep. Not
 *              {@code kept}, where a new box may stand around old items; counting that would let boxes pile up.
 */
public record EnderChestKeep(List<ItemStack> kept, List<ItemStack> lost, List<ItemStack> older) {

    /** Everything stays. */
    public static EnderChestKeep all(List<ItemStack> chest) {
        return new EnderChestKeep(chest.stream().map(ItemStack::copy).toList(), List.of(), filled(chest));
    }

    /** Everything goes. */
    public static EnderChestKeep none(List<ItemStack> chest) {
        return new EnderChestKeep(Collections.nCopies(chest.size(), ItemStack.EMPTY), filled(chest), List.of());
    }

    /** Only what was there before stays. */
    public static EnderChestKeep of(List<ItemStack> chest, List<ItemStack> older) {
        List<Held> before = everyOne(older.stream().map(stack -> Held.of(stack, 1)).toList());
        Map<Item, Integer> left = new HashMap<>();
        for (Held held : before) left.merge(held.stack.getItem(), held.total(), Integer::sum);

        List<Held> slots = chest.stream().map(stack -> Held.of(stack, 1)).toList();
        List<Held> now = everyOne(slots);
        for (boolean unchanged : new boolean[] {true, false}) {
            for (Held held : now) {
                if (unchanged == held.isAmong(before)) held.claim(left);
            }
        }
        List<ItemStack> lost = new ArrayList<>();
        List<ItemStack> kept = new ArrayList<>();
        for (Held slot : slots) kept.add(slot.settle(lost));
        List<ItemStack> old = now.stream().flatMap(held -> held.claimed().stream()).toList();
        return new EnderChestKeep(List.copyOf(kept), List.copyOf(lost), old);
    }

    /** How many items stay, not counting what is inside boxes. */
    public int keptCount() {
        return kept.stream().mapToInt(ItemStack::getCount).sum();
    }

    /** {@code held} and everything inside it, at any depth. */
    private static List<Held> everyOne(List<Held> held) {
        List<Held> out = new ArrayList<>();
        for (Held one : held) {
            if (one.stack.isEmpty()) continue;
            out.add(one);
            out.addAll(everyOne(one.box));
            out.addAll(everyOne(one.bundle));
        }
        return out;
    }

    private static List<ItemStack> filled(List<ItemStack> stacks) {
        return stacks.stream().filter(stack -> !stack.isEmpty()).map(ItemStack::copy).toList();
    }

    /** One stack, with what is inside it. Lives for one {@link #of} call. */
    private static final class Held {

        private final ItemStack stack;
        /** How many of this stack there are: a pile of boxes alike shares one list of contents. */
        private final int times;
        private final List<Held> box;
        private final List<Held> bundle;
        private int keep;

        private Held(ItemStack stack, int times, List<Held> box, List<Held> bundle) {
            this.stack = stack;
            this.times = times;
            this.box = box;
            this.bundle = bundle;
        }

        static Held of(ItemStack stack, int times) {
            int inside = times * stack.getCount();
            ItemContainerContents box = stack.get(DataComponents.CONTAINER);
            BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
            return new Held(stack.copy(), times,
                box == null ? List.of() : box.stream().map(in -> of(in, inside)).toList(),
                bundle == null ? List.of() : bundle.itemCopyStream().map(in -> of(in, inside)).toList());
        }

        int total() {
            return stack.getCount() * times;
        }

        boolean isAmong(List<Held> others) {
            return others.stream().anyMatch(other -> ItemStack.isSameItemSameComponents(other.stack, stack));
        }

        /** Keeps as much of itself as {@code left} still allows, which that uses up. */
        void claim(Map<Item, Integer> left) {
            int allowed = left.getOrDefault(stack.getItem(), 0);
            // Contents shared by a pile of boxes stay for all of them or for none.
            if (times > 1) keep = allowed >= total() ? stack.getCount() : 0;
            else keep = Math.min(stack.getCount(), allowed);
            left.merge(stack.getItem(), -keep * times, Integer::sum);
        }

        /** What {@link #claim} kept of this very item, its contents left out: they claim for themselves. */
        List<ItemStack> claimed() {
            if (keep == 0) return List.of();
            ItemStack alone = stack.copyWithCount(keep);
            if (!box.isEmpty()) alone.remove(DataComponents.CONTAINER);
            if (!bundle.isEmpty()) alone.remove(DataComponents.BUNDLE_CONTENTS);
            return Collections.nCopies(times, alone);
        }

        private boolean anythingInsideStays() {
            return everyOne(box).stream().anyMatch(in -> in.keep > 0) || everyOne(bundle).stream().anyMatch(in -> in.keep > 0);
        }

        /** What stays of it; what doesn't joins {@code lost}. */
        ItemStack settle(List<ItemStack> lost) {
            if (stack.isEmpty()) return ItemStack.EMPTY;
            boolean holdsOlder = anythingInsideStays();
            if (keep == 0 && !holdsOlder) {
                for (int i = 0; i < times; i++) lost.add(stack.copy());
                return ItemStack.EMPTY;
            }
            ItemStack out = stack.copy();
            List<ItemStack> boxStays = box.stream().map(in -> in.settle(lost)).toList();
            List<ItemStack> bundleStays = bundle.stream().map(in -> in.settle(lost)).toList();
            if (differs(box, boxStays)) out.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(boxStays));
            if (differs(bundle, bundleStays)) out.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(filled(bundleStays)));
            int stays = holdsOlder ? stack.getCount() : keep;
            for (int i = 0; i < times && stays < stack.getCount(); i++) lost.add(out.copyWithCount(stack.getCount() - stays));
            return out.copyWithCount(stays);
        }

        private static boolean differs(List<Held> before, List<ItemStack> after) {
            return !ItemStack.listMatches(before.stream().map(held -> held.stack).toList(), after);
        }
    }
}
