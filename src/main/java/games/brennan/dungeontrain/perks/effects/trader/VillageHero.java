package games.brennan.dungeontrain.perks.effects.trader;

import games.brennan.dungeontrain.perks.BuiltPerks;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.PerkStats.Unit;
import games.brennan.dungeontrain.perks.Perks;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

/**
 * Trader tier 2 perk "Village Hero" (it took Reduced Reduction's star and id, so spent points carry
 * over): the first {@code rank} trades in each villager's list are cheaper, by a share that grows with
 * the points: 10%, 15%, 17.5%, 19.5%, 21%, then 1% more a point, up to {@link #MAX_DISCOUNT}.
 *
 * <p>Applied like vanilla's Hero of the Village, through the offer's special price, when trading
 * starts ({@code mixin/VillagerVillageHeroMixin}); vanilla clears special prices when trading stops,
 * so it never stacks.</p>
 */
public final class VillageHero {

    public static final String ID = "reduced-reduction";

    /** Discount at points 1 to 5, as Brennan set them. */
    private static final double[] LADDER = {0.10, 0.15, 0.175, 0.195, 0.21};
    /** Each point past the ladder adds this much. */
    static final double STEP_AFTER_LADDER = 0.01;
    /** The discount never goes past this. */
    static final double MAX_DISCOUNT = 0.50;

    private VillageHero() {}

    /** Marks Village Hero built; its stats are the discount and how many trades it covers. */
    public static void declare() {
        BuiltPerks.markBuilt(ID);
        PerkStats.register(ID, "discount", r -> PerkStats.num(discount(r) * 100.0, Unit.PERCENT));
        PerkStats.register(ID, "trades", r -> PerkStats.num(tradesCovered(r), Unit.PLAIN));
    }

    /** Share off each covered trade at {@code rank}; 0 at rank 0. */
    public static double discount(int rank) {
        if (rank <= 0) return 0.0;
        if (rank <= LADDER.length) return LADDER[rank - 1];
        double share = LADDER[LADDER.length - 1] + STEP_AFTER_LADDER * (rank - LADDER.length);
        return Math.min(MAX_DISCOUNT, share);
    }

    /** How many of a villager's trades are discounted: one a point. */
    public static int tradesCovered(int rank) {
        return Math.max(0, rank);
    }

    /** Emeralds off a trade whose first cost is {@code baseCount}: the share rounded down, at least 1 (as vanilla's hero discount). */
    static int emeraldsOff(int baseCount, double share) {
        if (share <= 0.0 || baseCount <= 0) return 0;
        return Math.max(1, (int) Math.floor(share * baseCount));
    }

    /** Lowers the first {@link #tradesCovered} offers for {@code player}'s rank. */
    public static void apply(Player player, MerchantOffers offers) {
        int rank = Perks.rank(player, ID);
        if (rank <= 0 || offers == null) return;
        double share = discount(rank);
        int count = Math.min(tradesCovered(rank), offers.size());
        for (int i = 0; i < count; i++) {
            MerchantOffer offer = offers.get(i);
            offer.addToSpecialPriceDiff(-emeraldsOff(offer.getBaseCostA().getCount(), share));
        }
    }
}
