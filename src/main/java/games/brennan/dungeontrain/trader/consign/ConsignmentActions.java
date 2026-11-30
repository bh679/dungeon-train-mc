package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.market.MarketResult;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.market.MarketWire;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Carries out what the player pressed in the broker's window ({@link ConsignmentAction}). Items to hand
 * over come out of the menu's slots (offer, sell) or, for an exact-ask trade, out of the inventory;
 * the market owns them from then on and gives them back itself if it refuses. Each outcome is shown on
 * the screen as one line and the window reads the market again.
 */
public final class ConsignmentActions {

    private static final Logger LOGGER = LogUtils.getLogger();
    private ConsignmentActions() {}

    /** A listing's note is capped here; the relay keeps up to 16384 characters of book text. */
    public static final int MAX_NOTE = 256;

    public static void handle(ServerPlayer player, int containerId, ConsignmentAction action, String arg,
                              List<ItemStack> ask, String note) {
        if (!(player.containerMenu instanceof ConsignmentMenu menu) || menu.containerId != containerId) return;
        ConsignmentSession session = menu.session();
        if (session == null) return;
        if (action == ConsignmentAction.SELECT) {
            // Whatever was put up against the last listing and not yet offered goes back to the inventory.
            if (session.select(arg)) menu.handBackOfferSlots(player);
            return;
        }
        if (action == ConsignmentAction.BOOK) {
            session.book(ItemBook.forPlayer(player));
            return;
        }
        if (action == ConsignmentAction.FILL || action == ConsignmentAction.FILL_ALL || action == ConsignmentAction.PICK) {
            ghost(player, menu, session, action, arg);
            return;
        }
        CompletableFuture<MarketResult> call = switch (action) {
            case TRADE -> trade(player, menu, arg);
            case OFFER -> offer(player, menu, arg);
            case WITHDRAW -> withdraw(player, arg);
            case REPORT -> MarketService.report(player, arg);
            case LIST -> list(player, menu, session, ask, note);
            case CANCEL -> takeBack(player, arg);
            case ACCEPT -> MarketService.accept(player, arg);
            case REJECT -> MarketService.reject(player, arg);
            case COLLECT -> MarketService.collect(player, arg.isEmpty() ? List.of() : List.of(arg));
            case SELECT, FILL, FILL_ALL, PICK, BOOK -> CompletableFuture.completedFuture(MarketResult.success(null));
        };
        call.whenComplete((r, err) -> {
            if (err != null) LOGGER.warn("[DungeonTrain] Broker: {} failed for {}", action, player.getGameProfile().getName(), err);
            boolean ok = err == null && r != null && r.ok();
            // Any market action can change how many listings are open, and so the next listing's fee.
            session.requote();
            // Your own purchase isn't "sold while you were looking": let the row go.
            if (ok && action == ConsignmentAction.TRADE) session.select("");
            String key = ok && returned(r) ? ConsignmentMessages.doneKey(action) + ".returned"
                : ok ? ConsignmentMessages.doneKey(action)
                : ConsignmentMessages.errorKey(err != null || r == null ? "unreachable" : r.error());
            session.report(key, ok);
        });
    }


    /**
     * Take back a pending offer. The market refuses if the seller already accepted it; otherwise
     * {@link MarketService#withdrawOffer} claims its items straight into the inventory, and whatever
     * doesn't fit stays in the box. Free slots are counted first so the right line is said
     * ({@link #markReturned}).
     */
    private static CompletableFuture<MarketResult> withdraw(ServerPlayer player, String offerId) {
        int room = games.brennan.dungeontrain.market.MarketGive.freeSlots(player);
        return MarketService.withdrawOffer(player, offerId).thenApply(r -> markReturned(r, room));
    }

    /** Take back your own listing: the same straight-to-inventory return as a withdrawn offer. */
    private static CompletableFuture<MarketResult> takeBack(ServerPlayer player, String listingId) {
        int room = games.brennan.dungeontrain.market.MarketGive.freeSlots(player);
        return MarketService.cancel(player, listingId).thenApply(r -> markReturned(r, room));
    }

    /**
     * A return the market answered with its lots, into an inventory that had room for all of them,
     * came straight back: say so ({@code done.<action>.returned}). Otherwise the plain line, which
     * points at the collect rows.
     */
    private static MarketResult markReturned(MarketResult r, int room) {
        List<String> lots = lotIds(r);
        return r.ok() && !lots.isEmpty() && room >= lots.size() ? MarketResult.success(returnedData()) : r;
    }

    static List<String> lotIds(MarketResult r) {
        List<String> out = new ArrayList<>();
        if (r == null || !r.ok() || r.data() == null || !r.data().has("lotIds") || !r.data().get("lotIds").isJsonArray()) {
            return out;
        }
        for (JsonElement e : r.data().getAsJsonArray("lotIds")) {
            if (e.isJsonPrimitive()) out.add(e.getAsString());
        }
        return out;
    }

    /**
     * Marks a return that came straight back to the inventory. Not "returned": the relay's buy and cancel
     * answers already carry a field by that name (how many other offers went back).
     */
    private static final String STRAIGHT_BACK = "dt_straight_back";

    private static JsonObject returnedData() {
        JsonObject o = new JsonObject();
        o.addProperty(STRAIGHT_BACK, true);
        return o;
    }

    private static boolean returned(MarketResult r) {
        return r != null && r.data() != null && r.data().has(STRAIGHT_BACK);
    }

    // ---- Buy -------------------------------------------------------------------------------------

    /**
     * Pay a listing from the payment slots: exactly the ask trades, the ask plus more overpays (the
     * seller keeps the extra). The market checks the payment; a refusal hands the items back.
     */
    private static CompletableFuture<MarketResult> trade(ServerPlayer player, ConsignmentMenu menu, String listingId) {
        List<ItemStack> payment = menu.takeOfferItems();
        if (payment.isEmpty()) return failed("no_items");
        return MarketService.buy(player, listingId, payment);
    }

    // ---- ghost slots -----------------------------------------------------------------------------

    /**
     * The selected listing's ask, as ghosts in the payment slots: fill one (shift-click), fill all (shift
     * double-click) or pick one onto the cursor (click), all from the player's inventory. Each touched
     * slot flashes orange when the inventory had some but not enough, red when it had none.
     */
    static void ghost(ServerPlayer player, ConsignmentMenu menu, ConsignmentSession session, ConsignmentAction action,
                      String arg) {
        List<JsonObject> ask = session.selectedAsk();
        if (ask.isEmpty()) return;
        int[] flash = new int[ConsignmentMenu.OFFER_SLOTS];
        if (action == ConsignmentAction.FILL_ALL) {
            for (int i = 0; i < Math.min(ask.size(), flash.length); i++) flash[i] = fillOne(player, menu, ask.get(i), i);
        } else {
            int i;
            try {
                i = Integer.parseInt(arg);
            } catch (NumberFormatException e) {
                return;
            }
            if (i < 0 || i >= Math.min(ask.size(), flash.length)) return;
            if (action == ConsignmentAction.FILL) {
                flash[i] = fillOne(player, menu, ask.get(i), i);
            } else if (!menu.pickToCursor(player, Math.max(1, ConsignmentView.num(ask.get(i), "count")), matcher(player, ask.get(i)))) {
                flash[i] = ConsignmentMenu.FLASH_MISSING;
            }
        }
        session.flash(flash);
    }

    private static int fillOne(ServerPlayer player, ConsignmentMenu menu, JsonObject want, int i) {
        return menu.fillFromInventory(player, i, ItemStack.EMPTY, Math.max(1, ConsignmentView.num(want, "count")),
            matcher(player, want));
    }

    /** Same item and same components hash as an asked display row. */
    static java.util.function.Predicate<ItemStack> matcher(ServerPlayer player, JsonObject want) {
        String id = ConsignmentView.str(want, "id");
        String hash = ConsignmentView.str(want, "hash");
        return st -> BuiltInRegistries.ITEM.getKey(st.getItem()).toString().equals(id)
            && MarketWire.componentHash(st, player.registryAccess()).equals(hash);
    }

    private static CompletableFuture<MarketResult> offer(ServerPlayer player, ConsignmentMenu menu, String listingId) {
        List<ItemStack> items = menu.takeOfferItems();
        if (items.isEmpty()) return failed("no_items");
        return MarketService.offer(player, listingId, items);
    }

    // ---- Sell ------------------------------------------------------------------------------------

    /**
     * List the sell slot with an exact ask, a note, or both. No ask means offers only (the note says what
     * the seller will take); an ask with a note shows buyers both.
     */
    private static CompletableFuture<MarketResult> list(ServerPlayer player, ConsignmentMenu menu,
                                                        ConsignmentSession session, List<ItemStack> askIn, String noteIn) {
        if (menu.ownItem(ConsignmentMenu.SELL_SLOT).isEmpty()) return failed("no_items");
        List<ItemStack> ask = cleanAsk(askIn);
        if (ask == null) return failed("bad_ask");
        String note = cleanNote(noteIn);
        if (ask.isEmpty() && note == null) return failed("no_terms");
        // The fee follows the open-listing count in the quote; with none read yet the market isn't
        // answering, so don't guess a count the relay would refuse as fee_changed.
        if (!session.hasQuote()) return failed("unreachable");
        ItemStack stack = menu.takeOwn(ConsignmentMenu.SELL_SLOT);
        return MarketService.sell(player, stack, ask.isEmpty() ? null : ask, note, session.quotedOpen());
    }

    /** The typed note, trimmed and capped; null when blank. */
    static String cleanNote(String note) {
        if (note == null) return null;
        String t = note.strip();
        if (t.isEmpty()) return null;
        return t.length() > MAX_NOTE ? t.substring(0, MAX_NOTE) : t;
    }

    /** The ask as sent: 1 to {@link MarketService#MAX_STACKS} stacks, each 1 to a full stack. Else null. */
    static List<ItemStack> cleanAsk(List<ItemStack> ask) {
        if (ask == null) return null;
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : ask) {
            if (s == null || s.isEmpty()) continue;
            if (s.getCount() < 1 || s.getCount() > s.getMaxStackSize() || Untradable.holds(s)) return null;
            out.add(s.copy());
        }
        return out.size() > MarketService.MAX_STACKS ? null : out;
    }

    private static CompletableFuture<MarketResult> failed(String code) {
        return CompletableFuture.completedFuture(MarketResult.failure(code));
    }
}
