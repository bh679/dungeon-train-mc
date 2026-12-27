package games.brennan.dungeontrain.trader;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

/**
 * Lets the item a player puts in pick its own trade. Vanilla checks only the clicked trade from then on,
 * so an item meant for any other row, the Trade Anything row included, showed no result.
 *
 * <p>The clicked trade keeps the boxes while everything in them could be its payment: too few items, half
 * of a two-item price or a sold-out trade still show nothing, so leftovers never slide into a worse trade.</p>
 */
public final class TradeFallback {

    private TradeFallback() {}

    /** Whether the clicked trade ({@code selected}) can be set aside because a box holds something it doesn't take. */
    public static boolean applies(MerchantOffers offers, ItemStack first, ItemStack second, int selected) {
        if (selected <= 0 || selected >= offers.size()) return false; // vanilla already checks every trade
        MerchantOffer clicked = offers.get(selected);
        return !couldPay(clicked, first) || !couldPay(clicked, second);
    }

    private static boolean couldPay(MerchantOffer offer, ItemStack stack) {
        return stack.isEmpty()
            || offer.getItemCostA().test(stack)
            || offer.getItemCostB().filter(cost -> cost.test(stack)).isPresent();
    }
}
