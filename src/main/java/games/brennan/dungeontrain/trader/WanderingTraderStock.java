package games.brennan.dungeontrain.trader;

import games.brennan.dungeontrain.compat.DisposableCamera;
import games.brennan.dungeontrain.event.LiveEyeBoost;
import games.brennan.dungeontrain.event.LiveEyeLootResolver;
import games.brennan.dungeontrain.item.LiveHeadpiecePendingTag;
import games.brennan.dungeontrain.player.LiveStreamers;
import games.brennan.dungeontrain.player.ServerLiveStatus;
import games.brennan.dungeontrain.registry.ModItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The one Dungeon Train item every wandering trader carries, one in stock
 * ({@link games.brennan.dungeontrain.mixin.WanderingTraderStockMixin}).
 *
 * <p>The Live Eye is stocked pending, like a loot-rolled one, and decided each time the trades are opened
 * ({@link #settleLiveEye}), so what is on sale is always what is bought. When the buyer may not have one,
 * anyone on the server already does, or someone is streaming, a trader nobody has opened yet stocks
 * something else, and one opened before is sold out of it for good. Stock is rolled long before a player
 * looks (every world save asks for it), so the decision can't be made there. The album is the
 * {@link ModItems#YOUR_PHOTOALBUM} placeholder, which becomes the buyer's own album when taken in hand.</p>
 */
public final class WanderingTraderStock {

    /** A price that fits one stack is paid in emeralds; above it, in emerald blocks. */
    private static final int MAX_EMERALD_COST = 64;
    private static final int EMERALDS_PER_BLOCK = 9;

    /** One purchase, then sold out. Wandering traders never restock. */
    private static final int STOCK = 1;

    /** On the trader: a player has seen its trades. */
    private static final String NBT_OPENED = "dt_trades_opened";

    private static final ResourceLocation EDIBLE_BACKPACK =
        ResourceLocation.fromNamespaceAndPath("ediblebackpacks", "edible_backpack");
    private static final ResourceLocation GOLDEN_EDIBLE_BACKPACK =
        ResourceLocation.fromNamespaceAndPath("ediblebackpacks", "golden_edible_backpack");

    /** What a trader may carry. {@code weight} is its share of the roll, {@code priceEmeralds} its full price. */
    enum Ware {
        CAMERA(5, 6),
        EDIBLE_BACKPACK(3, 10),
        GOLDEN_EDIBLE_BACKPACK(1, 90),
        PHOTO_ALBUM(3, 6),
        LIVE_EYE(1, 40);

        final int weight;
        final int priceEmeralds;

        Ware(int weight, int priceEmeralds) {
            this.weight = weight;
            this.priceEmeralds = priceEmeralds;
        }
    }

    private WanderingTraderStock() {}

    /** The offer for a newly stocked trader, or empty when none of its wares are registered. */
    public static Optional<MerchantOffer> createOffer(RandomSource rng) {
        return createOffer(rng, true);
    }

    private static Optional<MerchantOffer> createOffer(RandomSource rng, boolean withLiveEye) {
        List<Ware> stocked = wares(withLiveEye).stream()
            .filter(ware -> !stackOf(ware).isEmpty())
            .toList();
        if (stocked.isEmpty()) return Optional.empty();
        Ware ware = pick(rng.nextInt(totalWeight(stocked)), stocked);
        return Optional.of(new MerchantOffer(costOf(ware.priceEmeralds), stackOf(ware), STOCK, 0, 0.0f));
    }

    /** What a trader may roll. Pure for the tests. */
    static List<Ware> wares(boolean withLiveEye) {
        return Arrays.stream(Ware.values())
            .filter(ware -> withLiveEye || ware != Ware.LIVE_EYE)
            .toList();
    }

    /**
     * {@code buyer} is about to see {@code trader}'s trades: settle any Live Eye on sale. One they may have
     * becomes a real one; otherwise it is swapped for another ware, or sold out if the trader has been
     * opened before.
     */
    public static void settleLiveEye(WanderingTrader trader, ServerPlayer buyer) {
        CompoundTag data = trader.getPersistentData();
        boolean openedBefore = data.getBoolean(NBT_OPENED);
        data.putBoolean(NBT_OPENED, true);
        MerchantOffers offers = trader.getOffers();
        if (offers.stream().noneMatch(WanderingTraderStock::sellsLiveEye)) return;
        if (mayBuyLiveEye(buyer)) {
            offers.stream().filter(WanderingTraderStock::sellsLiveEye)
                .forEach(offer -> LiveHeadpiecePendingTag.makeReal(offer.getResult()));
        } else {
            withdraw(offers, WanderingTraderStock::sellsLiveEye, openedBefore,
                () -> createOffer(trader.getRandom(), false));
        }
    }

    /** The Live Eye was bought: the same as finding one. */
    public static void onSold(ServerPlayer buyer, MerchantOffer offer) {
        if (!sellsLiveEye(offer)) return;
        LiveEyeBoost.disarm("trader");
        LiveEyeLootResolver.markSeen(buyer);
    }

    /** A Live Eye still in stock, decided or not. */
    private static boolean sellsLiveEye(MerchantOffer offer) {
        return LiveHeadpiecePendingTag.isPending(offer.getResult())
            || LiveHeadpiecePendingTag.isUnclaimed(offer.getResult());
    }

    private static boolean mayBuyLiveEye(ServerPlayer buyer) {
        return LiveEyeLootResolver.mayGrant(buyer)
            && !ServerLiveStatus.isLiveForEyes(buyer.server)
            && !isLiveEyeTaken(buyer.server);
    }

    /** True while an online player has a Live Eye (worn, carried, ender chest or backpack) or is streaming. */
    private static boolean isLiveEyeTaken(MinecraftServer server) {
        return LiveStreamers.any(server) != null
            || server.getPlayerList().getPlayers().stream().anyMatch(LiveEyeLootResolver::holdsLiveEye);
    }

    /**
     * Take every offer {@code which} picks off sale: sold out when the trader was {@code openedBefore} (or
     * nothing else can be stocked), else swapped for {@code other}. Pure for the tests.
     */
    static void withdraw(MerchantOffers offers, Predicate<MerchantOffer> which, boolean openedBefore,
                         Supplier<Optional<MerchantOffer>> other) {
        for (int i = 0; i < offers.size(); i++) {
            MerchantOffer offer = offers.get(i);
            if (!which.test(offer)) continue;
            Optional<MerchantOffer> swap = openedBefore ? Optional.empty() : other.get();
            if (swap.isPresent()) offers.set(i, swap.get());
            else offer.setToOutOfStock();
        }
    }

    static int totalWeight(List<Ware> wares) {
        return wares.stream().mapToInt(ware -> ware.weight).sum();
    }

    /** The ware a roll lands on. {@code roll} is uniform in [0, {@link #totalWeight}). Pure for the tests. */
    static Ware pick(int roll, List<Ware> wares) {
        int remaining = roll;
        for (Ware ware : wares) {
            if (remaining < ware.weight) return ware;
            remaining -= ware.weight;
        }
        throw new IllegalArgumentException("roll " + roll + " is past the total weight of " + wares);
    }

    /** Emerald blocks a price takes when it won't fit one stack of emeralds. Pure for the tests. */
    static int blocksFor(int priceEmeralds) {
        return Math.min(MAX_EMERALD_COST, (priceEmeralds + EMERALDS_PER_BLOCK - 1) / EMERALDS_PER_BLOCK);
    }

    private static ItemCost costOf(int priceEmeralds) {
        return priceEmeralds <= MAX_EMERALD_COST
            ? new ItemCost(Items.EMERALD, priceEmeralds)
            : new ItemCost(Items.EMERALD_BLOCK, blocksFor(priceEmeralds));
    }

    private static ItemStack stackOf(Ware ware) {
        return switch (ware) {
            case CAMERA -> DisposableCamera.create();
            case EDIBLE_BACKPACK -> stackOfId(EDIBLE_BACKPACK);
            case GOLDEN_EDIBLE_BACKPACK -> stackOfId(GOLDEN_EDIBLE_BACKPACK);
            case PHOTO_ALBUM -> new ItemStack(ModItems.YOUR_PHOTOALBUM.get());
            case LIVE_EYE -> pendingLiveEye();
        };
    }

    /** Another mod's item by id; empty when that mod's item isn't registered. */
    private static ItemStack stackOfId(ResourceLocation id) {
        Item item = BuiltInRegistries.ITEM.get(id);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    private static ItemStack pendingLiveEye() {
        ItemStack eye = new ItemStack(ModItems.LIVE_HEADPIECE.get());
        LiveHeadpiecePendingTag.markPending(eye);
        return eye;
    }
}
