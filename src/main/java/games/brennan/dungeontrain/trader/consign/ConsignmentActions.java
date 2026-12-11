package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.market.MarketLotCheck;
import games.brennan.dungeontrain.market.MarketResult;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.market.MarketWire;
import games.brennan.dungeontrain.provenance.HackCheck;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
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
        if (action == ConsignmentAction.SELECT_OFFER) {
            session.selectOffer(arg);
            return;
        }
        if (action == ConsignmentAction.BOOK) {
            // Built once per window: the client keeps it until the window closes.
            if (!session.hasBook()) session.book(ItemBook.forPlayer(player));
            return;
        }
        long now = session.now();
        if (action == ConsignmentAction.FILL || action == ConsignmentAction.FILL_ALL || action == ConsignmentAction.PICK) {
            if (session.throttle().tryLocal(now)) ghost(player, menu, session, action, arg);
            return;
        }
        // One market action at a time per window, with a short pause between them.
        if (!session.throttle().tryMarket(now)) return;
        CompletableFuture<MarketResult> call;
        try {
            call = marketCall(player, menu, session, action, arg, ask, note);
        } catch (RuntimeException e) {
            session.throttle().marketDone(now);
            throw e;
        }
        // Back on the server thread: the session and its throttle are only ever touched there (inline when
        // the answer already arrived on it).
        call.whenCompleteAsync((r, err) -> {
            session.throttle().marketDone(session.now());
            if (err != null) LOGGER.warn("[DungeonTrain] Broker: {} failed for {}", action, player.getGameProfile().getName(), err);
            boolean ok = err == null && r != null && r.ok();
            // Any market action can change how many listings are open, and so the next listing's fee.
            session.requote();
            // Your own purchase isn't "sold while you were looking": let the row go.
            if (ok && action == ConsignmentAction.TRADE) session.select("");
            String key = ok ? ConsignmentMessages.doneKey(action)
                : ConsignmentMessages.errorKey(err != null || r == null ? "unreachable" : r.error());
            session.report(key, ok);
        }, player.server);
    }

    private static CompletableFuture<MarketResult> marketCall(ServerPlayer player, ConsignmentMenu menu,
                                                              ConsignmentSession session, ConsignmentAction action,
                                                              String arg, List<ItemStack> ask, String note) {
        return switch (action) {
            case TRADE -> trade(player, menu, session, arg);
            case OFFER -> offer(player, menu, session, arg);
            case WITHDRAW -> MarketService.withdrawOffer(player, arg);
            case REPORT -> ListingReportReason.isValid(note)
                ? MarketService.report(player, arg, note) : failed("bad_reason");
            case LIST -> list(player, menu, session, ask, parsePrice(arg), note);
            case CANCEL -> MarketService.cancel(player, arg);
            case ACCEPT -> MarketService.accept(player, arg);
            case REJECT -> MarketService.reject(player, arg);
            case COLLECT -> MarketService.collect(player, arg.isEmpty() ? List.of() : List.of(arg));
            case SELECT, SELECT_OFFER, FILL, FILL_ALL, PICK, BOOK -> CompletableFuture.completedFuture(MarketResult.success(null));
        };
    }


    // ---- Buy -------------------------------------------------------------------------------------

    /**
     * Pay a listing from the payment slots: exactly the ask trades, the ask plus more overpays (the
     * seller keeps the extra). The market checks the payment; a refusal hands the items back.
     */
    private static CompletableFuture<MarketResult> trade(ServerPlayer player, ConsignmentMenu menu,
                                                         ConsignmentSession session, String listingId) {
        if (unreadable(session.selectedBlob(listingId), player.registryAccess())) return failed("no_listing");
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
        int flash = menu.fillFromInventory(player, i, ItemStack.EMPTY, Math.max(1, ConsignmentView.num(want, "count")),
            matcher(player, want));
        if (flash != ConsignmentMenu.FLASH_MISSING) return flash;
        // A price stack the inventory has none of: the same value in the other kind, when it makes a stack.
        JsonObject other = otherMoney(want);
        return other == null ? flash
            : menu.fillFromInventory(player, i, ItemStack.EMPTY, ConsignmentView.num(other, "count"), matcher(player, other));
    }

    /**
     * A plain emerald or emerald block row as the same value in the other kind (9 emeralds a block), or
     * null when it isn't money or doesn't come out as one whole stack.
     */
    static @Nullable JsonObject otherMoney(JsonObject want) {
        String id = ConsignmentView.str(want, "id");
        String hash = ConsignmentView.str(want, "hash");
        int count = ConsignmentView.num(want, "count");
        long value = EmeraldPrice.moneyValue(id, hash, count);
        if (value <= 0) return null;
        // A block row becomes 9 emeralds each (one stack at most); an emerald row whole blocks.
        boolean toBlocks = value == count;
        if (toBlocks ? value % EmeraldPrice.PER_BLOCK != 0 : value > EmeraldPrice.STACK) return null;
        int n = (int) (toBlocks ? value / EmeraldPrice.PER_BLOCK : value);
        JsonObject r = new JsonObject();
        r.addProperty("id", toBlocks ? "minecraft:emerald_block" : "minecraft:emerald");
        r.addProperty("count", n);
        r.addProperty("hash", toBlocks ? EmeraldPrice.BLOCK_HASH : EmeraldPrice.EMERALD_HASH);
        return r;
    }

    /** Same item and same components hash as an asked display row. */
    static java.util.function.Predicate<ItemStack> matcher(ServerPlayer player, JsonObject want) {
        String id = ConsignmentView.str(want, "id");
        String hash = ConsignmentView.str(want, "hash");
        return st -> BuiltInRegistries.ITEM.getKey(st.getItem()).toString().equals(id)
            && MarketWire.componentHash(st, player.registryAccess()).equals(hash);
    }

    private static CompletableFuture<MarketResult> offer(ServerPlayer player, ConsignmentMenu menu,
                                                         ConsignmentSession session, String listingId) {
        if (unreadable(session.selectedBlob(listingId), player.registryAccess())) return failed("no_listing");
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
                                                        ConsignmentSession session, List<ItemStack> askIn, int price,
                                                        String noteIn) {
        if (menu.ownItem(ConsignmentMenu.SELL_SLOT).isEmpty()) return failed("no_items");
        List<ItemStack> ask = cleanAsk(askIn);
        if (ask == null) return failed("bad_ask");
        String note = cleanNote(noteIn);
        // The price is paid in the same slots as the asked stacks: both together must fit.
        if (price < 0 || price > EmeraldPrice.MAX
            || ask.size() + EmeraldPrice.stacks(price).size() > ConsignmentMenu.OFFER_SLOTS) return failed("bad_price");
        if (ask.isEmpty() && price == 0 && note == null) return failed("no_terms");
        // The fee follows the open-listing count in the quote; with none read yet the market isn't
        // answering, so don't guess a count the relay would refuse as fee_changed.
        if (!session.hasQuote()) return failed("unreachable");
        ItemStack stack = menu.takeOwn(ConsignmentMenu.SELL_SLOT);
        return MarketService.sell(player, stack, ask.isEmpty() ? null : ask, price, note, session.quotedOpen());
    }

    /** A listing's emerald price, sent in the LIST action's arg: 0 when blank, -1 when not a price. */
    static int parsePrice(String arg) {
        if (arg == null || arg.isBlank()) return 0;
        try {
            long p = Long.parseLong(arg.strip());
            return p >= 0 && p <= EmeraldPrice.MAX ? (int) p : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The typed note, without formatting codes, trimmed and capped; null when blank. */
    static String cleanNote(String note) {
        if (note == null) return null;
        String t = SellerText.plain(note).strip();
        if (t.isEmpty()) return null;
        return t.length() > MAX_NOTE ? t.substring(0, MAX_NOTE) : t;
    }

    /**
     * Parts of an asked stack that only carry text or other things a buyer can't be asked for: an ask
     * comes from the client as a whole stack, and its name would otherwise reach every buyer unscreened.
     */
    private static final List<DataComponentType<?>> ASK_DROPPED = List.of(
        DataComponents.CUSTOM_NAME, DataComponents.LORE, DataComponents.WRITTEN_BOOK_CONTENT,
        DataComponents.WRITABLE_BOOK_CONTENT, DataComponents.CONTAINER, DataComponents.BUNDLE_CONTENTS,
        DataComponents.ENTITY_DATA, DataComponents.BLOCK_ENTITY_DATA);

    /**
     * The ask as sent: 1 to {@link MarketService#MAX_STACKS} stacks, each 1 to a full stack, without
     * {@link #ASK_DROPPED} (what the item is, such as its enchantments or rolled stats, stays). Null when
     * any stack is untradable, operator-only or hacked, or there are too many.
     */
    static List<ItemStack> cleanAsk(List<ItemStack> ask) {
        if (ask == null) return null;
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : ask) {
            if (s == null || s.isEmpty()) continue;
            if (s.getCount() < 1 || s.getCount() > s.getMaxStackSize() || Untradable.holds(s)
                || MarketLotCheck.isOperatorOnly(s) || HackCheck.verdict(s).isPresent()) return null;
            ItemStack plain = s.copy();
            for (DataComponentType<?> type : ASK_DROPPED) reset(plain, type);
            out.add(plain);
        }
        return out.size() > MarketService.MAX_STACKS ? null : out;
    }

    /** {@code type} back to the item's own default (an empty shulker box keeps its empty contents), else gone. */
    private static <T> void reset(ItemStack stack, DataComponentType<T> type) {
        T def = stack.getItem().components().get(type);
        if (def == null) stack.remove(type);
        else stack.set(type, def);
    }

    /**
     * True when a listing's item, as last read, can't be read back in this world: it could never be
     * collected, so nothing is paid or offered for it. No blob yet (not read) leaves it to the market.
     */
    static boolean unreadable(@Nullable String blob, HolderLookup.Provider registries) {
        return blob != null && !blob.isEmpty() && MarketWire.decode(blob, registries).isEmpty();
    }

    private static CompletableFuture<MarketResult> failed(String code) {
        return CompletableFuture.completedFuture(MarketResult.failure(code));
    }
}
