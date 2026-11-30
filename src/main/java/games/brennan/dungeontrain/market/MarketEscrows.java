package games.brennan.dungeontrain.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Items a player has handed to the market whose request the relay hasn't confirmed yet.
 *
 * <p>Lifecycle of one request: the items leave the player and are recorded as an {@link
 * MarketPlayerData.Escrow} in the same save ({@link #open}); the request goes to the relay with the
 * escrow's idempotency key ({@link #send}); then {@link #settle}: confirmed → the record is dropped,
 * refused → the items (and a listing's fee) go back to the player, unreachable → kept and retried
 * ({@link #retryAll}) with the same key, so a request that did land is answered, not repeated.</p>
 */
public final class MarketEscrows {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How long a request is left alone before a background retry (its own call may still be in flight). */
    static final long RETRY_AFTER_MS = 20_000;

    private static final Map<String, String> ROUTES = Map.of(
        "list", "/market/list",
        "buy", "/market/buy",
        "offer", "/market/offer");

    private MarketEscrows() {}

    public static MarketPlayerData data(ServerPlayer player) {
        return player.getData(ModDataAttachments.MARKET.get());
    }

    public static void setData(ServerPlayer player, MarketPlayerData data) {
        player.setData(ModDataAttachments.MARKET.get(), data);
    }

    /**
     * Record {@code items} (already taken from the player) and the {@code fee} emeralds as in escrow,
     * and save the player now so the inventory and the record land together. Server thread.
     */
    public static MarketPlayerData.Escrow open(ServerPlayer player, String kind, List<ItemStack> items, int fee, JsonObject request) {
        MarketPlayerData.Escrow e = new MarketPlayerData.Escrow(
            UUID.randomUUID().toString().replace("-", ""), kind, items, fee, request.toString(), System.currentTimeMillis());
        setData(player, data(player).withEscrow(e));
        MarketSave.now(player);
        return e;
    }

    /** Send one escrowed request. Builds the item uploads on the calling (server) thread. */
    public static CompletableFuture<MarketClient.Reply> send(MarketClient client, MarketAccount.Account account,
                                                           MarketPlayerData.Escrow e, HolderLookup.Provider registries) {
        Optional<JsonObject> body = body(account, e, registries);
        if (body.isEmpty()) {
            return CompletableFuture.completedFuture(new MarketClient.Reply(400, MarketClient.error("item_cannot_travel")));
        }
        return client.mutate(ROUTES.get(e.kind()), body.get());
    }

    static Optional<JsonObject> body(MarketAccount.Account account, MarketPlayerData.Escrow e, HolderLookup.Provider registries) {
        if (!ROUTES.containsKey(e.kind()) || e.items().isEmpty()) return Optional.empty();
        JsonObject b = account.body();
        b.addProperty("idem", e.idem());
        JsonObject req = MarketClient.parse(e.request());
        if (req != null) req.entrySet().forEach(en -> b.add(en.getKey(), en.getValue()));
        JsonArray lots = new JsonArray();
        for (ItemStack stack : e.items()) {
            Optional<JsonObject> lot = MarketWire.lot(stack, (int) Math.min(Integer.MAX_VALUE, MarketValue.of(stack)), registries);
            if (lot.isEmpty()) return Optional.empty();
            lots.add(lot.get());
        }
        switch (e.kind()) {
            case "list" -> b.add("item", lots.get(0));
            case "buy" -> b.add("payment", lots);
            default -> b.add("items", lots);
        }
        return Optional.of(b);
    }

    /**
     * Apply the relay's answer to one escrow, on the server thread. Returns the result the caller
     * reports. A player who logged off keeps the record; the next login retries it.
     */
    public static MarketResult settle(MinecraftServer server, UUID playerId, MarketPlayerData.Escrow e, MarketClient.Reply reply) {
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (reply.ok()) {
            if (player != null) setData(player, data(player).withoutEscrow(e.idem()));
            return MarketResult.success(reply.json());
        }
        if (reply.retryable()) return MarketResult.failure("pending");
        if (player == null) return MarketResult.failure(reply.error());
        // A retry and the original call can both come back refused; only the first may refund.
        if (!holds(player, e.idem())) return MarketResult.failure(reply.error());
        refund(player, e);
        return MarketResult.failure(reply.error());
    }

    static boolean holds(ServerPlayer player, String idem) {
        return data(player).escrows().stream().anyMatch(x -> x.idem().equals(idem));
    }

    /** Hand an escrow's items and fee back and drop the record. */
    static void refund(ServerPlayer player, MarketPlayerData.Escrow e) {
        for (ItemStack stack : e.items()) MarketGive.give(player, stack.copy());
        int fee = e.fee();
        while (fee > 0) {
            int n = Math.min(fee, Items.EMERALD.getDefaultMaxStackSize());
            MarketGive.give(player, new ItemStack(Items.EMERALD, n));
            fee -= n;
        }
        setData(player, data(player).withoutEscrow(e.idem()));
        MarketSave.now(player);
        LOGGER.info("[DungeonTrain] Market: returned {} item stack(s) to {} ({})", e.items().size(),
            player.getGameProfile().getName(), e.kind());
    }

    /** Resend every escrow older than {@link #RETRY_AFTER_MS}. Server thread. */
    public static void retryAll(MinecraftServer server, MarketClient client, ServerPlayer player, String baseUrl) {
        long now = System.currentTimeMillis();
        List<MarketPlayerData.Escrow> due = data(player).escrows().stream()
            .filter(e -> now - e.ts() >= RETRY_AFTER_MS).toList();
        if (due.isEmpty()) return;
        UUID id = player.getUUID();
        HolderLookup.Provider registries = server.registryAccess();
        MarketAccount.resolve(player, baseUrl).thenAcceptAsync(acc -> {
            if (acc.isEmpty()) return;
            for (MarketPlayerData.Escrow e : due) {
                send(client, acc.get(), e, registries)
                    .thenAcceptAsync(r -> settle(server, id, e, r), server);
            }
        }, server);
    }
}
