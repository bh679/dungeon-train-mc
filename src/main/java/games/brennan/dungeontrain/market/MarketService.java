package games.brennan.dungeontrain.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.nap.NapWake;
import games.brennan.dungeontrain.trader.consign.EmeraldPrice;
import games.brennan.dungeontrain.trader.consign.Untradable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * The consignment trader market, as the trader and his screens use it. Every consignment trader is a
 * counter onto the same relay-held market. Server side only; every method is called on the server
 * thread and every future completes on it.
 *
 * <p><b>Items handed in</b> ({@link #sell}, {@link #buy}, {@link #offer}): the caller has already taken
 * the stacks out of the player's inventory or menu and hands them over; from then on the market owns
 * them. They go into escrow at once (saved with the inventory), and come back to the player if the
 * relay refuses. A {@code pending} result means the relay couldn't be reached and the request will be
 * retried; the items are safe.</p>
 *
 * <p><b>Visits</b>: {@link #openVisit} when the seller opens a trader; opening one again continues the
 * same visit. It ends only when the trader it was opened with despawns ({@link #traderGone}): then the
 * offers it showed that the seller didn't accept or reject go back to their buyers. Closing the window,
 * logging out, dying or a restart leave it open ({@link MarketVisits} keeps it with the player); the
 * relay closes one left silent for 14 days.</p>
 *
 * <p>On in every build; a server started with {@code -Ddungeontrain.market=false} turns it off. The
 * relay keeps the market dark on caps it hasn't been switched on for. Nothing reaches the relay for a
 * player who hasn't granted network access ({@link NetworkConsentMirror}).</p>
 */
public final class MarketService {

    /** Stacks per ask, payment and offer (the relay's limit). */
    public static final int MAX_STACKS = 8;
    /** Chat line: items from a deal stayed with the Riding Trader because the inventory and backpack were full. */
    public static final String LEFT_WITH_TRADER = "chat.dungeontrain.broker.left_with_trader";

    private static volatile MarketClient client;
    /**
     * Per player, the display row of what a Riding Trader holds up for them: the oldest thing in their
     * Collect box, else an item from the newest offer on their listings ({@link #waitingRow}).
     * Refreshed on the background pass (every 20 minutes while they're online, {@code MarketEvents}),
     * after each visit closes and after collecting. A refresh that lands after they logged out is dropped.
     */
    private static final Map<UUID, JsonObject> WAITING = new ConcurrentHashMap<>();

    private MarketService() {}

    /** On unless the JVM runs with {@code -Ddungeontrain.market=false}. */
    public static boolean enabled() {
        return enabledBy(System.getProperty(SWITCH));
    }

    /** The off switch's property name. */
    static final String SWITCH = "dungeontrain.market";

    static boolean enabledBy(@Nullable String value) {
        return !"false".equalsIgnoreCase(value == null ? null : value.trim());
    }

    /** Whether the market is open in this world (enabled, started, and not a backup copy). */
    public static boolean isOpen() {
        MarketClient c = client;
        return enabled() && c != null && !c.ledger().isClosed();
    }

    /** This world's ledger while the market runs, else null. */
    @Nullable
    static MarketLedger ledger() {
        MarketClient c = client;
        return c == null ? null : c.ledger();
    }

    /** A world's market id and its counter as it stood. */
    public record WorldCount(String worldId, long counter) {}

    /**
     * This world's market id and counter as they stand, for an upload that only reports them (the counter is
     * not raised); null while no market runs here.
     */
    @Nullable
    public static WorldCount worldCount() {
        MarketLedger l = ledger();
        return l == null ? null : new WorldCount(l.worldId(), l.counter());
    }

    /**
     * Whether {@code player} may trade here: the world is open and their own saved file is not older than
     * the ledger's record of it ({@link MarketLedger#admits}). Server thread.
     */
    public static boolean isOpenFor(ServerPlayer player) {
        MarketLedger l = ledger();
        if (!enabled() || l == null) return false;
        // Between two worlds: the nap is taken, or not yet saved into this one. Asked before the ledger, which
        // would remember a "no" for good.
        if (l.isHandedOver() || NapWake.isWaking(player.getUUID())) return false;
        MarketPlayerData d = MarketEscrows.data(player);
        return l.admits(player.getUUID(), d.worldId(), d.seq()) == MarketLedger.Admission.OPEN;
    }

    // ---- lifecycle (MarketEvents) ------------------------------------------------------------------

    static void start(MinecraftServer server) {
        if (!enabled()) return;
        String marked = MarketWorldMark.read(server);
        MarketHandOver.Carried carried = NapWake.carriedMarket().orElse(null);
        MarketLedger ledger = MarketLedger.load(server.getWorldPath(LevelResource.ROOT).resolve("data"), marked, carried);
        if (marked == null && (carried != null || !ledger.isClosed())) MarketWorldMark.write(server, ledger.worldId());
        client = new MarketClient(MarketService::baseUrl, ledger);
    }

    static void stop() {
        MarketClient c = client;
        client = null;
        MarketVisits.clear();
        WAITING.clear();
        if (c != null) {
            c.shutdown();
            // Its trade records are written in the background: finish them before a reopened world loads it.
            c.ledger().close(java.time.Duration.ofSeconds(2));
        }
    }

    /**
     * {@code player} is napping and this world ends: its market record, for the nap to carry. From here on this
     * world sends no market call, so nothing can move past what the nap holds; {@link #takeBack} undoes it when
     * the nap isn't saved. Null when this world never ran the market. Server thread.
     */
    @Nullable
    public static MarketHandOver handOver(ServerPlayer player) {
        MarketLedger l = ledger();
        if (l != null) return l.handOver(player.getUUID());
        return MarketHandOver.read(player.server.getWorldPath(LevelResource.ROOT), player.getUUID());
    }

    /** The nap wasn't saved: this world's market goes on. */
    public static void takeBack() {
        MarketLedger l = ledger();
        if (l != null) l.takeBack();
    }

    static String baseUrl() {
        return DungeonTrain.relayBaseUrl();
    }

    // ---- reading -----------------------------------------------------------------------------------

    /** A page of listings, newest first. {@code query} filters by item id or name. */
    public static CompletableFuture<MarketResult> browse(ServerPlayer player, int page, String query) {
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("page", page);
            b.addProperty("q", query == null ? "" : query);
            return read(player, c, "/market/browse", b);
        });
    }

    /**
     * Every open listing id in the player's market, oldest first. Ids are stable and never reused, so
     * a broker can shuffle this set with his own seed and show the same picks each visit
     * ({@code trader/broker/BrokerBrowse.pick}). Data: {@code {ids:[…]}}.
     */
    public static CompletableFuture<MarketResult> openListingIds(ServerPlayer player) {
        return withAccount(player, (c, acc) -> read(player, c, "/market/open-ids", acc.body()));
    }

    /**
     * The listing ids a broker with {@code browseSeed} shows this player, chosen by the relay exactly as
     * {@code BrokerBrowse.pick} would over every open id (their own listings left out), so the window
     * never needs the whole open set. Data: {@code {ids:[…]}}; an older relay answers 404 (use
     * {@link #openListingIds} then).
     */
    public static CompletableFuture<MarketResult> picks(ServerPlayer player, long browseSeed, int limit) {
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("seed", Long.toString(browseSeed)); // a string: JSON numbers lose precision past 2^53
            b.addProperty("limit", Math.max(1, Math.min(20, limit)));
            return read(player, c, "/market/picks", b);
        });
    }

    /** The listings among {@code ids} (up to 20) still open, in that order. Data: {@code {listings:[…]}}. */
    public static CompletableFuture<MarketResult> listingsByIds(ServerPlayer player, List<String> ids) {
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            JsonArray arr = new JsonArray();
            ids.stream().limit(20).forEach(arr::add);
            b.add("ids", arr);
            return read(player, c, "/market/listings", b);
        });
    }

    /**
     * Whether something waits for this player at any broker (items to collect, offers to decide).
     * Cached ({@link #WAITING}); never blocks.
     */
    public static boolean hasNewsFor(UUID player) {
        return isOpen() && WAITING.containsKey(player);
    }

    /** What a Riding Trader holds up for this player, or {@link ItemStack#EMPTY}. Never blocks. */
    public static ItemStack waitingItemFor(UUID player) {
        if (!isOpen()) return ItemStack.EMPTY;
        JsonObject row = WAITING.get(player);
        return row == null ? ItemStack.EMPTY : stackOf(row);
    }

    static void forgetNews(UUID player) {
        WAITING.remove(player);
    }

    /**
     * Refresh what a trader holds up for {@code player} from a {@code /market/box} answer the caller
     * already has (the open trader window reads it anyway), with no extra relay read. Server thread,
     * player online.
     */
    public static void noteBox(UUID player, @Nullable JsonObject boxData) {
        JsonObject row = waitingRow(boxData);
        if (row == null) WAITING.remove(player);
        else WAITING.put(player, row);
    }

    /** Whether a held-up row is cached for {@code player}, whatever the market's state. For tests. */
    static boolean hasWaitingRow(UUID player) {
        return WAITING.containsKey(player);
    }

    /**
     * The display row a trader holds up, from a {@code /market/box} answer: the oldest thing in the Collect
     * box, else the first item of the newest offer on the player's listings; null when nothing waits.
     * A row the market is still checking ({@code screen: "pending"}) is never picked: players are never
     * shown that anything is being checked. Held offers never reach this answer at all. Pure.
     */
    @Nullable
    static JsonObject waitingRow(@Nullable JsonObject box) {
        if (box == null) return null;
        if (box.has("box") && box.get("box").isJsonArray()) {
            for (com.google.gson.JsonElement e : box.getAsJsonArray("box")) {
                if (!e.isJsonObject()) continue;
                JsonObject lot = e.getAsJsonObject();
                if (lot.has("screen") && "pending".equals(lot.get("screen").getAsString())) continue;
                if (lot.has("item") && lot.get("item").isJsonObject()) return lot.getAsJsonObject("item");
            }
        }
        JsonObject newest = null;
        long newestTs = Long.MIN_VALUE;
        if (box.has("listings") && box.get("listings").isJsonArray()) {
            for (com.google.gson.JsonElement l : box.getAsJsonArray("listings")) {
                if (!l.isJsonObject() || !l.getAsJsonObject().has("offers")) continue;
                for (com.google.gson.JsonElement o : l.getAsJsonObject().getAsJsonArray("offers")) {
                    if (!o.isJsonObject()) continue;
                    JsonObject offer = o.getAsJsonObject();
                    long ts = offer.has("ts") ? offer.get("ts").getAsLong() : 0L;
                    if (!offer.has("items") || offer.getAsJsonArray("items").isEmpty() || ts < newestTs) continue;
                    com.google.gson.JsonElement first = offer.getAsJsonArray("items").get(0);
                    if (!first.isJsonObject()) continue;
                    newest = first.getAsJsonObject();
                    newestTs = ts;
                }
            }
        }
        return newest;
    }

    /** A display row as a stack to hold up: its item and count (capped to a stack); empty when unknown. Pure. */
    static ItemStack stackOf(JsonObject row) {
        if (row == null || !row.has("id")) return ItemStack.EMPTY;
        net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(row.get("id").getAsString());
        if (id == null) return ItemStack.EMPTY;
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id)
            .filter(item -> item != net.minecraft.world.item.Items.AIR)
            .map(item -> {
                ItemStack stack = new ItemStack(item);
                int count = row.has("count") ? row.get("count").getAsInt() : 1;
                stack.setCount(Math.max(1, Math.min(count, stack.getMaxStackSize())));
                return stack;
            })
            .orElse(ItemStack.EMPTY);
    }

    /** One listing, with its offer count and the player's own pending offers on it. */
    public static CompletableFuture<MarketResult> listing(ServerPlayer player, String listingId) {
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("listingId", listingId);
            return read(player, c, "/market/listing", b);
        });
    }

    /**
     * One pending offer on the player's own listing, with each offered stack's full item (blob), for the
     * offer's detail view. An older relay answers an error: the view then shows the display rows alone.
     */
    public static CompletableFuture<MarketResult> offerItems(ServerPlayer player, String offerId) {
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("offerId", offerId);
            return read(player, c, "/market/offer-items", b);
        });
    }

    /** The player's Collect box, their listings (with offers) and their open offers. */
    public static CompletableFuture<MarketResult> box(ServerPlayer player) {
        return withAccount(player, (c, acc) -> read(player, c, "/market/box", acc.body()));
    }

    /** What listing {@code stack} would cost right now: {@code open, max, percent, fee, value}. Reads the box. */
    public static CompletableFuture<MarketResult> quote(ServerPlayer player, ItemStack stack) {
        long value = MarketValue.of(stack);
        long elytra = MarketValue.elytraPart(stack);
        return box(player).thenApply(r -> r.ok() ? MarketResult.success(quoteFor(value, elytra, r.data().get("open").getAsInt())) : r);
    }

    /**
     * {@link #quote} for a caller that already has the player's open listing count (from a box it just
     * read): no relay call. Completes at once.
     */
    public static CompletableFuture<MarketResult> quote(ServerPlayer player, ItemStack stack, int openKnown) {
        if (!isOpenFor(player)) return CompletableFuture.completedFuture(MarketResult.failure("unavailable"));
        return CompletableFuture.completedFuture(MarketResult.success(
            quoteFor(MarketValue.of(stack), MarketValue.elytraPart(stack), Math.max(0, openKnown))));
    }

    /** The quote body for an item worth {@code value} with {@code open} listings open. Pure. */
    static JsonObject quoteFor(long value, int open) {
        return quoteFor(value, 0, open);
    }

    /** As {@link #quoteFor(long, int)}, where {@code elytra} of the value is elytras. Pure. */
    static JsonObject quoteFor(long value, long elytra, int open) {
        JsonObject q = new JsonObject();
        q.addProperty("open", open);
        q.addProperty("max", MarketFee.MAX_OPEN_LISTINGS);
        q.addProperty("percent", MarketFee.percent(open));
        q.addProperty("fee", MarketFee.emeralds(value, elytra, open));
        q.addProperty("value", value);
        return q;
    }

    // ---- items handed in ---------------------------------------------------------------------------

    /**
     * List {@code stack} with an exact {@code ask} (stacks wanted, not taken), an emerald {@code price}
     * (0 for none; the buyer pays it in the payment slots, {@link EmeraldPrice}), a {@code book} note of
     * what else the seller will take, or both; at least one. A note alone means offers only. {@code openBefore} is the {@code open} from the {@link #quote} the player
     * saw; the fee is charged from it, and the relay refuses ({@code fee_changed}) if it went stale.
     */
    public static CompletableFuture<MarketResult> sell(ServerPlayer player, ItemStack stack, List<ItemStack> ask,
                                                     int price, String book, int openBefore) {
        if (stack == null || stack.isEmpty()) return CompletableFuture.completedFuture(MarketResult.failure("no_items"));
        if (!isOpenFor(player)) return refused(player, List.of(stack), "unavailable");
        if (refusedOnDelivery(stack)
            || (ask != null && ask.stream().anyMatch(s -> s != null && Untradable.holds(s)))) {
            return refused(player, List.of(stack), UNTRADABLE);
        }
        if (HackedTradeCheck.holdsUnverifiedHack(stack)) return refused(player, List.of(stack), HackedTradeCheck.HACKED);
        if (!canTravel(player, List.of(stack))) return refused(player, List.of(stack), TOO_BIG);
        if (ask != null && !ask.isEmpty() && clean(ask) == null) return refused(player, List.of(stack), "bad_ask");
        ask = ask == null ? null : clean(ask);
        boolean hasAsk = ask != null && !ask.isEmpty();
        boolean hasPrice = price > 0;
        if (price < 0 || price > EmeraldPrice.MAX) return refused(player, List.of(stack), "bad_ask");
        if (!hasAsk && !hasPrice && (book == null || book.isBlank())) return refused(player, List.of(stack), "no_terms");
        int fee = MarketFee.emeralds(MarketValue.of(stack), MarketValue.elytraPart(stack), openBefore);
        if (fee < 0) return refused(player, List.of(stack), "too_many_listings");
        // The trader's fee is the seller's alone, taken from the inventory: emeralds or blocks, with change.
        if (!MarketGive.takeEmeraldValue(player, fee)) return refused(player, List.of(stack), "need_emeralds");
        JsonObject req = new JsonObject();
        req.addProperty("openBefore", openBefore);
        if (hasAsk) {
            JsonArray a = new JsonArray();
            for (ItemStack s : ask) a.add(MarketWire.display(s, 0, player.registryAccess()));
            req.add("ask", a);
        }
        if (hasPrice) req.addProperty("price", price);
        // A note may ride beside an exact ask; a note alone means offers only.
        if (book != null && !book.isBlank()) req.addProperty("book", book);
        return granting(player, MarketAdvancements.LISTED, escrowed(player, "list", List.of(stack), fee, req));
    }

    /**
     * Pay a listing's exact ask with {@code payment}, its emerald price included (emeralds and blocks
     * by value, {@link EmeraldPrice}); the item is collected on the spot.
     */
    public static CompletableFuture<MarketResult> buy(ServerPlayer player, String listingId, List<ItemStack> handed) {
        List<ItemStack> payment = clean(handed);
        if (payment == null) return refused(player, nonEmpty(handed), "bad_items");
        if (!isOpenFor(player)) return refused(player, payment, "unavailable");
        if (payment.stream().anyMatch(MarketService::refusedOnDelivery)) return refused(player, payment, UNTRADABLE);
        if (payment.stream().anyMatch(HackedTradeCheck::holdsUnverifiedHack)) return refused(player, payment, HackedTradeCheck.HACKED);
        if (!canTravel(player, payment)) return refused(player, payment, TOO_BIG);
        JsonObject req = new JsonObject();
        req.addProperty("listingId", listingId);
        MinecraftServer server = player.getServer();
        return escrowed(player, "buy", payment, 0, req).thenCompose(r -> {
            if (!r.ok() || !r.data().has("lotId")) return CompletableFuture.completedFuture(r);
            String lotId = r.data().get("lotId").getAsString();
            ServerPlayer p = server.getPlayerList().getPlayer(player.getUUID());
            if (p == null) return CompletableFuture.completedFuture(r);
            return collect(p, List.of(lotId)).thenApply(c -> tellLeft(server, player.getUUID(), c, 1, r));
        });
    }

    /** Leave an offer of {@code items} on a listing; they are held until the seller decides. */
    public static CompletableFuture<MarketResult> offer(ServerPlayer player, String listingId, List<ItemStack> handed) {
        List<ItemStack> items = clean(handed);
        if (items == null) return refused(player, nonEmpty(handed), "bad_items");
        if (!isOpenFor(player)) return refused(player, items, "unavailable");
        if (items.stream().anyMatch(MarketService::refusedOnDelivery)) return refused(player, items, UNTRADABLE);
        if (items.stream().anyMatch(HackedTradeCheck::holdsUnverifiedHack)) return refused(player, items, HackedTradeCheck.HACKED);
        if (!canTravel(player, items)) return refused(player, items, TOO_BIG);
        JsonObject req = new JsonObject();
        req.addProperty("listingId", listingId);
        return granting(player, MarketAdvancements.MADE_OFFER, escrowed(player, "offer", items, 0, req));
    }

    // ---- relay-side moves (no items in hand) -------------------------------------------------------

    /**
     * Take back an offer: once the relay confirms it was still open, its items are collected straight
     * into the player's inventory (whatever doesn't fit stays in their Collect box).
     */
    public static CompletableFuture<MarketResult> withdrawOffer(ServerPlayer player, String offerId) {
        return collectingReturned(player, simple(player, "/market/withdraw-offer", "offerId", offerId));
    }

    /**
     * Take back one of the player's own listings: once the relay confirms it was still open, the item is
     * collected straight into the inventory (it stays in the Collect box if the inventory is full).
     */
    public static CompletableFuture<MarketResult> cancel(ServerPlayer player, String listingId) {
        return collectingReturned(player, simple(player, "/market/cancel", "listingId", listingId));
    }

    /** Once the market confirms {@code call}, grant the player its Riding Trader advancement ({@link MarketAdvancements}). */
    private static CompletableFuture<MarketResult> granting(ServerPlayer player, String actionId,
                                                            CompletableFuture<MarketResult> call) {
        MinecraftServer server = player.getServer();
        UUID id = player.getUUID();
        return call.thenApply(r -> {
            if (r != null && r.ok()) MarketAdvancements.grant(server, id, actionId);
            return r;
        });
    }

    /** After an ok answer naming {@code lotIds} now in the player's box, collect them on the spot. */
    private static CompletableFuture<MarketResult> collectingReturned(ServerPlayer player,
                                                                      CompletableFuture<MarketResult> call) {
        MinecraftServer server = player.getServer();
        return call.thenCompose(r -> {
            if (!r.ok() || !r.data().has("lotIds")) return CompletableFuture.completedFuture(r);
            List<String> lotIds = new ArrayList<>();
            r.data().getAsJsonArray("lotIds").forEach(e -> lotIds.add(e.getAsString()));
            ServerPlayer p = server.getPlayerList().getPlayer(player.getUUID());
            if (p == null || lotIds.isEmpty()) return CompletableFuture.completedFuture(r);
            return collect(p, lotIds).thenApply(c -> tellLeft(server, player.getUUID(), c, lotIds.size(), r));
        });
    }

    /**
     * After an on-the-spot collect: when some of the {@code requested} lots stayed in the Collect box because
     * the inventory and backpack were full, say so in chat. Returns {@code r} unchanged. Server thread.
     */
    private static MarketResult tellLeft(MinecraftServer server, UUID playerId, MarketResult collected, int requested,
                                         MarketResult r) {
        if (MarketDelivery.leftForLackOfRoom(collected, requested) == 0) return r;
        ServerPlayer p = server.getPlayerList().getPlayer(playerId);
        if (p != null) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.translatable(LEFT_WITH_TRADER)
                .withStyle(net.minecraft.ChatFormatting.GRAY));
        }
        return r;
    }

    public static CompletableFuture<MarketResult> reject(ServerPlayer player, String offerId) {
        return simple(player, "/market/reject", "offerId", offerId);
    }

    /**
     * Accept an offer shown in the player's open visit. Once the relay confirms, the payment is collected
     * straight into the inventory (whatever doesn't fit stays in the Collect box).
     */
    public static CompletableFuture<MarketResult> accept(ServerPlayer player, String offerId) {
        String visitId = MarketVisits.get(player.getUUID()).map(MarketVisits.Visit::visitId).orElse(null);
        if (visitId == null) return CompletableFuture.completedFuture(MarketResult.failure("no_visit"));
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("visitId", visitId);
            b.addProperty("offerId", offerId);
            return collectingReturned(player, mutate(player, c, "/market/accept", b));
        });
    }

    /**
     * The seller opened {@code trader}'s screen: open their visit, or continue the open one. Every offer it
     * has shown is one the seller can decide, and one that goes back if the visit's trader despawns. The
     * visit follows the trader opened last.
     */
    public static CompletableFuture<MarketResult> openVisit(ServerPlayer player, @Nullable UUID trader) {
        MinecraftServer server = player.getServer();
        UUID id = player.getUUID();
        return withAccount(player, (c, acc) -> mutate(player, c, "/market/visit/open", acc.body()).thenApplyAsync(r -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null && r.ok() && r.data().has("visitId")) {
                MarketVisits.put(p, new MarketVisits.Visit(r.data().get("visitId").getAsString(), trader));
            }
            return r;
        }, server));
    }

    /** {@link #openVisit} with no trader (the debug command): it then only ends by {@link #closeVisit}. */
    public static CompletableFuture<MarketResult> openVisit(ServerPlayer player) {
        return openVisit(player, null);
    }

    /** A trader despawned: end the visit of every seller whose visit belongs to it. */
    public static void traderGone(MinecraftServer server, UUID trader) {
        MarketVisits.markGone(trader);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (MarketVisits.get(p.getUUID()).map(v -> trader.equals(v.trader())).orElse(false)) closeVisit(p);
        }
    }

    /**
     * Logging in: pick the visit back up, and end it now if its trader despawned while they were away
     * and the player allows network access. Otherwise {@link #tick} ends it once they do.
     */
    static void resumeVisit(ServerPlayer player) {
        MarketVisits.load(player).ifPresent(v -> {
            if (NapWake.isWaking(player.getUUID())) {
                // Its trader went with the napped world. The first pass once the wake is saved ends the visit.
                if (v.trader() != null) MarketVisits.markGone(v.trader());
                return;
            }
            if (MarketVisits.isGone(v.trader()) && NetworkConsentMirror.isGranted(player)) closeVisit(player);
        });
    }

    /** Logging out: the visit stays open (saved with the player). */
    static void forgetVisit(UUID player) {
        MarketVisits.unload(player);
    }

    /** End the visit: the offers it showed that are still undecided go back to their buyers. */
    public static CompletableFuture<MarketResult> closeVisit(ServerPlayer player) {
        String visitId = MarketVisits.remove(player).map(MarketVisits.Visit::visitId).orElse(null);
        if (visitId == null) return CompletableFuture.completedFuture(MarketResult.success(null));
        UUID id = player.getUUID();
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("visitId", visitId);
            return mutate(player, c, "/market/visit/close", b).thenApply(r -> {
                refreshNews(player.getServer(), c, id, acc);
                return r;
            });
        });
    }

    /**
     * Re-read what waits for this player (the Collect box and offers), for the trader's held-up item.
     * Applied on the server thread, and only while they're still online: a late answer must not bring
     * back a row their logout cleared.
     */
    private static void refreshNews(MinecraftServer server, MarketClient c, UUID id, MarketAccount.Account acc) {
        if (server == null) return;
        c.read("/market/box", acc.body()).thenAcceptAsync(r -> applyNews(id, r, server.getPlayerList().getPlayer(id) != null), server);
    }

    /** Apply one news answer. Package-private for tests. */
    static void applyNews(UUID id, MarketClient.Reply r, boolean online) {
        if (!online) {
            WAITING.remove(id);
            return;
        }
        if (!r.ok()) return;
        JsonObject row = waitingRow(r.json());
        if (row == null) WAITING.remove(id);
        else WAITING.put(id, row);
    }

    public static boolean hasOpenVisit(ServerPlayer player) {
        return MarketVisits.get(player.getUUID()).isPresent();
    }

    /** Collect the Collect box (or just {@code onlyLots}) into the inventory, as much as fits. */
    public static CompletableFuture<MarketResult> collect(ServerPlayer player, List<String> onlyLots) {
        UUID id = player.getUUID();
        // Re-read what's waiting afterwards, so a trader stops holding up what was just collected.
        MinecraftServer server = player.getServer();
        // Back on the server thread: a box with nothing claimable answers on the read pool.
        return withAccount(player, (c, acc) -> MarketDelivery.collect(server, c, player, acc, onlyLots)
            .thenApplyAsync(r -> {
                refreshNews(player.getServer(), c, id, acc);
                return r;
            }, server));
    }

    /** Report a listing, with why ({@code trader/consign/ListingReportReason}, checked by the caller). */
    public static CompletableFuture<MarketResult> report(ServerPlayer player, String listingId, String reason) {
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("listingId", listingId);
            b.addProperty("reason", reason);
            return read(player, c, "/market/report", b);
        });
    }

    // ---- background (MarketEvents) -----------------------------------------------------------------

    /**
     * Retry this player's escrowed requests that are due (older than {@link MarketEscrows#RETRY_AFTER_MS}),
     * now rather than at the next background pass. For the trader window to call when a trader opens, so
     * a request left pending (the relay was unreachable) is settled before the player looks at the box.
     * Server thread; does nothing when the market isn't open for them or they haven't allowed network access.
     */
    public static void retryDue(ServerPlayer player) {
        MarketClient c = client;
        MinecraftServer server = player.getServer();
        if (c == null || server == null || !isOpenFor(player) || !NetworkConsentMirror.isGranted(player)) return;
        MarketEscrows.retryAll(server, c, player, baseUrl());
    }

    /** Retry unconfirmed requests and unacknowledged deliveries; keep an open visit alive. */
    static void tick(ServerPlayer player) {
        MarketClient c = client;
        MinecraftServer server = player.getServer();
        if (!isOpenFor(player) || server == null || !NetworkConsentMirror.isGranted(player)) return;
        if (MarketVisits.get(player.getUUID()).map(v -> MarketVisits.isGone(v.trader())).orElse(false)) {
            closeVisit(player);
        }
        MarketEscrows.retryAll(server, c, player, baseUrl());
        String visitId = MarketVisits.get(player.getUUID()).map(MarketVisits.Visit::visitId).orElse(null);
        UUID id = player.getUUID();
        MarketAccount.resolve(player, baseUrl()).thenAcceptAsync(acc -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (acc.isEmpty() || p == null) return;
            List<String> tokens = MarketEscrows.data(p).deliveredFor(acc.get().key());
            // Ack only what is saved: an ack, then a crash before the autosave, would lose the item. A collect
            // already saved these tokens with the items; save again only if the record changed since.
            if (!tokens.isEmpty() && (MarketSave.isSaved(p) || MarketSave.now(p))) MarketDelivery.ack(server, c, id, acc.get(), tokens);
            refreshNews(server, c, id, acc.get());
            if (visitId != null) {
                JsonObject b = acc.get().body();
                b.addProperty("visitId", visitId);
                c.read("/market/visit/heartbeat", b);
            }
        }, server);
    }

    // ---- plumbing ----------------------------------------------------------------------------------

    private static CompletableFuture<MarketResult> escrowed(ServerPlayer player, String kind, List<ItemStack> items,
                                                          int fee, JsonObject req) {
        MinecraftServer server = player.getServer();
        UUID id = player.getUUID();
        Optional<MarketPlayerData.Escrow> opened = MarketEscrows.open(player, MarketAccount.keyFor(player), kind, items, fee, req);
        if (opened.isEmpty()) {
            MarketEscrows.giveBack(player, items, fee);
            return CompletableFuture.completedFuture(MarketResult.failure("save_failed"));
        }
        MarketClient c = client;
        return MarketAccount.resolve(player, baseUrl()).thenComposeAsync(acc -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            MarketPlayerData.Escrow e = opened.get();
            if (acc.isEmpty() || p == null || !MarketEscrows.mayResendAs(e, acc.get().key())) {
                return CompletableFuture.completedFuture(MarketResult.failure("pending"));
            }
            return MarketEscrows.send(c, acc.get(), e, server.registryAccess())
                .thenApplyAsync(r -> MarketEscrows.settle(server, id, e, r, false), server);
        }, server);
    }

    /** Refusal code for a stack too big for one lot ({@link MarketWire#canTravel}). */
    static final String TOO_BIG = "too_big";
    /** Refusal code for a stack that is, or holds, an item the market never takes ({@link Untradable}). */
    static final String UNTRADABLE = "untradable";

    /**
     * True when {@link MarketDelivery} would refuse {@code stack} on the way back. Everything handed in
     * (listed, paid, offered) is checked with it, so nothing escrowed can be stuck on the relay.
     */
    private static boolean refusedOnDelivery(ItemStack stack) {
        return MarketLotCheck.refusal(stack).isPresent();
    }

    /** Checked before anything is taken or escrowed, so a stack too big for one lot never leaves the player. */
    private static boolean canTravel(ServerPlayer player, List<ItemStack> items) {
        return items.stream().allMatch(s -> MarketWire.canTravel(s, player.registryAccess()));
    }

    /** The non-empty stacks, copied; null when there are none or more than the market takes. */
    static List<ItemStack> clean(List<ItemStack> items) {
        if (items == null) return null;
        List<ItemStack> out = items.stream().filter(s -> s != null && !s.isEmpty()).map(ItemStack::copy).toList();
        return out.isEmpty() || out.size() > MAX_STACKS ? null : out;
    }

    private static List<ItemStack> nonEmpty(List<ItemStack> items) {
        return items == null ? List.of() : items.stream().filter(s -> s != null && !s.isEmpty()).toList();
    }

    /** Hand {@code items} straight back (nothing reached escrow) and report {@code error}. */
    private static CompletableFuture<MarketResult> refused(ServerPlayer player, List<ItemStack> items, String error) {
        items.forEach(s -> MarketGive.give(player, s));
        return CompletableFuture.completedFuture(MarketResult.failure(error));
    }

    private static CompletableFuture<MarketResult> simple(ServerPlayer player, String sub, String field, String value) {
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty(field, value);
            return mutate(player, c, sub, b);
        });
    }

    /**
     * Fetch (or keep) the owner proof of every player who needs one, in the background, so the next
     * market call finds it cached. Cheap when the cached proof is still fresh; never fails.
     */
    public static void warmOwnerProofs(MinecraftServer server) {
        if (!enabled()) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (isOpenFor(p) && MarketAccount.mustProve(p)) {
                games.brennan.dungeontrain.builder.relay.RelayOwnerProof.obtain(p, baseUrl());
            }
        }
    }

    private static CompletableFuture<MarketResult> withAccount(ServerPlayer player,
            BiFunction<MarketClient, MarketAccount.Account, CompletableFuture<MarketResult>> fn) {
        MarketClient c = client;
        MinecraftServer server = player.getServer();
        if (!isOpenFor(player) || server == null) return CompletableFuture.completedFuture(MarketResult.failure("unavailable"));
        boolean mustProve = MarketAccount.mustProve(player);
        return MarketAccount.resolve(player, baseUrl()).thenComposeAsync((Optional<MarketAccount.Account> acc) ->
            // Judged after the attempt, so it sees the join outcome the attempt just recorded.
            acc.isEmpty() ? CompletableFuture.completedFuture(MarketResult.failure(MarketAccount.missingAccountError(mustProve)))
                : fn.apply(c, acc.get()),
            server);
    }

    private static CompletableFuture<MarketResult> read(ServerPlayer player, MarketClient c, String sub, JsonObject body) {
        return withFreshProof(player, body, b -> c.read(sub, b, player.getUUID()));
    }

    private static CompletableFuture<MarketResult> mutate(ServerPlayer player, MarketClient c, String sub, JsonObject body) {
        body.addProperty("idem", UUID.randomUUID().toString().replace("-", ""));
        return withFreshProof(player, body, b -> c.mutate(sub, b, player.getUUID()));
    }

    /**
     * Send {@code body}; if the relay no longer accepts the sign-in proof it carried (it forgot it, as on a
     * restart; {@link MarketClient} has already dropped it from the cache), prove again and send the same
     * call once more. The relay checks the account before it acts, so the refused call never ran; a mutation
     * keeps its idempotency key all the same. One call only, never a chain: a chain may hold a step that
     * already went through.
     */
    private static CompletableFuture<MarketResult> withFreshProof(ServerPlayer player, JsonObject body,
            Function<JsonObject, CompletableFuture<MarketClient.Reply>> send) {
        MinecraftServer server = player.getServer();
        return send.apply(body).thenComposeAsync(r -> {
            if (!r.notProven()) return CompletableFuture.completedFuture(r);
            // Resolved on the server thread, as MarketAccount.resolve requires.
            return MarketAccount.resolve(player, baseUrl()).thenCompose(acc -> {
                JsonObject retry = retryBody(body, acc.map(MarketAccount.Account::serverId).orElse(null));
                return retry == null ? CompletableFuture.completedFuture(r) : send.apply(retry);
            });
        }, server).thenApplyAsync(MarketService::toResult, server);
    }

    /**
     * The body to send again after {@code refused} came back not proven: a copy carrying {@code freshServerId},
     * or null when there is no fresh proof to send (none could be had, or it is the one just refused).
     */
    static JsonObject retryBody(JsonObject refused, @Nullable String freshServerId) {
        if (freshServerId == null || !refused.has("serverId")) return null;
        if (freshServerId.equals(refused.get("serverId").getAsString())) return null;
        JsonObject b = refused.deepCopy();
        b.addProperty("serverId", freshServerId);
        return b;
    }

    private static MarketResult toResult(MarketClient.Reply r) {
        if (r.ok()) return MarketResult.success(r.json());
        return MarketResult.failure(failureCode(r));
    }

    /**
     * The code a failed reply shows as. A proof the relay refused, with no fresh one to send instead, is
     * "couldn't confirm your account", not an unreachable market: checked before {@code retryable()},
     * which a 403 also is.
     */
    static String failureCode(MarketClient.Reply r) {
        if (r.notProven()) return "not_proven";
        return r.retryable() ? "unreachable" : r.error();
    }
}
