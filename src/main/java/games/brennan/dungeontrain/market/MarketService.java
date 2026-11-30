package games.brennan.dungeontrain.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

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
 * <p><b>Visits</b>: {@link #openVisit} when the seller's screen opens, {@link #closeVisit} when it
 * closes, however it closes. Offers that visit showed and that weren't accepted go back to their
 * buyers. Logging out or dying closes it too; a crash is closed by the relay after two minutes.</p>
 *
 * <p>Off unless this is a dev build or the server runs with {@code -Ddungeontrain.market=true}; the
 * relay keeps the market dark on caps it hasn't been switched on for.</p>
 */
public final class MarketService {

    private static volatile MarketClient client;
    private static final Map<UUID, String> VISITS = new ConcurrentHashMap<>();

    private MarketService() {}

    public static boolean enabled() {
        return DungeonTrain.isDevBuild() || Boolean.getBoolean("dungeontrain.market");
    }

    /** Whether the market is open in this world (enabled, started, and not a backup copy). */
    public static boolean isOpen() {
        MarketClient c = client;
        return enabled() && c != null && !c.ledger().isClosed();
    }

    // ---- lifecycle (MarketEvents) ------------------------------------------------------------------

    static void start(MinecraftServer server) {
        if (!enabled()) return;
        MarketLedger ledger = MarketLedger.load(server.getWorldPath(LevelResource.ROOT).resolve("data"));
        client = new MarketClient(MarketService::baseUrl, ledger);
    }

    static void stop() {
        MarketClient c = client;
        client = null;
        VISITS.clear();
        if (c != null) c.shutdown();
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

    /** One listing, with its offer count and the player's own pending offers on it. */
    public static CompletableFuture<MarketResult> listing(ServerPlayer player, String listingId) {
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("listingId", listingId);
            return read(player, c, "/market/listing", b);
        });
    }

    /** The player's Collect box, their listings (with offers) and their open offers. */
    public static CompletableFuture<MarketResult> box(ServerPlayer player) {
        return withAccount(player, (c, acc) -> read(player, c, "/market/box", acc.body()));
    }

    /** What listing {@code stack} would cost right now: {@code open, max, percent, fee, value}. */
    public static CompletableFuture<MarketResult> quote(ServerPlayer player, ItemStack stack) {
        long value = MarketValue.of(stack);
        return box(player).thenApply(r -> {
            if (!r.ok()) return r;
            int open = r.data().get("open").getAsInt();
            JsonObject q = new JsonObject();
            q.addProperty("open", open);
            q.addProperty("max", MarketFee.MAX_OPEN_LISTINGS);
            q.addProperty("percent", MarketFee.percent(open));
            q.addProperty("fee", MarketFee.emeralds(value, open));
            q.addProperty("value", value);
            return MarketResult.success(q);
        });
    }

    // ---- items handed in ---------------------------------------------------------------------------

    /**
     * List {@code stack} with an exact {@code ask} (stacks wanted, not taken) or a {@code book} of what
     * the seller will take. {@code openBefore} is the {@code open} from the {@link #quote} the player
     * saw; the fee is charged from it, and the relay refuses ({@code fee_changed}) if it went stale.
     */
    public static CompletableFuture<MarketResult> sell(ServerPlayer player, ItemStack stack, List<ItemStack> ask,
                                                     String book, int openBefore) {
        if (!isOpen()) return refused(player, List.of(stack), "unavailable");
        boolean hasAsk = ask != null && !ask.isEmpty();
        if (!hasAsk && (book == null || book.isBlank())) return refused(player, List.of(stack), "no_terms");
        int fee = MarketFee.emeralds(MarketValue.of(stack), openBefore);
        if (fee < 0) return refused(player, List.of(stack), "too_many_listings");
        if (!MarketGive.takeEmeralds(player, fee)) return refused(player, List.of(stack), "need_emeralds");
        JsonObject req = new JsonObject();
        req.addProperty("openBefore", openBefore);
        if (hasAsk) {
            JsonArray a = new JsonArray();
            ask.forEach(s -> a.add(MarketWire.display(s, 0, player.registryAccess())));
            req.add("ask", a);
        } else {
            req.addProperty("book", book);
        }
        return escrowed(player, "list", List.of(stack), fee, req);
    }

    /** Pay a listing's exact ask with {@code payment}; the item is collected on the spot. */
    public static CompletableFuture<MarketResult> buy(ServerPlayer player, String listingId, List<ItemStack> payment) {
        if (!isOpen()) return refused(player, payment, "unavailable");
        JsonObject req = new JsonObject();
        req.addProperty("listingId", listingId);
        MinecraftServer server = player.getServer();
        return escrowed(player, "buy", payment, 0, req).thenCompose(r -> {
            if (!r.ok() || !r.data().has("lotId")) return CompletableFuture.completedFuture(r);
            String lotId = r.data().get("lotId").getAsString();
            ServerPlayer p = server.getPlayerList().getPlayer(player.getUUID());
            if (p == null) return CompletableFuture.completedFuture(r);
            return collect(p, List.of(lotId)).thenApply(c -> r);
        });
    }

    /** Leave an offer of {@code items} on a listing; they are held until the seller decides. */
    public static CompletableFuture<MarketResult> offer(ServerPlayer player, String listingId, List<ItemStack> items) {
        if (!isOpen()) return refused(player, items, "unavailable");
        JsonObject req = new JsonObject();
        req.addProperty("listingId", listingId);
        return escrowed(player, "offer", items, 0, req);
    }

    // ---- relay-side moves (no items in hand) -------------------------------------------------------

    public static CompletableFuture<MarketResult> withdrawOffer(ServerPlayer player, String offerId) {
        return simple(player, "/market/withdraw-offer", "offerId", offerId);
    }

    public static CompletableFuture<MarketResult> cancel(ServerPlayer player, String listingId) {
        return simple(player, "/market/cancel", "listingId", listingId);
    }

    public static CompletableFuture<MarketResult> reject(ServerPlayer player, String offerId) {
        return simple(player, "/market/reject", "offerId", offerId);
    }

    /** Accept an offer shown in the player's open visit. */
    public static CompletableFuture<MarketResult> accept(ServerPlayer player, String offerId) {
        String visitId = VISITS.get(player.getUUID());
        if (visitId == null) return CompletableFuture.completedFuture(MarketResult.failure("no_visit"));
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("visitId", visitId);
            b.addProperty("offerId", offerId);
            return mutate(player, c, "/market/accept", b);
        });
    }

    /** The seller's screen opened: the pending offers it shows are the ones closing it returns. */
    public static CompletableFuture<MarketResult> openVisit(ServerPlayer player) {
        UUID id = player.getUUID();
        return withAccount(player, (c, acc) -> mutate(player, c, "/market/visit/open", acc.body()).thenApply(r -> {
            if (r.ok() && r.data().has("visitId")) VISITS.put(id, r.data().get("visitId").getAsString());
            return r;
        }));
    }

    /** The seller's screen closed, any way at all. */
    public static CompletableFuture<MarketResult> closeVisit(ServerPlayer player) {
        String visitId = VISITS.remove(player.getUUID());
        if (visitId == null) return CompletableFuture.completedFuture(MarketResult.success(null));
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("visitId", visitId);
            return mutate(player, c, "/market/visit/close", b);
        });
    }

    public static boolean hasOpenVisit(ServerPlayer player) {
        return VISITS.containsKey(player.getUUID());
    }

    /** Collect the Collect box (or just {@code onlyLots}) into the inventory, as much as fits. */
    public static CompletableFuture<MarketResult> collect(ServerPlayer player, List<String> onlyLots) {
        return withAccount(player, (c, acc) -> MarketDelivery.collect(player.getServer(), c, player, acc, onlyLots));
    }

    public static CompletableFuture<MarketResult> report(ServerPlayer player, String listingId) {
        return withAccount(player, (c, acc) -> {
            JsonObject b = acc.body();
            b.addProperty("listingId", listingId);
            return read(player, c, "/market/report", b);
        });
    }

    // ---- background (MarketEvents) -----------------------------------------------------------------

    /** Retry unconfirmed requests and unacknowledged deliveries; keep an open visit alive. */
    static void tick(ServerPlayer player) {
        MarketClient c = client;
        MinecraftServer server = player.getServer();
        if (!isOpen() || server == null) return;
        MarketEscrows.retryAll(server, c, player, baseUrl());
        List<String> unacked = MarketEscrows.data(player).delivered();
        String visitId = VISITS.get(player.getUUID());
        if (unacked.isEmpty() && visitId == null) return;
        UUID id = player.getUUID();
        MarketAccount.resolve(player, baseUrl()).thenAcceptAsync(acc -> {
            if (acc.isEmpty()) return;
            MarketDelivery.ack(server, c, id, acc.get(), unacked);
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
        MarketPlayerData.Escrow e = MarketEscrows.open(player, kind, items, fee, req);
        MarketClient c = client;
        return MarketAccount.resolve(player, baseUrl()).thenComposeAsync(acc -> {
            if (acc.isEmpty()) return CompletableFuture.completedFuture(MarketResult.failure("pending"));
            return MarketEscrows.send(c, acc.get(), e, server.registryAccess())
                .thenApplyAsync(r -> MarketEscrows.settle(server, id, e, r), server);
        }, server);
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

    private static CompletableFuture<MarketResult> withAccount(ServerPlayer player,
            BiFunction<MarketClient, MarketAccount.Account, CompletableFuture<MarketResult>> fn) {
        MarketClient c = client;
        MinecraftServer server = player.getServer();
        if (!isOpen() || server == null) return CompletableFuture.completedFuture(MarketResult.failure("unavailable"));
        return MarketAccount.resolve(player, baseUrl()).thenComposeAsync((Optional<MarketAccount.Account> acc) ->
            acc.isEmpty() ? CompletableFuture.completedFuture(MarketResult.failure("not_signed_in")) : fn.apply(c, acc.get()),
            server);
    }

    private static CompletableFuture<MarketResult> read(ServerPlayer player, MarketClient c, String sub, JsonObject body) {
        return c.read(sub, body).thenApplyAsync(MarketService::toResult, player.getServer());
    }

    private static CompletableFuture<MarketResult> mutate(ServerPlayer player, MarketClient c, String sub, JsonObject body) {
        body.addProperty("idem", UUID.randomUUID().toString().replace("-", ""));
        return c.mutate(sub, body).thenApplyAsync(MarketService::toResult, player.getServer());
    }

    private static MarketResult toResult(MarketClient.Reply r) {
        if (r.ok()) return MarketResult.success(r.json());
        return MarketResult.failure(r.retryable() ? "unreachable" : r.error());
    }
}
