package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.market.MarketWire;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Items the Riding Trader never handles: the Cosmic Apple, on its own or packed inside a shulker box or
 * bundle. Checked wherever an item could enter a trade: the sell and payment slots, asks, the item book.
 */
public final class Untradable {

    /**
     * The one nesting limit for trading: deep enough for a bundle in a shulker box in a bundle; anything
     * deeper is refused outright. Listing, delivery ({@code MarketLotCheck}) and the relay
     * ({@code market-hash.js} {@code UNTRADABLE_DEPTH}) must all use this value, or a lot that lists can
     * never be delivered.
     */
    public static final int MAX_DEPTH = 4;
    private static final ResourceLocation COSMIC_APPLE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "cosmic_apple");

    private Untradable() {}

    /** By registry id, so it also answers before (or without) the mod's items being registered. */
    public static boolean is(Item item) {
        return COSMIC_APPLE.equals(BuiltInRegistries.ITEM.getKey(item));
    }

    /** True when {@code stack} is, or holds anywhere inside it, an untradable item. */
    public static boolean holds(ItemStack stack) {
        return holds(stack, 0);
    }

    private static boolean holds(ItemStack stack, int depth) {
        if (stack.isEmpty()) return false;
        if (is(stack.getItem())) return true;
        List<ItemStack> inside = MarketWire.contents(stack);
        if (inside.isEmpty()) return false;
        if (depth >= MAX_DEPTH) return true;
        for (ItemStack s : inside) {
            if (holds(s, depth + 1)) return true;
        }
        return false;
    }
}
