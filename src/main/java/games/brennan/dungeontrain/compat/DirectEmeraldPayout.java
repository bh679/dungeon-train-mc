package games.brennan.dungeontrain.compat;

import games.brennan.tradeeverything.trade.SyntheticOfferFactory;
import net.minecraft.core.component.DataComponentPredicate;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

/**
 * Skips the middle step when Trade Everything pays in goods the same villager buys straight back:
 * a slime block for 6 leather, beside a row taking 6 leather for 1 emerald, pays the emerald.
 *
 * <p>Only when the goods fill the row exactly (or an exact number of times), so nothing is lost.
 * A row discounted below its normal price is left alone: its few uses are what limit that bargain,
 * and the Trade Anything row never runs out.</p>
 */
public final class DirectEmeraldPayout {

    /** Full price in the offer's demand field, where Trade Everything carries a tired villager's percentage. */
    private static final double PERCENT = SyntheticOfferFactory.FULL_PRICE_PERCENT;

    private DirectEmeraldPayout() {}

    /** {@code quote} paying emeralds instead, or {@code quote} itself when no row matches exactly. */
    public static MerchantOffer apply(MerchantOffer quote, MerchantOffers offers) {
        Item goods = quote.getResult().getItem();
        if (goods == Items.EMERALD || goods == Items.EMERALD_BLOCK) return quote;
        int count = quote.getResult().getCount();
        int best = 0;
        for (MerchantOffer row : offers) {
            if (!buysForEmeralds(row, goods)) continue;
            best = Math.max(best, emeralds(count, row.getItemCostA().count(), row.getCostA().getCount(),
                row.getResult().getCount(), Items.EMERALD.getDefaultMaxStackSize()));
        }
        return best > 0 ? payingEmeralds(quote, best) : quote;
    }

    /** A villager's own row taking only plain {@code goods}, for plain emeralds. */
    private static boolean buysForEmeralds(MerchantOffer row, Item goods) {
        if (SyntheticOfferFactory.isSynthetic(row) || !row.getResult().is(Items.EMERALD)) return false;
        ItemCost cost = row.getItemCostA();
        return row.getItemCostB().isEmpty()
            && cost.item().value() == goods
            && cost.components().equals(DataComponentPredicate.EMPTY);
    }

    private static MerchantOffer payingEmeralds(MerchantOffer quote, int emeralds) {
        MerchantOffer direct = SyntheticOfferFactory.priced(
            quote.getCostA(), quote.getItemCostA().count(), Items.EMERALD, emeralds);
        int percent = quote.getDemand();
        // Half a percent up: the factory floors, and 29 / 100.0 * 100 is 28.99….
        return percent > 0 ? SyntheticOfferFactory.withDemandPercent(direct, (percent + 0.5) / PERCENT) : direct;
    }

    /**
     * Emeralds {@code goodsCount} goods buy from a row, or 0 when they don't fill it exactly, the
     * row is discounted, or the emeralds overflow a stack. Package-private for unit tests.
     *
     * @param basePrice goods the row takes normally
     * @param livePrice goods it takes right now
     */
    static int emeralds(int goodsCount, int basePrice, int livePrice, int emeraldsPerTrade, int maxStack) {
        if (goodsCount <= 0 || basePrice <= 0 || emeraldsPerTrade <= 0) return 0;
        if (livePrice < basePrice || goodsCount % livePrice != 0) return 0;
        int total = goodsCount / livePrice * emeraldsPerTrade;
        return total <= maxStack ? total : 0;
    }
}
