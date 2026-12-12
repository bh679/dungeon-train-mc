package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.market.MarketEvents;
import games.brennan.dungeontrain.market.VisitOpenGate;
import games.brennan.dungeontrain.market.MarketFee;
import games.brennan.dungeontrain.market.MarketResult;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.market.MarketValue;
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
 * <p>The market has no push, so the session re-reads it straight after each action and otherwise on a
 * wait that grows while nothing changes ({@link PollBackoff}): the player's box (listings, offers,
 * Collect), the open listing ids, the broker's picks ({@link BrokerBrowse#pick} over those ids, the
 * viewer's own skipped) and the selected Buy listing. The listing fee is worked out here from the box
 * just read. A selected pick stays in place while it is still open, even when it is no longer among the
 * picks; once the market says it has closed it is marked sold, until the player picks another row.</p>
 *
 * <p>State goes to the client at most once a tick. The selected listing (its item can be large) and the
 * item book are sent only when they change; a push without them says so ({@code selSame},
 * {@code bookSame}) and the client keeps what it had.</p>
 *
 * <p>Opening the window opens the seller's visit, or continues the one already open. Closing the window
 * leaves it open: it ends only when this trader despawns ({@link MarketService#traderGone}), and then the
 * offers it showed that the seller didn't decide go back. An offer arriving while the window is open joins
 * the visit at the next read ({@link #joinNewOffers}), so it can be decided at once; only if that fails is
 * it left out of {@link #shown}, and the screen marks it for the next time it opens.</p>
 */
final class ConsignmentSession {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Fewest ticks between two market reads, however the window is used. */
    static final int MIN_READ_GAP_TICKS = 10;
    /** The status sent instead of a state too large for one packet. */
    static final String TOO_BIG = "too_big";

    private final ConsignmentMenu menu;
    private final ServerPlayer player;
    private final long browseSeed;
    private final java.util.UUID traderId;
    private final Set<String> shown = new HashSet<>();
    /** The visit has not opened yet (its request failed); the next read opens it first. */
    private boolean visitPending;
    private final ActionThrottle throttle = new ActionThrottle();
    private final PollBackoff backoff = new PollBackoff();
    private String status = "loading";
    private boolean closed;
    private boolean inFlight;
    private boolean dirty = true;
    /** Only the selected listing needs reading (the player picked a row). */
    private boolean selectDirty;
    /** Only the offer opened in detail needs reading (the player opened one of their offers). */
    private boolean offerSelDirty;
    private long lastReadAt = Long.MIN_VALUE / 2;
    private int lastReadSignature;
    private boolean pushPending;
    private long lastPushAt = Long.MIN_VALUE;
    /** A market action ran in this window: the trader's held-up item is refreshed when it closes. */
    private boolean acted;
    @Nullable private String selectedBuyId;
    private List<JsonObject> lastPicks = List.of();
    private JsonObject lastBox = new JsonObject();
    /** Open listing ids from the last read, or null when they couldn't be read. */
    @Nullable private Set<String> openIds;
    @Nullable private JsonObject selected;
    /** The offer on one of the player's listings open in detail ({@code offerSel}), else null. */
    @Nullable private String selectedOfferId;
    @Nullable private JsonObject offerSelected;
    @Nullable private JsonObject quote;
    private String message = "";
    private int[] flash = new int[ConsignmentMenu.OFFER_SLOTS];
    /** The item book once asked for (item ids), else null. Built once per window. */
    @Nullable private List<String> book;
    private int flashSeq;
    private boolean messageOk = true;
    private int messageSeq;
    /** What the client already holds: the selected listing's JSON and whether it has the book. */
    @Nullable private String sentSelected;
    @Nullable private String sentOfferSel;
    private boolean sentBook;

    ConsignmentSession(ConsignmentMenu menu, ServerPlayer player, BrokerEntity broker) {
        this.menu = menu;
        this.player = player;
        this.browseSeed = broker.browseSeed();
        this.traderId = broker.getUUID();
    }

    ServerPlayer player() {
        return player;
    }

    ConsignmentMenu menu() {
        return menu;
    }

    ActionThrottle throttle() {
        return throttle;
    }

    long now() {
        return player.server.getTickCount();
    }

    /** Opens the visit; the offers it shows are the ones this window decides. */
    void start() {
        // Anything of theirs the market answered "try again" to is retried now, not at the next pass.
        MarketEvents.traderOpened(player);
        if (!VisitOpenGate.tryOpen(player.getUUID(), now())) {
            // Opened again within the gap: no new relay call now; the first read opens the visit once due.
            visitPending = true;
            return;
        }
        inFlight = true;
        openVisit().whenComplete((r, err) -> {
            inFlight = false;
            if (err != null || r == null) {
                status = "unreachable";
            } else if (!r.ok()) {
                status = r.error().isEmpty() ? "unavailable" : r.error();
            }
            dirty = true;
            // Show a failure now, not after the next read (which may wait out a timeout of its own).
            if (!status.equals("loading")) push();
        });
    }

    /**
     * Open (or continue) the visit and note the offers it shows. Until one succeeds the next read tries
     * again first, so a relay that timed out when the window opened still gets its visit once it answers.
     */
    private CompletableFuture<MarketResult> openVisit() {
        return MarketService.openVisit(player, traderId).whenComplete((r, err) -> {
            visitPending = err != null || r == null || !r.ok();
            if (!visitPending) shown.addAll(offerIds(r.data()));
        });
    }

    /** Every offer id under {@code data.listings[].offers}: the shape of both the visit and the box. */
    static Set<String> offerIds(JsonObject data) {
        Set<String> ids = new HashSet<>();
        for (JsonElement l : ConsignmentView.arr(data, "listings")) {
            if (!l.isJsonObject()) continue;
            for (JsonElement o : ConsignmentView.arr(l.getAsJsonObject(), "offers")) {
                if (o.isJsonObject()) ids.add(ConsignmentView.str(o.getAsJsonObject(), "id"));
            }
        }
        return ids;
    }

    /**
     * Offers that reached the box since the visit opened join it now: opening the visit again continues
     * it and adds every pending offer to what it has shown, so they can be decided in this window and go
     * back with the rest if the trader despawns. A failed open leaves them for the next visit, as before.
     */
    private CompletableFuture<Void> joinNewOffers(JsonObject box) {
        if (shown.containsAll(offerIds(box))) return CompletableFuture.completedFuture(null);
        // Not yet: a later read tries again (the new offers are still not in shown).
        if (!VisitOpenGate.tryOpen(player.getUUID(), now())) return CompletableFuture.completedFuture(null);
        return MarketService.openVisit(player, traderId).handle((r, err) -> {
            if (err == null && r != null && r.ok()) shown.addAll(offerIds(r.data()));
            return null;
        });
    }

    /** Every server tick while open (and on any other menu broadcast): send what's pending, read when due. */
    void tick() {
        if (closed) return;
        long now = now();
        if (pushPending && now != lastPushAt) {
            pushPending = false;
            lastPushAt = now;
            send();
        }
        if (now - lastReadAt >= backoff.interval()) dirty = true;
        if (inFlight || now - lastReadAt < MIN_READ_GAP_TICKS) return;
        if (dirty) refresh();
        else if (selectDirty) refreshSelected();
        else if (offerSelDirty) refreshOfferSelected();
    }

    void close() {
        if (closed) return;
        closed = true;
        if (!acted) return;
        // The box last read is current unless a read after the last trade is still due or on its way.
        if (dirty || inFlight) readBoxForCue();
        else MarketEvents.traderWindowClosed(player, lastBox, true);
    }

    /** One more read of the box, for what the trader holds up, after the window closed mid-trade. */
    private void readBoxForCue() {
        MarketService.box(player).thenAccept(r -> {
            if (r.ok()) MarketEvents.traderWindowClosed(player, r.data(), true);
        });
    }

    /** A pane change: nothing new to read, only the fee to work out again for the sell slot. */
    void onPaneChanged() {
        requote();
        push();
    }

    void onSellSlotChanged() {
        requote();
        push();
    }

    /** @return whether the selection changed */
    boolean select(String listingId) {
        String was = selectedBuyId == null ? "" : selectedBuyId;
        if (listingId.equals(was)) return false;
        selectedBuyId = listingId.isEmpty() ? null : listingId;
        selected = null;
        // A sold row leaves the list once the player looks elsewhere.
        lastPicks = lastPicks.stream().filter(l -> !ConsignmentView.bool(l, "sold")).toList();
        // Only the listing itself needs reading; the rest of the market is read on its own schedule.
        selectDirty = true;
        push();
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

    /**
     * Open offer {@code offerId} (on one of the player's listings) in detail, or none for empty: its
     * stacks are read in full, for the detail view's tooltips and the look-inside grid. Read only.
     */
    void selectOffer(String offerId) {
        String next = offerId == null || offerId.isEmpty() ? null : offerId;
        if (java.util.Objects.equals(next, selectedOfferId)) return;
        selectedOfferId = next;
        offerSelected = null;
        offerSelDirty = next != null;
        push();
    }

    /** The item blob of {@code listingId} as last read, or null when it isn't the listing on show or hasn't been read. */
    @Nullable
    String selectedBlob(String listingId) {
        JsonObject row = selected;
        if (row == null || !listingId.equals(ConsignmentView.str(row, "id"))) return null;
        return ConsignmentView.nullableStr(row, "blob");
    }

    /**
     * The ask of the listing on show as the payment slots show it (display rows): its item rows, then its
     * emerald price as stacks ({@link EmeraldPrice#rows}); empty for a barter listing or none.
     */
    List<JsonObject> selectedAsk() {
        List<JsonObject> out = new ArrayList<>();
        JsonObject row = selected;
        if (row == null && selectedBuyId != null) row = pickRow(selectedBuyId);
        if (row == null) return out;
        for (JsonElement e : ConsignmentView.arr(row, "ask")) if (e.isJsonObject()) out.add(e.getAsJsonObject());
        out.addAll(EmeraldPrice.rows(EmeraldPrice.clamp(ConsignmentView.num(row, "price"))));
        return out;
    }

    /**
     * Whether the viewer's own pending offer on the selected listing is shown in place of the payment
     * slots, as the screen does: then those slots take nothing.
     */
    boolean selectedHasMyOffer() {
        String id = selectedBuyId;
        if (id == null) return false;
        JsonObject sel = selected;
        if (sel != null && id.equals(ConsignmentView.str(sel, "id")) && !ConsignmentView.arr(sel, "myOffers").isEmpty()) {
            return true;
        }
        return myOfferListingIds().contains(id);
    }

    /** Whether the item book has been built for this window. */
    boolean hasBook() {
        return book != null;
    }

    /** The item book the player asked for: built once, sent once. */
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

    /** Work the listing fee out again (from the box last read): the player's open listings may have changed. */
    void requote() {
        quote = quoteFor(menu.pane().isNewListing() ? menu.ownItem(ConsignmentMenu.SELL_SLOT) : ItemStack.EMPTY);
    }

    /** Whether a listing quote (fee and open-listing count) is known for the item in the sell slot. */
    boolean hasQuote() {
        return quote != null;
    }

    /** The {@code open} count of the quote the player saw (the fee is charged from it). */
    int quotedOpen() {
        return quote == null ? 0 : ConsignmentView.num(quote, "open");
    }

    /**
     * What listing {@code stack} costs from the box last read: {@code open, max, percent, fee, value}, the
     * same answer as {@link MarketService#quote} without reading the box again. Null with no box read.
     */
    @Nullable
    private JsonObject quoteFor(ItemStack stack) {
        if (stack.isEmpty() || !lastBox.has("open")) return null;
        int open = ConsignmentView.num(lastBox, "open");
        long value = MarketValue.of(stack);
        JsonObject q = new JsonObject();
        q.addProperty("open", open);
        q.addProperty("max", MarketFee.MAX_OPEN_LISTINGS);
        q.addProperty("percent", MarketFee.percent(open));
        q.addProperty("fee", MarketFee.emeralds(value, open));
        q.addProperty("value", value);
        return q;
    }

    /** Ids of the viewer's own listings, from the last box read. */
    Set<String> myListingIds() {
        Set<String> ids = new HashSet<>();
        for (JsonElement l : ConsignmentView.arr(lastBox, "listings")) {
            if (l.isJsonObject()) ids.add(ConsignmentView.str(l.getAsJsonObject(), "id"));
        }
        return ids;
    }

    /** Listings the viewer has a pending offer on: they show in the offer rows above, not again below. */
    Set<String> myOfferListingIds() {
        Set<String> ids = new HashSet<>();
        for (JsonElement o : ConsignmentView.arr(lastBox, "offers")) {
            if (o.isJsonObject()) ids.add(ConsignmentView.str(o.getAsJsonObject(), "listingId"));
        }
        return ids;
    }

    /** An action finished: show its outcome and read the market again soon. */
    void report(String langKey, boolean ok) {
        if (closed) {
            // The window closed before the answer: the trader's held-up item is read again all the same.
            acted = true;
            readBoxForCue();
            return;
        }
        message = langKey;
        messageOk = ok;
        messageSeq++;
        acted = true;
        backoff.reset();
        dirty = true;
        push();
    }

    // ---- reading the market ----------------------------------------------------------------------

    /** Read just the selected listing (the player picked another row). */
    private void refreshSelected() {
        selectDirty = false;
        lastReadAt = now();
        inFlight = true;
        readSelected().whenComplete((r, err) -> {
            inFlight = false;
            push();
        });
    }

    /** Read just the offer open in detail. */
    private void refreshOfferSelected() {
        offerSelDirty = false;
        lastReadAt = now();
        inFlight = true;
        readOfferSelected().whenComplete((r, err) -> {
            inFlight = false;
            push();
        });
    }

    private void refresh() {
        dirty = false;
        selectDirty = false;
        lastReadAt = now();
        if (!status.equals("ok") && !status.equals("loading") && !MarketService.isOpen()) {
            push();
            return;
        }
        inFlight = true;
        // The visit failed to open earlier: open it first; whatever it answers, the box read still runs.
        (visitPending && VisitOpenGate.tryOpen(player.getUUID(), now())
            ? openVisit().handle((v, e) -> v) : CompletableFuture.<MarketResult>completedFuture(null))
            .thenCompose(v -> MarketService.box(player))
            .thenCompose(box -> {
                if (!box.ok()) return CompletableFuture.completedFuture(box);
                lastBox = box.data();
                return joinNewOffers(lastBox).thenApply(x -> box);
            })
            .thenCompose(box -> {
                if (!box.ok()) return CompletableFuture.completedFuture(box);
                // The relay picks this broker's rows itself; an older relay without that answers with
                // every open id, and the picks are made here.
                return MarketService.picks(player, browseSeed, PICK_READ).thenCompose(picked -> picked.ok() && picked.data().has("ids")
                    ? readPicks(picked.data(), true)
                    : MarketService.openListingIds(player).thenCompose(ids ->
                        ids.ok() && ids.data().has("ids") ? readPicks(ids.data(), false) : done(ids)));
            })
            .thenCompose(picks -> picks.ok() ? readSelected() : done(picks))
            .whenComplete((r, err) -> {
                inFlight = false;
                if (err != null || r == null) status = "unreachable";
                else status = r.ok() ? "ok" : (r.error().isEmpty() ? "unavailable" : r.error());
                requote();
                // Changed means changed on screen: the box, the trader's rows or the listing on show,
                // not any listing anywhere in the market.
                int signature = java.util.Objects.hash(lastBox.toString(), lastPicks.toString(),
                    selected == null ? "" : selected.toString());
                // A read the market didn't answer retries at the shortest wait, so its return shows at
                // once; a refusal is an answer and backs off as usual.
                if (status.equals("unreachable")) backoff.onFailedRead();
                else backoff.onRead(signature != lastReadSignature);
                lastReadSignature = signature;
                push();
            });
    }

    /** Listings read per refresh: the relay's batch limit (market.js PAGE_SIZE). */
    private static final int PICK_READ = 20;

    /**
     * @param idsData  {@code {ids:[…]}}: the broker's picks as the relay chose them ({@code picked}), else
     *                 every open listing id, picked from here
     */
    private CompletableFuture<MarketResult> readPicks(JsonObject idsData, boolean picked) {
        List<String> ids = new ArrayList<>();
        for (JsonElement e : ConsignmentView.arr(idsData, "ids")) ids.add(e.getAsString());
        // Only the full open set says a listing has closed; the relay's picks don't.
        openIds = picked ? null : new HashSet<>(ids);
        // Your own listings, and ones you have an offer on (shown above as your offer), aren't picks;
        // a withdrawn offer's listing comes back as soon as the offer is gone.
        Set<String> mine = myListingIds();
        Set<String> offered = myOfferListingIds();
        mine.addAll(offered);
        // Read more than are shown, so the list still fills after identical trades collapse to one row.
        List<String> picks = picked
            ? ids.stream().filter(id -> !mine.contains(id)).toList()
            : BrokerBrowse.pick(ids, Function.identity(), mine::contains, browseSeed, PICK_READ);
        if (picks.isEmpty()) {
            mergePicks(List.of(), offered);
            return done(MarketResult.success(null));
        }
        return MarketService.listingsByIds(player, picks).thenApply(r -> {
            if (!r.ok()) return r;
            List<JsonObject> rows = new ArrayList<>();
            for (JsonElement e : ConsignmentView.arr(r.data(), "listings")) if (e.isJsonObject()) rows.add(e.getAsJsonObject());
            mergePicks(DistinctTrades.of(rows, selectedBuyId, BrokerBrowse.LIMIT), offered);
            return r;
        });
    }

    /**
     * The new picks, with the selected listing kept in its old place when it isn't among them: unchanged
     * while the market still lists it as open, marked sold once it doesn't. One you just made an offer on
     * hasn't closed: it moved up to your offer rows, so it simply leaves.
     */
    private void mergePicks(List<JsonObject> rows, Set<String> offered) {
        List<JsonObject> next = new ArrayList<>(rows);
        String id = selectedBuyId;
        if (id != null && !offered.contains(id) && rows.stream().noneMatch(r -> id.equals(ConsignmentView.str(r, "id")))) {
            // Without the open set (the relay picked the rows) it counts as open until the listing itself
            // reads as closed (readSelected).
            boolean stillOpen = openIds == null || openIds.contains(id);
            for (int i = 0; i < lastPicks.size(); i++) {
                JsonObject old = lastPicks.get(i);
                if (!id.equals(ConsignmentView.str(old, "id"))) continue;
                if (stillOpen && !ConsignmentView.bool(old, "sold")) {
                    next.add(Math.min(i, next.size()), old);
                    continue;
                }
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

    /**
     * The offer's stacks in full. A failed read (an older relay without the read, the offer just closed,
     * unreachable) still opens the detail, from the offer's display rows alone.
     */
    private CompletableFuture<MarketResult> readOfferSelected() {
        String id = selectedOfferId;
        if (id == null) return done(MarketResult.success(null));
        return MarketService.offerItems(player, id).handle((r, err) -> {
            JsonObject sel = err == null && r != null && r.ok() && r.data() != null ? r.data().deepCopy() : new JsonObject();
            sel.addProperty("id", id);
            if (id.equals(selectedOfferId)) offerSelected = sel;
            return MarketResult.success(null);
        });
    }

    private CompletableFuture<MarketResult> readSelected() {
        String id = selectedBuyId;
        if (id == null) {
            selected = null;
            return done(MarketResult.success(null));
        }
        return MarketService.listing(player, id).thenApply(r -> {
            // A failed read (busy, unreachable) says nothing about the listing: keep what was shown.
            if (!r.ok() && !CLOSED_ANSWERS.contains(r.error())) return MarketResult.success(null);
            boolean sold = lastPicks.stream().anyMatch(l -> id.equals(ConsignmentView.str(l, "id"))
                && ConsignmentView.bool(l, "sold"));
            JsonObject sel = r.ok() ? r.data().deepCopy() : new JsonObject();
            sel.addProperty("id", id);
            if (!r.ok() || !"ACTIVE".equals(ConsignmentView.str(sel, "state"))) sold = true;
            sel.addProperty("sold", sold);
            // The player may have picked another row while this was read.
            if (id.equals(selectedBuyId)) {
                selected = sel;
                if (sold) markPickSold(id);
            }
            return MarketResult.success(null);
        });
    }

    /** The market says listing {@code id} has closed: its row shows sold, and the payment slots go back. */
    private void markPickSold(String id) {
        List<JsonObject> next = new ArrayList<>(lastPicks);
        for (int i = 0; i < next.size(); i++) {
            JsonObject row = next.get(i);
            if (!id.equals(ConsignmentView.str(row, "id")) || ConsignmentView.bool(row, "sold")) continue;
            JsonObject sold = row.deepCopy();
            sold.addProperty("sold", true);
            next.set(i, sold);
            if (menu.pane().isBuy()) menu.handBackOfferSlots(player);
        }
        lastPicks = List.copyOf(next);
    }

    /** Answers to a listing read that mean it is no longer open. */
    private static final Set<String> CLOSED_ANSWERS = Set.of("no_listing", "listing_closed", "not_found");

    private static CompletableFuture<MarketResult> done(MarketResult r) {
        return CompletableFuture.completedFuture(r);
    }

    // ---- sending ---------------------------------------------------------------------------------

    /** Send the state at the next tick; several changes in one tick go as one push. */
    private void push() {
        pushPending = true;
    }

    private void send() {
        if (closed || player.containerMenu != menu) return;
        JsonObject o = state();
        String sel = selected == null ? null : selected.toString();
        if (sel != null && sel.equals(sentSelected)) {
            o.remove("sel");
            o.addProperty("selSame", true);
        }
        String offerSel = offerSelected == null ? null : offerSelected.toString();
        if (offerSel != null && offerSel.equals(sentOfferSel)) {
            o.remove("offerSel");
            o.addProperty("offerSelSame", true);
        }
        if (book != null && sentBook) {
            o.remove("book");
            o.addProperty("bookSame", true);
        }
        String json = o.toString();
        if (json.length() > ConsignmentStatePacket.MAX_JSON && o.has("offerSel")) {
            // The offer's stacks are too large to send in full: the detail shows their display rows.
            LOGGER.warn("[DungeonTrain] Broker: state for {} is {} chars, over {}; sending the offer without its items",
                player.getGameProfile().getName(), json.length(), ConsignmentStatePacket.MAX_JSON);
            JsonObject slim = new JsonObject();
            slim.addProperty("id", ConsignmentView.str(o.getAsJsonObject("offerSel"), "id"));
            o.add("offerSel", slim);
            json = o.toString();
        }
        if (json.length() > ConsignmentStatePacket.MAX_JSON && o.has("sel")) {
            // The listing's item is too large to show: show it without, and say why.
            LOGGER.warn("[DungeonTrain] Broker: state for {} is {} chars, over {}; sending the listing without its item",
                player.getGameProfile().getName(), json.length(), ConsignmentStatePacket.MAX_JSON);
            JsonObject slim = o.getAsJsonObject("sel").deepCopy();
            slim.remove("blob");
            o.add("sel", slim);
            message = ConsignmentMessages.errorKey(TOO_BIG);
            messageOk = false;
            messageSeq++;
            o.addProperty("message", message);
            o.addProperty("messageOk", messageOk);
            o.addProperty("messageSeq", messageSeq);
            json = o.toString();
        }
        if (json.length() > ConsignmentStatePacket.MAX_JSON) {
            LOGGER.warn("[DungeonTrain] Broker: state for {} is still {} chars, over {}; sending status {}",
                player.getGameProfile().getName(), json.length(), ConsignmentStatePacket.MAX_JSON, TOO_BIG);
            JsonObject minimal = new JsonObject();
            minimal.addProperty("status", TOO_BIG);
            json = minimal.toString();
            sentSelected = null;
            sentOfferSel = null;
            sentBook = false;
        } else {
            sentSelected = sel;
            // What went out (slimmed or whole) is what the client holds.
            sentOfferSel = o.has("offerSel") ? offerSel : o.has("offerSelSame") ? sentOfferSel : null;
            if (book != null) sentBook = true;
        }
        DungeonTrainNet.sendTo(player, new ConsignmentStatePacket(menu.containerId, json));
    }

    JsonObject state() {
        JsonObject o = new JsonObject();
        o.addProperty("status", status);
        JsonArray buy = new JsonArray();
        lastPicks.forEach(buy::add);
        o.add("buy", buy);
        if (selected != null) o.add("sel", selected);
        if (offerSelected != null) o.add("offerSel", offerSelected);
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
