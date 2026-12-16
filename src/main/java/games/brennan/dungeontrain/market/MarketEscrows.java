package games.brennan.dungeontrain.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.cheat.ReopenedEnderChest;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.cheat.UncleanWorld;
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
     * under {@code accountKey} (the account it is about to be sent as, {@link MarketAccount#keyFor}: on disk
     * before the request leaves, so a retry after a crash can only go as that one), and save the player now so the inventory and the record land together.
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
            return CompletableFuture.completedFuture(MarketClient.Reply.unasked(MarketService.TOO_BIG));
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

    /** What one answer means for the items held under an escrow. */
    enum Verdict { DROP, KEEP, REFUND }

    /**
     * What {@code reply} settles. Confirmed: drop the record. Unreachable: keep it. Refused: hand the items
     * back, but only when that refusal means the request never ran. The relay looks up a repeated key under
     * both forms of the player's account before it refuses anything, so its own refusal always does. A
     * refusal this game made without asking ({@link MarketClient.Reply#asked}) does only on the first send
     * ({@code resend} false); on a later one the first may have gone through. Pure.
     */
    static Verdict verdict(MarketClient.Reply reply, boolean resend) {
        if (reply.ok()) return Verdict.DROP;
        if (reply.retryable() || (resend && !reply.asked())) return Verdict.KEEP;
        return Verdict.REFUND;
    }

    /**
     * Apply the answer to one escrow ({@link #verdict}), on the server thread. Returns the result the
     * caller reports. A player who logged off keeps the record; the next login retries it.
     */
    public static MarketResult settle(MinecraftServer server, UUID playerId, MarketPlayerData.Escrow e,
                                      MarketClient.Reply reply, boolean resend) {
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        switch (verdict(reply, resend)) {
            case DROP -> {
                if (player != null) setData(player, data(player).withoutEscrow(e.idem()));
                return MarketResult.success(reply.json());
            }
            case KEEP -> {
                return MarketResult.failure("pending");
            }
            default -> {
                // A retry and the original call can both come back refused; only the first may refund.
                if (player != null && holds(player, e.idem()) && e.readable()) refund(player, e);
                return MarketResult.failure(reply.error());
            }
        }
    }

    /**
     * Whether an escrow may be sent again as {@code accountKey}: only as the account it was first sent as.
     * A record from an older version didn't save that, only who saved it ({@link #nameOwner}): it may go as
     * either form of that player's account, since the relay recognises the request under both. One nobody
     * has been named for waits. Pure.
     */
    static boolean mayResendAs(MarketPlayerData.Escrow e, String accountKey) {
        String uuid32 = accountKey.substring(accountKey.indexOf(':') + 1);
        return e.account().equals(accountKey) || e.account().equals(EITHER + uuid32);
    }

    /** Prefix of an account known only by its player: they were signed in or not, it wasn't saved which. */
    static final String EITHER = "either:";

    /**
     * Records from an older version name no account. Name the player they were saved by, once, before any
     * of them is sent: the host of a singleplayer world is whoever opens it, so by itself the login proves
     * nothing about whose request this was. The saved host tag does.
     */
    static void nameOwners(ServerPlayer player) {
        MarketPlayerData data = data(player);
        if (data.escrows().stream().noneMatch(e -> e.account().isEmpty())) return;
        UUID owner = player.getUUID();
        net.minecraft.nbt.CompoundTag host = player.server.getWorldData().getLoadedPlayerTag();
        if (host != null && host.hasUUID("UUID") && player.server.isSingleplayerOwner(player.getGameProfile())) {
            owner = host.getUUID("UUID");
        }
        setData(player, data.withOwnerNamed(EITHER + owner.toString().replace("-", "")));
    }

    /**
     * Was {@code e} handed in during the ranked run this world was, before it was reopened without a
     * finished save ({@link UncleanWorld})? It is still that run's request, and still that player's item.
     */
    private static boolean beforeReopening(ServerPlayer player, MarketPlayerData.Escrow e) {
        return UncleanWorld.wasBeforeReopening(e.ts()) && !RunIntegrity.isFreePlayApartFromUncleanWorld(player);
    }

    static boolean holds(ServerPlayer player, String idem) {
        return data(player).escrows().stream().anyMatch(x -> x.idem().equals(idem));
    }

    /**
     * Hand items and a fee (in emeralds, which may have been paid in blocks) straight back: as blocks
     * past a stack ({@link games.brennan.dungeontrain.trader.consign.EmeraldPrice#stacks}).
     */
    static void giveBack(ServerPlayer player, List<ItemStack> items, int fee) {
        for (ItemStack stack : items) MarketGive.give(player, stack.copy());
        for (ItemStack s : games.brennan.dungeontrain.trader.consign.EmeraldPrice.stacks(fee)) MarketGive.give(player, s);
    }

    /** Hand an escrow's items and fee back and drop the record. */
    static void refund(ServerPlayer player, MarketPlayerData.Escrow e) {
        giveBack(player, e.items(), e.fee());
        if (beforeReopening(player, e)) {
            ReopenedEnderChest.allow(player, e.items());
            ReopenedEnderChest.allow(player, games.brennan.dungeontrain.trader.consign.EmeraldPrice.stacks(e.fee()));
        }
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
                if (!mayResendAs(e, acc.get().key())) continue;
                MarketAccount.Account as = beforeReopening(player, e) ? acc.get().ranked() : acc.get();
                send(client, as, e, registries)
                    .thenAcceptAsync(r -> settle(server, id, e, r, true), server);
            }
        }, server);
    }
}
