package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.market.MarketResult;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.trader.broker.BrokerBrowse;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Reads the listings one trader shows a player: the trader's picks, then those listings. Read only. The
 * trade window runs it on every refresh ({@link ConsignmentSession}), and the trader runs it for nearby
 * players as soon as they spawn ({@code trader/broker/BrokerPreload}), so the window opens with its rows.
 */
public final class TradeReads {

    /** Listings read per pass: the relay's batch limit (market.js PAGE_SIZE). */
    static final int PICK_READ = 20;

    private TradeReads() {}

    /**
     * What one read found.
     *
     * @param result  the market's answer; not ok when the picks or the listings couldn't be read
     * @param rows    the listings, in the trader's order, before identical trades collapse to one row
     * @param openIds every open listing id when the picks were made here, else null (the relay picked)
     */
    public record Read(MarketResult result, List<JsonObject> rows, @Nullable Set<String> openIds) {
        static Read failed(MarketResult r) {
            return new Read(r, List.of(), null);
        }
    }

    /**
     * The trader's rows for {@code player}, leaving out {@code mine}: their own listings and the ones they
     * have an offer on, which show above as their own. Answers on the server thread.
     */
    public static CompletableFuture<Read> read(ServerPlayer player, long browseSeed, Set<String> mine) {
        // The relay picks the trader's rows itself; an older relay without that answers with every open
        // id, and the picks are made here.
        return MarketService.picks(player, browseSeed, PICK_READ).thenCompose(picked -> picked.ok() && picked.data().has("ids")
            ? readRows(player, browseSeed, mine, picked.data(), true)
            : MarketService.openListingIds(player).thenCompose(ids -> ids.ok() && ids.data().has("ids")
                ? readRows(player, browseSeed, mine, ids.data(), false)
                : CompletableFuture.completedFuture(Read.failed(ids))));
    }

    private static CompletableFuture<Read> readRows(ServerPlayer player, long browseSeed, Set<String> mine,
                                                    JsonObject idsData, boolean picked) {
        List<String> ids = new ArrayList<>();
        for (JsonElement e : ConsignmentView.arr(idsData, "ids")) ids.add(e.getAsString());
        // Only the full open set says a listing has closed; the relay's picks don't.
        Set<String> openIds = picked ? null : new HashSet<>(ids);
        // Read more than are shown, so the list still fills after identical trades collapse to one row.
        List<String> picks = picked
            ? ids.stream().filter(id -> !mine.contains(id)).toList()
            : BrokerBrowse.pick(ids, Function.identity(), mine::contains, browseSeed, PICK_READ);
        if (picks.isEmpty()) {
            return CompletableFuture.completedFuture(new Read(MarketResult.success(null), List.of(), openIds));
        }
        return MarketService.listingsByIds(player, picks).thenApply(r -> {
            if (!r.ok()) return new Read(r, List.of(), openIds);
            List<JsonObject> rows = new ArrayList<>();
            for (JsonElement e : ConsignmentView.arr(r.data(), "listings")) if (e.isJsonObject()) rows.add(e.getAsJsonObject());
            return new Read(r, List.copyOf(rows), openIds);
        });
    }

    /** Ids of the player's own listings and of the listings they have an offer on, from a box read. */
    public static Set<String> mineAndOffered(JsonObject box) {
        Set<String> ids = new HashSet<>();
        for (JsonElement l : ConsignmentView.arr(box, "listings")) {
            if (l.isJsonObject()) ids.add(ConsignmentView.str(l.getAsJsonObject(), "id"));
        }
        ids.addAll(offeredIn(box));
        return ids;
    }

    /** Listings the player has a pending offer on, from a box read. */
    public static Set<String> offeredIn(JsonObject box) {
        Set<String> ids = new HashSet<>();
        for (JsonElement o : ConsignmentView.arr(box, "offers")) {
            if (o.isJsonObject()) ids.add(ConsignmentView.str(o.getAsJsonObject(), "listingId"));
        }
        return ids;
    }
}
