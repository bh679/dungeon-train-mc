package games.brennan.dungeontrain.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.provenance.HackSweep;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Collecting from the trader: lots in the player's Collect box come into the world.
 *
 * <p>Two-phase, so an item is never lost or copied:</p>
 * <ol>
 *   <li><b>claim</b>: the relay marks the lots as being delivered to THIS world and answers with a
 *       signed document ({@link MarketClaims}). Only lots that fit in empty slots are claimed.</li>
 *   <li><b>give</b>: each lot's item goes into the inventory and its token into {@link
 *       MarketPlayerData}; the player is saved at once ({@link MarketSave}), so the item and the token
 *       land together. A token already recorded is skipped: that lot is a redelivery.</li>
 *   <li><b>ack</b>: the relay drops the blobs. A lost ack is resent: a token is forgotten only once
 *       the relay names it in its answer's {@code done}, never just because an ack came back ok.</li>
 * </ol>
 *
 * <p>Every claim also reports {@code held}: the tokens this player has been given and not yet had
 * confirmed. The relay marks those delivered, and sends a lot this world does NOT hold back to the box
 * only once the claim answer it went out in has expired, so a lot given here is never handed out again.
 * A lot keeps its token for good, so a world that already gave it skips it whichever claim it comes in.</p>
 */
public final class MarketDelivery {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_PER_CLAIM = 36;

    private MarketDelivery() {}

    /**
     * Collect what fits. {@code onlyLots} narrows it (a purchase collected on the spot); empty = the
     * whole box. Completes on the server thread with the number of lots given.
     */
    public static CompletableFuture<MarketResult> collect(MinecraftServer server, MarketClient client, ServerPlayer player,
                                                        MarketAccount.Account acc, List<String> onlyLots) {
        UUID id = player.getUUID();
        MarketPlayerData data = MarketEscrows.data(player);
        // Never claim more lots than there is room to remember tokens for: a forgotten token could let a
        // lot come back.
        if (data.deliveryRoom() == 0) return CompletableFuture.completedFuture(MarketResult.failure("pending"));
        int slots = MarketGive.freeSlots(player);
        int cap = Math.min(MAX_PER_CLAIM, data.deliveryRoom());
        int room = Math.min(cap, slots);
        if (room == 0) return CompletableFuture.completedFuture(MarketResult.failure("inventory_full"));
        List<String> held = data.deliveredFor(acc.key());
        CompletableFuture<List<String>> lots = onlyLots.isEmpty()
            ? client.read("/market/box", acc.body(), id).thenApply(MarketDelivery::boxLotIds)
            : CompletableFuture.completedFuture(onlyLots);
        // On the server thread whichever way it ends: the box is read on the read pool, and an answer with
        // nothing claimable would otherwise complete there.
        return lots.thenComposeAsync(ids -> {
            List<String> take = ids.subList(0, Math.min(room, ids.size()));
            int left = leftForLackOfRoom(ids.size(), cap, slots);
            if (take.isEmpty()) return CompletableFuture.completedFuture(MarketResult.success(count(0)));
            JsonObject body = acc.body();
            body.addProperty("idem", UUID.randomUUID().toString().replace("-", ""));
            JsonArray arr = new JsonArray();
            take.forEach(arr::add);
            body.add("lotIds", arr);
            JsonArray h = new JsonArray();
            held.forEach(h::add);
            body.add("held", h);
            return client.mutate("/market/claim", body, id)
                .thenApplyAsync(reply -> withLeft(give(server, client, id, acc, reply), left), server);
        }, server);
    }

    /**
     * How many of {@code requested} lots stay in the Collect box because the inventory and backpack have no
     * empty slot for them: 0 when the claim's other limit ({@code cap}: per claim, tokens to remember) was
     * the tighter one, since those lots aren't held back for lack of room. Pure.
     */
    static int leftForLackOfRoom(int requested, int cap, int freeSlots) {
        if (freeSlots >= cap) return 0;
        return Math.max(0, requested - freeSlots);
    }

    /** Lots that stayed with the trader for lack of room, from a {@link #collect} result (all of them on {@code inventory_full}). */
    public static int leftForLackOfRoom(MarketResult r, int requested) {
        if (r == null) return 0;
        if (!r.ok()) return "inventory_full".equals(r.error()) ? requested : 0;
        return r.data().has("left") ? r.data().get("left").getAsInt() : 0;
    }

    private static MarketResult withLeft(MarketResult r, int left) {
        if (!r.ok() || left == 0) return r;
        JsonObject data = r.data().deepCopy();
        data.addProperty("left", left);
        return MarketResult.success(data);
    }

    static List<String> boxLotIds(MarketClient.Reply reply) {
        List<String> out = new ArrayList<>();
        if (!reply.ok() || !reply.json().has("box")) return out;
        for (JsonElement e : reply.json().getAsJsonArray("box")) {
            JsonObject b = e.getAsJsonObject();
            // A payment stack whose writing the market is still reviewing can't be claimed yet: asking
            // for it would only spend one of this claim's slots on nothing.
            if (b.has("screen") && "pending".equals(b.get("screen").getAsString())) continue;
            out.add(b.get("id").getAsString());
        }
        return out;
    }

    /** Phase 2 + 3, on the server thread. */
    static MarketResult give(MinecraftServer server, MarketClient client, UUID playerId, MarketAccount.Account acc,
                             MarketClient.Reply reply) {
        if (!reply.ok()) return MarketResult.failure(reply.retryable() ? "pending" : reply.error());
        if (!reply.json().has("signed")) return MarketResult.success(count(0)); // nothing was claimable
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (player == null) return MarketResult.failure("offline"); // stays DELIVERING to this world; next visit
        Optional<List<MarketClaims.Lot>> lots = MarketClaims.read(reply.json(), acc.uuid32(), acc.key(),
            client.ledger().worldId(), System.currentTimeMillis());
        if (lots.isEmpty()) {
            LOGGER.warn("[DungeonTrain] Market: claim answer failed its signature check; nothing given");
            return MarketResult.failure("bad_signature");
        }
        MarketPlayerData data = MarketEscrows.data(player);
        List<String> tokens = new ArrayList<>();
        int given = 0;
        for (MarketClaims.Lot lot : lots.get()) {
            if (data.deliveryRoom() == 0 && !data.hasDelivered(lot.token())) break; // left DELIVERING to this world
            tokens.add(lot.token());
            if (data.hasDelivered(lot.token())) continue;
            Optional<ItemStack> decoded = MarketWire.decode(lot.blob(), server.registryAccess());
            if (decoded.isEmpty()) {
                LOGGER.warn("[DungeonTrain] Market: lot {} could not be read; left on the relay", lot.id());
                tokens.remove(lot.token());
                continue;
            }
            // The signature says the lot is this player's, not what is in it: check it before it is given.
            ServerPlayer holder = player;
            MarketLotCheck.Verdict verdict = MarketLotCheck.screen(decoded.get(), s -> HackSweep.flagNow(holder, s));
            if (verdict.give().isEmpty()) {
                LOGGER.warn("[DungeonTrain] Market: lot {} refused ({}); left on the relay", lot.id(), verdict.refused());
                tokens.remove(lot.token());
                continue;
            }
            games.brennan.dungeontrain.loot.VaultFindMoves.onDelivered(player, verdict.give().get());
            MarketGive.give(player, verdict.give().get());
            // A deal closed through an accepted offer: its advancement comes with the collected lot.
            String earned = MarketAdvancements.forCollected(lot.offer());
            if (earned != null) MarketAdvancements.grant(server, playerId, earned);
            data = data.withDelivered(acc.key(), lot.token());
            given++;
        }
        MarketEscrows.setData(player, data);
        // Ack only what is on disk: an ack before the save, then a crash, would lose the item.
        if (MarketSave.now(player)) ack(server, client, playerId, acc, tokens);
        return MarketResult.success(count(given));
    }

    /** Tell the relay these tokens arrived; forget the ones its answer says are done. */
    public static void ack(MinecraftServer server, MarketClient client, UUID playerId, MarketAccount.Account acc, List<String> tokens) {
        if (tokens.isEmpty()) return;
        JsonObject body = acc.body();
        body.addProperty("idem", UUID.randomUUID().toString().replace("-", ""));
        JsonArray arr = new JsonArray();
        tokens.forEach(arr::add);
        body.add("tokens", arr);
        List<String> sent = List.copyOf(tokens);
        client.mutate("/market/ack", body).thenAcceptAsync(r -> {
            List<String> done = confirmed(r, sent);
            if (done.isEmpty()) return;
            ServerPlayer p = server.getPlayerList().getPlayer(playerId);
            if (p != null) MarketEscrows.setData(p, MarketEscrows.data(p).withoutDelivered(done));
        }, server);
    }

    /**
     * The tokens an ack answer lets this world forget: those in its {@code done} list (and only ones it
     * was sent). An older relay without {@code done} confirmed all of them by answering ok. Pure.
     */
    static List<String> confirmed(MarketClient.Reply r, List<String> sent) {
        if (!r.ok()) return List.of();
        if (!r.json().has("done") || !r.json().get("done").isJsonArray()) return sent;
        List<String> out = new ArrayList<>();
        for (JsonElement e : r.json().getAsJsonArray("done")) {
            if (e.isJsonPrimitive() && sent.contains(e.getAsString())) out.add(e.getAsString());
        }
        return out;
    }

    private static JsonObject count(int n) {
        JsonObject o = new JsonObject();
        o.addProperty("given", n);
        return o;
    }
}
