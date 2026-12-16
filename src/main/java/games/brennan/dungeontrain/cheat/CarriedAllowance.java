package games.brennan.dungeontrain.cheat;

import games.brennan.dungeontrain.market.MarketWire;
import games.brennan.dungeontrain.trader.consign.Untradable;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which items a player may still move into their Ender Chest in a world that never finished saving
 * ({@link UncleanWorld}): what they were carrying when it was first reopened, less what they have put in
 * since, plus what they have taken back out. An immutable count per kind of item.
 *
 * <p>Two stacks are the same kind when their item and components match, apart from what ordinary play
 * changes: wear, the mod's own stamps ({@code custom_data}), and what a shulker box or bundle holds, which
 * is counted item by item instead. Pure apart from item lookups.</p>
 */
public final class CarriedAllowance {

    public static final CarriedAllowance EMPTY = new CarriedAllowance(Map.of());

    private static final String TAG_ITEM = "item";
    private static final String TAG_COUNT = "count";

    /** A kind of item, compared by item and the components that tell kinds apart. */
    private record Kind(ItemStack stack) {
        static Kind of(ItemStack stack) {
            ItemStack one = stack.copyWithCount(1);
            if (one.has(DataComponents.DAMAGE)) one.set(DataComponents.DAMAGE, 0);
            one.remove(DataComponents.CUSTOM_DATA);
            if (one.has(DataComponents.CONTAINER)) {
                one.set(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
            }
            if (one.has(DataComponents.BUNDLE_CONTENTS)) {
                one.set(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
            }
            return new Kind(one);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Kind k && ItemStack.isSameItemSameComponents(stack, k.stack);
        }

        @Override
        public int hashCode() {
            return ItemStack.hashItemAndComponents(stack);
        }
    }

    private final Map<Kind, Integer> counts;

    private CarriedAllowance(Map<Kind, Integer> counts) {
        this.counts = counts;
    }

    /** Everything in {@code stacks}, with the contents of shulker boxes and bundles counted too. */
    public static CarriedAllowance of(Iterable<ItemStack> stacks) {
        Map<Kind, Integer> out = new LinkedHashMap<>();
        for (ItemStack s : stacks) count(out, s, 0);
        return new CarriedAllowance(out);
    }

    private static void count(Map<Kind, Integer> out, ItemStack stack, int depth) {
        if (stack == null || stack.isEmpty()) return;
        if (depth > Untradable.MAX_DEPTH) {
            // Boxes nested this deep are not opened up: this one counts as it is, contents and all.
            out.merge(new Kind(stack.copyWithCount(1)), stack.getCount(), Integer::sum);
            return;
        }
        out.merge(Kind.of(stack), stack.getCount(), Integer::sum);
        for (ItemStack inner : MarketWire.contents(stack)) count(out, inner.copyWithCount(inner.getCount() * stack.getCount()), depth + 1);
    }

    public boolean isEmpty() {
        return counts.isEmpty();
    }

    /** How many of {@code stack}'s kind are allowed. */
    public int countOf(ItemStack stack) {
        return stack.isEmpty() ? 0 : counts.getOrDefault(Kind.of(stack), 0);
    }

    public CarriedAllowance plus(CarriedAllowance other) {
        Map<Kind, Integer> out = new LinkedHashMap<>(counts);
        other.counts.forEach((k, n) -> out.merge(k, n, Integer::sum));
        return new CarriedAllowance(out);
    }

    /** The smaller count of each kind in both. */
    public CarriedAllowance common(CarriedAllowance other) {
        Map<Kind, Integer> out = new LinkedHashMap<>();
        counts.forEach((k, n) -> {
            int both = Math.min(n, other.counts.getOrDefault(k, 0));
            if (both > 0) out.put(k, both);
        });
        return new CarriedAllowance(out);
    }

    private boolean covers(CarriedAllowance other) {
        return other.counts.entrySet().stream().allMatch(e -> counts.getOrDefault(e.getKey(), 0) >= e.getValue());
    }

    /** This less {@code other}, which it must cover. */
    private CarriedAllowance minus(CarriedAllowance other) {
        Map<Kind, Integer> out = new LinkedHashMap<>(counts);
        other.counts.forEach((k, n) -> out.computeIfPresent(k, (x, have) -> have > n ? have - n : null));
        return new CarriedAllowance(out);
    }

    /** What a chest may hold after a check: each slot's stack, what has to come out, and what is left to spend. */
    public record Verdict(List<ItemStack> kept, List<ItemStack> returned, CarriedAllowance left) {}

    /**
     * Judge a chest that held {@code before} at the last check and holds {@code now}. What was already in it
     * is always fine; anything added has to come out of this allowance, and anything taken out goes back
     * into it. A container with one item too many comes back whole. The stacks passed in are not changed.
     */
    public Verdict judge(List<ItemStack> before, List<ItemStack> now) {
        CarriedAllowance pool = plus(of(before));
        List<ItemStack> kept = new ArrayList<>(now.stream().map(s -> ItemStack.EMPTY).toList());
        List<ItemStack> returned = new ArrayList<>();
        // Untouched slots first, so an added copy is what bounces and not the one that was there.
        for (boolean untouched : new boolean[]{true, false}) {
            for (int i = 0; i < now.size(); i++) {
                ItemStack stack = now.get(i);
                if (stack.isEmpty() || untouched != (i < before.size() && ItemStack.matches(before.get(i), stack))) continue;
                CarriedAllowance needs = of(List.of(stack));
                if (pool.covers(needs)) {
                    kept.set(i, stack.copy());
                    pool = pool.minus(needs);
                    continue;
                }
                int n = MarketWire.contents(stack).isEmpty() ? pool.countOf(stack) : 0;
                if (n > 0) {
                    ItemStack part = stack.copyWithCount(n);
                    kept.set(i, part);
                    pool = pool.minus(of(List.of(part)));
                }
                returned.add(stack.copyWithCount(stack.getCount() - n));
            }
        }
        return new Verdict(List.copyOf(kept), List.copyOf(returned), pool);
    }

    ListTag save(HolderLookup.Provider registries) {
        ListTag out = new ListTag();
        counts.forEach((k, n) -> {
            CompoundTag t = new CompoundTag();
            t.put(TAG_ITEM, k.stack.save(registries));
            t.putInt(TAG_COUNT, n);
            out.add(t);
        });
        return out;
    }

    static CarriedAllowance load(ListTag tag, HolderLookup.Provider registries) {
        Map<Kind, Integer> out = new LinkedHashMap<>();
        for (Tag t : tag) {
            CompoundTag c = (CompoundTag) t;
            ItemStack stack = ItemStack.parseOptional(registries, c.getCompound(TAG_ITEM));
            if (!stack.isEmpty() && c.getInt(TAG_COUNT) > 0) out.merge(new Kind(stack), c.getInt(TAG_COUNT), Integer::sum);
        }
        return new CarriedAllowance(out);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof CarriedAllowance a && counts.equals(a.counts);
    }

    @Override
    public int hashCode() {
        return counts.hashCode();
    }
}
