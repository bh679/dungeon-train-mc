package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.market.MarketResult;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.net.ConsignmentStatePacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.trader.broker.BrokerBrowse;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * One open broker window on the server: the seller's visit, and the market state the window shows.
 *
 * <p>The market has no push, so the session re-reads it every {@link #REFRESH_TICKS} and straight after
 * each action: the player's box (listings, offers, Collect), the broker's ten picks
 * ({@link BrokerBrowse#pick} over the open ids, the viewer's own skipped) and the selected Buy listing.
 * A pick that closes while selected stays in place, marked sold, until the player picks another row.</p>
 *
 * <p>The visit opens with the window and closes with it, however it closes
 * ({@link MarketService#closeVisit}): the offers it showed and the seller didn't accept go back. Offers
 * arriving later are not in {@link #shown}, so the screen marks them for the next visit.</p>
 */
final class ConsignmentSession {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int REFRESH_TICKS = 60;

    private final ConsignmentMenu menu;
    private final ServerPlayer player;
    private final long browseSeed;
    private final Set<String> shown = new HashSet<>();
    private String status = "loading";
    private boolean closed;
    private boolean inFlight;
    private boolean dirty = true;
    private boolean quoteDirty;
    private int ticks;
    @Nullable private String selectedBuyId;
    private List<JsonObject> lastPicks = List.of();
    private JsonObject lastBox = new JsonObject();
    @Nullable private JsonObject selected;
    @Nullable private JsonObject quote;
    private String message = "";
    private int[] flash = new int[ConsignmentMenu.OFFER_SLOTS];
    /** The item book once asked for (item ids), else null; it rides every state push after that. */
    @Nullable private List<String> book;
    private int flashSeq;
    private boolean messageOk = true;
    private int messageSeq;

    ConsignmentSession(ConsignmentMenu menu, ServerPlayer player, BrokerEntity broker) {
        this.menu = menu;
        this.player = player;
        this.browseSeed = broker.browseSeed();
    }

    ServerPlayer player() {
        return player;
    }

    ConsignmentMenu menu() {
        return menu;
    }

    /** Opens the visit; the offers it shows are the ones this window decides. */
    void start() {
        inFlight = true;
        MarketService.openVisit(player).whenComplete((r, err) -> {
            inFlight = false;
            if (err != null || r == null) {
                status = "unreachable";
            } else if (!r.ok()) {
                status = r.error().isEmpty() ? "unavailable" : r.error();
            } else {
                for (JsonElement l : ConsignmentView.arr(r.data(), "listings")) {
                    if (!l.isJsonObject()) continue;
                    for (JsonElement o : ConsignmentView.arr(l.getAsJsonObject(), "offers")) {
                        if (o.isJsonObject()) shown.add(ConsignmentView.str(o.getAsJsonObject(), "id"));
                    }
                }
            }
            dirty = true;
        });
    }

    void tick() {
        if (closed) return;
        if (++ticks >= REFRESH_TICKS) dirty = true;
        if (dirty && !inFlight) refresh();
    }

    void close() {
        if (closed) return;
        closed = true;
        MarketService.closeVisit(player).exceptionally(err -> {
            LOGGER.warn("[DungeonTrain] Broker: closing the visit failed for {}", player.getGameProfile().getName(), err);
            return null;
        });
    }

    void onPaneChanged() {
        quoteDirty = true;
        dirty = true;
    }

    void onSellSlotChanged() {
        quoteDirty = true;
        dirty = true;
    }

    /** @return whether the selection changed */
    boolean select(String listingId) {
        String was = selectedBuyId == null ? "" : selectedBuyId;
        if (listingId.equals(was)) return false;
        selectedBuyId = listingId.isEmpty() ? null : listingId;
        selected = null;
        // A sold row leaves the list once the player looks elsewhere.
        lastPicks = lastPicks.stream().filter(l -> !ConsignmentView.bool(l, "sold")).toList();
        dirty = true;
        return true;
    }

    /** The Buy row with this id as last read, or null (closed rows included, marked sold). */
    @Nullable
    JsonObject pickRow(String id) {
        for (JsonObject l : lastPicks) {
            if (id.equals(ConsignmentView.str(l, "id")) && !ConsignmentView.bool(l, "sold")) return l;
        }
        return null;
    }

    /** The ask of the listing on show (display rows), or empty for a barter listing or none. */
    List<JsonObject> selectedAsk() {
        List<JsonObject> out = new ArrayList<>();
        JsonObject row = selected;
        if (row == null && selectedBuyId != null) row = pickRow(selectedBuyId);
        if (row == null) return out;
        for (JsonElement e : ConsignmentView.arr(row, "ask")) if (e.isJsonObject()) out.add(e.getAsJsonObject());
        return out;
    }

    /** The item book the player asked for: send it now. */
    void book(List<String> ids) {
        book = List.copyOf(ids);
        push();
    }

    /** A ghost fill finished: show which payment slots fell short, right away. */
    void flash(int[] perSlot) {
        flash = perSlot.clone();
        flashSeq++;
        push();
    }

    /** The {@code open} count of the quote the player saw (the fee is charged from it). */
    /** Read the listing quote again on the next poll: the player's open listings may have changed. */
    void requote() {
        quoteDirty = true;
    }

    /** Whether a listing quote (fee and open-listing count) has been read for the item in the sell slot. */
    boolean hasQuote() {
        return quote != null;
    }

    int quotedOpen() {
        return quote == null ? 0 : ConsignmentView.num(quote, "open");
    }

    /** Ids of the viewer's own listings, from the last box read. */
    Set<String> myListingIds() {
        Set<String> ids = new HashSet<>();
        for (JsonElement l : ConsignmentView.arr(lastBox, "listings")) {
            if (l.isJsonObject()) ids.add(ConsignmentView.str(l.getAsJsonObject(), "id"));
        }
        return ids;
    }

    /** An action finished: show its outcome and read the market again. */
    void report(String langKey, boolean ok) {
        message = langKey;
        messageOk = ok;
        messageSeq++;
        quoteDirty = true;
        dirty = true;
        push();
    }

    // ---- reading the market ----------------------------------------------------------------------

    private void refresh() {
        dirty = false;
        ticks = 0;
        if (!status.equals("ok") && !status.equals("loading") && !MarketService.isOpen()) {
            push();
            return;
        }
        inFlight = true;
        MarketService.box(player)
            .thenCompose(box -> {
                if (!box.ok()) return CompletableFuture.completedFuture(box);
                lastBox = box.data();
                return MarketService.openListingIds(player);
            })
            .thenCompose(ids -> ids.ok() && ids.data().has("ids") ? readPicks(ids.data()) : done(ids))
            .thenCompose(picks -> picks.ok() ? readSelected() : done(picks))
            .thenCompose(sel -> sel.ok() ? readQuote() : done(sel))
            .whenComplete((r, err) -> {
                inFlight = false;
                if (err != null || r == null) status = "unreachable";
                else status = r.ok() ? "ok" : (r.error().isEmpty() ? "unavailable" : r.error());
                push();
            });
    }

    /** Listings read per refresh: the relay's batch limit (market.js PAGE_SIZE). */
    private static final int PICK_READ = 20;

    private CompletableFuture<MarketResult> readPicks(JsonObject idsData) {
        List<String> open = new ArrayList<>();
        for (JsonElement e : ConsignmentView.arr(idsData, "ids")) open.add(e.getAsString());
        Set<String> mine = myListingIds();
        // Read more than are shown, so the list still fills after identical trades collapse to one row.
        List<String> picks = BrokerBrowse.pick(open, Function.identity(), mine::contains, browseSeed, PICK_READ);
        if (picks.isEmpty()) {
            mergePicks(List.of());
            return done(MarketResult.success(null));
        }
        return MarketService.listingsByIds(player, picks).thenApply(r -> {
            if (!r.ok()) return r;
            List<JsonObject> rows = new ArrayList<>();
            for (JsonElement e : ConsignmentView.arr(r.data(), "listings")) if (e.isJsonObject()) rows.add(e.getAsJsonObject());
            mergePicks(DistinctTrades.of(rows, selectedBuyId, BrokerBrowse.LIMIT));
            return r;
        });
    }

    /** The new picks, with the selected listing kept in its old place (marked sold) if it has closed. */
    private void mergePicks(List<JsonObject> rows) {
        List<JsonObject> next = new ArrayList<>(rows);
        if (selectedBuyId != null && rows.stream().noneMatch(r -> selectedBuyId.equals(ConsignmentView.str(r, "id")))) {
            for (int i = 0; i < lastPicks.size(); i++) {
                JsonObject old = lastPicks.get(i);
                if (!selectedBuyId.equals(ConsignmentView.str(old, "id"))) continue;
                JsonObject sold = old.deepCopy();
                sold.addProperty("sold", true);
                next.add(Math.min(i, next.size()), sold);
                if (!ConsignmentView.bool(old, "sold") && menu.pane().isBuy()) {
                    menu.handBackOfferSlots(player);
                }
            }
        }
        lastPicks = List.copyOf(next);
    }

    private CompletableFuture<MarketResult> readSelected() {
        String id = selectedBuyId;
        if (id == null) {
            selected = null;
            return done(MarketResult.success(null));
        }
        return MarketService.listing(player, id).thenApply(r -> {
            boolean sold = lastPicks.stream().anyMatch(l -> id.equals(ConsignmentView.str(l, "id"))
                && ConsignmentView.bool(l, "sold"));
            JsonObject sel = r.ok() ? r.data().deepCopy() : new JsonObject();
            sel.addProperty("id", id);
            if (!r.ok() || !"ACTIVE".equals(ConsignmentView.str(sel, "state"))) sold = true;
            sel.addProperty("sold", sold);
            selected = sel;
            return MarketResult.success(null);
        });
    }

    private CompletableFuture<MarketResult> readQuote() {
        if (!menu.pane().isNewListing()) {
            quote = null;
            return done(MarketResult.success(null));
        }
        ItemStack stack = menu.ownItem(ConsignmentMenu.SELL_SLOT);
        if (stack.isEmpty()) {
            quote = null;
            return done(MarketResult.success(null));
        }
        if (!quoteDirty && quote != null) return done(MarketResult.success(null));
        quoteDirty = false;
        return MarketService.quote(player, stack.copy()).thenApply(r -> {
            quote = r.ok() ? r.data() : null;
            return MarketResult.success(null);
        });
    }

    private static CompletableFuture<MarketResult> done(MarketResult r) {
        return CompletableFuture.completedFuture(r);
    }

    // ---- sending ---------------------------------------------------------------------------------

    private void push() {
        if (closed || player.containerMenu != menu) return;
        DungeonTrainNet.sendTo(player, new ConsignmentStatePacket(menu.containerId, state().toString()));
    }

    JsonObject state() {
        JsonObject o = new JsonObject();
        o.addProperty("status", status);
        JsonArray buy = new JsonArray();
        lastPicks.forEach(buy::add);
        o.add("buy", buy);
        if (selected != null) o.add("sel", selected);
        o.add("mine", ConsignmentView.arr(lastBox, "listings"));
        o.add("offers", ConsignmentView.arr(lastBox, "offers"));
        o.add("box", ConsignmentView.arr(lastBox, "box"));
        o.addProperty("open", ConsignmentView.num(lastBox, "open"));
        o.addProperty("maxOpen", ConsignmentView.num(lastBox, "maxOpen"));
        if (quote != null) o.add("quote", quote);
        JsonArray s = new JsonArray();
        shown.forEach(s::add);
        o.add("shown", s);
        o.addProperty("message", message);
        o.addProperty("messageOk", messageOk);
        o.addProperty("messageSeq", messageSeq);
        JsonArray f = new JsonArray();
        for (int v : flash) f.add(v);
        o.add("flash", f);
        o.addProperty("flashSeq", flashSeq);
        if (book != null) {
            JsonArray b = new JsonArray();
            book.forEach(b::add);
            o.add("book", b);
        }
        return o;
    }
}
