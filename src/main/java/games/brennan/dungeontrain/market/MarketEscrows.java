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
     * Record {@code items} (already taken from the player) and the {@code fee} emeralds as in escrow
     * under {@code accountKey}, and save the player now so the inventory and the record land together.
     * Empty when the save failed: the record is dropped again and the caller hands everything back,
     * because sending a request the save can't back would risk a copy after a crash. Server thread.
     */
    public static Optional<MarketPlayerData.Escrow> open(ServerPlayer player, String accountKey, String kind,
                                                         List<ItemStack> items, int fee, JsonObject request) {
        MarketPlayerData.Escrow e = new MarketPlayerData.Escrow(UUID.randomUUID().toString().replace("-", ""),
            accountKey, kind, items, fee, request.toString(), System.currentTimeMillis());
        setData(player, data(player).withEscrow(e));
        if (MarketSave.now(player)) return Optional.of(e);
        setData(player, data(player).withoutEscrow(e.idem()));
        return Optional.empty();
    }

    /** Send one escrowed request. Builds the item uploads on the calling (server) thread. */
    public static CompletableFuture<MarketClient.Reply> send(MarketClient client, MarketAccount.Account account,
                                                           MarketPlayerData.Escrow e, HolderLookup.Provider registries) {
        Optional<JsonObject> body = body(account, e, registries);
        if (body.isEmpty()) {
            return CompletableFuture.completedFuture(new MarketClient.Reply(400, MarketClient.error(MarketService.TOO_BIG)));
        }
        return client.mutate(ROUTES.get(e.kind()), body.get());
    }

    static Optional<JsonObject> body(MarketAccount.Account account, MarketPlayerData.Escrow e, HolderLookup.Provider registries) {
        if (!ROUTES.containsKey(e.kind())) return Optional.empty();
        JsonObject req = MarketClient.parse(e.request());
        // A buy of an emerald price alone carries no stacks: the price travels as paidEmeralds.
        boolean countOnly = "buy".equals(e.kind()) && req != null && req.has("paidEmeralds");
        if (e.items().isEmpty() && !countOnly) return Optional.empty();
        JsonObject b = account.body();
        b.addProperty("idem", e.idem());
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
        if (!holds(player, e.idem()) || !e.readable()) return MarketResult.failure(reply.error());
        refund(player, e);
        return MarketResult.failure(reply.error());
    }

    /** Record the account an escrow is sent as (first send only). */
    public static MarketPlayerData.Escrow bind(ServerPlayer player, MarketPlayerData.Escrow e, String accountKey) {
        if (!e.account().isEmpty()) return e;
        MarketPlayerData.Escrow bound = e.withAccount(accountKey);
        if (holds(player, e.idem())) setData(player, data(player).withEscrow(bound));
        return bound;
    }

    static boolean holds(ServerPlayer player, String idem) {
        return data(player).escrows().stream().anyMatch(x -> x.idem().equals(idem));
    }

    /**
     * Hand items and emeralds held with them straight back: a listing's fee, or a buy's emerald price
     * (as blocks past a stack, {@link games.brennan.dungeontrain.trader.consign.EmeraldPrice#stacks}).
     */
    static void giveBack(ServerPlayer player, List<ItemStack> items, int fee) {
        for (ItemStack stack : items) MarketGive.give(player, stack.copy());
        for (ItemStack s : games.brennan.dungeontrain.trader.consign.EmeraldPrice.stacks(fee)) MarketGive.give(player, s);
    }

    /** Hand an escrow's items and fee back and drop the record. */
    static void refund(ServerPlayer player, MarketPlayerData.Escrow e) {
        giveBack(player, e.items(), e.fee());
        setData(player, data(player).withoutEscrow(e.idem()));
        MarketSave.now(player);
        LOGGER.info("[DungeonTrain] Market: returned {} item stack(s) and {} emerald(s) to {} ({})", e.items().size(),
            e.fee(), player.getGameProfile().getName(), e.kind());
    }

    /** Resend every escrow older than {@link #RETRY_AFTER_MS}. Server thread. */
    public static void retryAll(MinecraftServer server, MarketClient client, ServerPlayer player, String baseUrl) {
        long now = System.currentTimeMillis();
        // An escrow holding a stack this game can't read (its mod is gone) waits: sending it short would be a
        // different request under the same key, and refunding it would hand back only part of it.
        List<MarketPlayerData.Escrow> due = data(player).escrows().stream()
            .filter(MarketPlayerData.Escrow::readable)
            .filter(e -> now - e.ts() >= RETRY_AFTER_MS).toList();
        if (due.isEmpty()) return;
        UUID id = player.getUUID();
        HolderLookup.Provider registries = server.registryAccess();
        MarketAccount.resolve(player, baseUrl).thenAcceptAsync(acc -> {
            if (acc.isEmpty()) return;
            for (MarketPlayerData.Escrow e : due) {
                // Only ever retried as the account it first went as; one never sent adopts this one.
                if (!e.account().isEmpty() && !e.account().equals(acc.get().key())) continue;
                MarketPlayerData.Escrow bound = bind(player, e, acc.get().key());
                send(client, acc.get(), bound, registries)
                    .thenAcceptAsync(r -> settle(server, id, bound, r), server);
            }
        }, server);
    }
}
