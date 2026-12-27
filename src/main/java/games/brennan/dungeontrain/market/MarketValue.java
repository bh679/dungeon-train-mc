package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.compat.TradeEverythingBridge;
import games.brennan.dungeontrain.compat.TradeValueTable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;

import java.util.function.ToIntFunction;

/**
 * What a stack is worth to the consignment trader, in sixteenths of an emerald: Trade Everything's
 * value for one item times the count, plus everything inside a shulker box or bundle. Falls back to
 * the community value table ({@link TradeValueTable}) when TE has no answer; an item with no value at
 * all counts as zero (the cut's one-emerald floor still applies).
 */
public final class MarketValue {

    private static final int MAX_DEPTH = 3;

    private MarketValue() {}

    public static long of(ItemStack stack) {
        boolean te = ModList.get() != null && ModList.get().isLoaded("tradeeverything");
        return of(stack, te ? TradeEverythingBridge::valueSixteenths : s -> -1, 0);
    }

    /** The part of {@link #of} that is elytras, inside boxes and bundles too (charged a higher fee). */
    public static long elytraPart(ItemStack stack) {
        boolean te = ModList.get() != null && ModList.get().isLoaded("tradeeverything");
        return elytraPart(stack, te ? TradeEverythingBridge::valueSixteenths : s -> -1, 0);
    }

    static long elytraPart(ItemStack stack, ToIntFunction<ItemStack> single, int depth) {
        if (stack.isEmpty() || depth > MAX_DEPTH) return 0;
        if (stack.is(Items.ELYTRA)) return of(stack, single, depth);
        long total = 0;
        for (ItemStack inner : MarketWire.contents(stack)) total += elytraPart(inner, single, depth + 1);
        return total;
    }

    /** {@code single} prices ONE item (count 1); negative means "no value". Test seam. */
    static long of(ItemStack stack, ToIntFunction<ItemStack> single, int depth) {
        if (stack.isEmpty() || depth > MAX_DEPTH) return 0;
        ItemStack one = stack.copyWithCount(1);
        int each = single.applyAsInt(one);
        if (each < 0) {
            each = TradeValueTable.valueOf(BuiltInRegistries.ITEM.getKey(stack.getItem())).orElse(0);
        }
        long total = (long) Math.max(0, each) * stack.getCount();
        for (ItemStack inner : MarketWire.contents(stack)) total += of(inner, single, depth + 1);
        return total;
    }
}
