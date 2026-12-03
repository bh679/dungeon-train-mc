package games.brennan.dungeontrain.trader;

import games.brennan.dungeontrain.editor.PotPlantBandGate;
import games.brennan.dungeontrain.editor.PotPlantBandGate.Source;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.Level;

import java.util.Set;
import java.util.function.Predicate;

/**
 * Keeps a wandering trader's stock to blocks from bands the train has reached where the trader stands.
 * Biomes O' Plenty adds its plants and sands to the trader's pools; without this a trader in the first
 * overworld sells blocks from bands far ahead. Bands come from {@link PotPlantBandGate}: an item's
 * namespace names its band, and {@link PotPlantBandGate#reached} lists the bands reached at a world X.
 *
 * <p>{@code mixin.WanderingTraderStockMixin} hands vanilla's {@code updateTrades} the wrapped pools.
 * A gated generic listing answers {@code null}, which {@code addOffersFromItemListings} skips before
 * drawing another, so the trader still fills its five generic trades. The rare pool is rolled once, so
 * a gated rare listing re-rolls from the same pool instead.</p>
 */
public final class WanderingTraderBandGate {

    /** Re-rolls a gated rare listing gets before the trader goes without a rare trade. */
    static final int RARE_TRIES = 16;

    private WanderingTraderBandGate() {}

    /** The bands reached where {@code trader} stands: the train's bands in the overworld, none elsewhere. */
    public static Set<Source> reachedAt(Entity trader) {
        if (trader.level().dimension() != Level.OVERWORLD) return Set.of(Source.ANY);
        return PotPlantBandGate.reached(WorldGenCycle.fromConfig(), trader.getBlockX());
    }

    /** Whether an item may be sold where {@code reached} are the bands reached. */
    static boolean allows(ResourceLocation itemId, Set<Source> reached) {
        return reached.contains(PotPlantBandGate.sourceOf(itemId));
    }

    /** {@link #allows} for an offer's result. */
    public static Predicate<MerchantOffer> offerFilter(Set<Source> reached) {
        return offer -> allows(BuiltInRegistries.ITEM.getKey(offer.getResult().getItem()), reached);
    }

    /** The generic pool with each listing answering {@code null} for an offer {@code allowed} refuses. */
    public static VillagerTrades.ItemListing[] gateGeneric(
            VillagerTrades.ItemListing[] pool, Predicate<MerchantOffer> allowed) {
        VillagerTrades.ItemListing[] out = new VillagerTrades.ItemListing[pool.length];
        for (int i = 0; i < pool.length; i++) {
            VillagerTrades.ItemListing listing = pool[i];
            out[i] = (trader, rng) -> keep(listing.getOffer(trader, rng), allowed);
        }
        return out;
    }

    /**
     * The rare pool with each listing re-rolling from the pool, up to {@link #RARE_TRIES} times, when its
     * offer is refused; {@code null} when no try lands on an allowed offer.
     */
    public static VillagerTrades.ItemListing[] gateRare(
            VillagerTrades.ItemListing[] pool, Predicate<MerchantOffer> allowed) {
        VillagerTrades.ItemListing[] out = new VillagerTrades.ItemListing[pool.length];
        for (int i = 0; i < pool.length; i++) {
            VillagerTrades.ItemListing first = pool[i];
            out[i] = (trader, rng) -> rollRare(first, pool, allowed, trader, rng);
        }
        return out;
    }

    private static MerchantOffer rollRare(VillagerTrades.ItemListing first, VillagerTrades.ItemListing[] pool,
            Predicate<MerchantOffer> allowed, Entity trader, RandomSource rng) {
        MerchantOffer offer = keep(first.getOffer(trader, rng), allowed);
        for (int tries = 0; offer == null && tries < RARE_TRIES; tries++) {
            offer = keep(pool[rng.nextInt(pool.length)].getOffer(trader, rng), allowed);
        }
        return offer;
    }

    private static MerchantOffer keep(MerchantOffer offer, Predicate<MerchantOffer> allowed) {
        return offer != null && allowed.test(offer) ? offer : null;
    }
}
