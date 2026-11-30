package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.market.MarketResult;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.market.MarketWire;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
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

    public static void handle(ServerPlayer player, int containerId, ConsignmentAction action, String arg,
                              List<ItemStack> ask) {
        if (!(player.containerMenu instanceof ConsignmentMenu menu) || menu.containerId != containerId) return;
        ConsignmentSession session = menu.session();
        if (session == null) return;
        if (action == ConsignmentAction.SELECT) {
            session.select(arg);
            return;
        }
        CompletableFuture<MarketResult> call = switch (action) {
            case TRADE -> trade(player, session, arg);
            case OFFER -> offer(player, menu, arg);
            case WITHDRAW -> MarketService.withdrawOffer(player, arg);
            case REPORT -> MarketService.report(player, arg);
            case LIST -> list(player, menu, session, ask);
            case CANCEL -> MarketService.cancel(player, arg);
            case ACCEPT -> MarketService.accept(player, arg);
            case REJECT -> MarketService.reject(player, arg);
            case COLLECT -> MarketService.collect(player, arg.isEmpty() ? List.of() : List.of(arg));
            case SELECT -> CompletableFuture.completedFuture(MarketResult.success(null));
        };
        call.whenComplete((r, err) -> {
            if (err != null) LOGGER.warn("[DungeonTrain] Broker: {} failed for {}", action, player.getGameProfile().getName(), err);
            boolean ok = err == null && r != null && r.ok();
            // Your own purchase isn't "sold while you were looking": let the row go.
            if (ok && action == ConsignmentAction.TRADE) session.select("");
            String key = ok ? ConsignmentMessages.doneKey(action)
                : ConsignmentMessages.errorKey(err != null || r == null ? "unreachable" : r.error());
            session.report(key, ok);
        });
    }

    // ---- Buy -------------------------------------------------------------------------------------

    private static CompletableFuture<MarketResult> trade(ServerPlayer player, ConsignmentSession session, String listingId) {
        JsonObject row = session.pickRow(listingId);
        if (row == null) return failed("listing_closed");
        List<JsonObject> ask = new ArrayList<>();
        for (JsonElement e : ConsignmentView.arr(row, "ask")) if (e.isJsonObject()) ask.add(e.getAsJsonObject());
        if (ask.isEmpty()) return failed("no_terms");
        List<ItemStack> payment = takePayment(player, ask);
        if (payment == null) return failed("missing_items");
        return MarketService.buy(player, listingId, payment);
    }

    /**
     * Takes exactly the asked stacks out of the inventory (same item, same components hash, enough of
     * it), or nothing at all and null when something is short.
     */
    static List<ItemStack> takePayment(ServerPlayer player, List<JsonObject> ask) {
        Inventory inv = player.getInventory();
        List<int[]> plan = new ArrayList<>();
        int[] reserved = new int[inv.getContainerSize()];
        for (JsonObject want : ask) {
            String id = ConsignmentView.str(want, "id");
            String hash = ConsignmentView.str(want, "hash");
            int need = Math.max(1, ConsignmentView.num(want, "count"));
            for (int slot = 0; slot < inv.getContainerSize() && need > 0; slot++) {
                ItemStack s = inv.getItem(slot);
                if (s.isEmpty() || !BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals(id)) continue;
                if (!MarketWire.componentHash(s, player.registryAccess()).equals(hash)) continue;
                int take = Math.min(need, s.getCount() - reserved[slot]);
                if (take <= 0) continue;
                reserved[slot] += take;
                plan.add(new int[] {slot, take});
                need -= take;
            }
            if (need > 0) return null;
        }
        List<ItemStack> out = new ArrayList<>();
        for (int[] p : plan) out.add(inv.removeItem(p[0], p[1]));
        player.containerMenu.broadcastChanges();
        return out;
    }

    private static CompletableFuture<MarketResult> offer(ServerPlayer player, ConsignmentMenu menu, String listingId) {
        List<ItemStack> items = menu.takeOfferItems();
        if (items.isEmpty()) return failed("no_items");
        return MarketService.offer(player, listingId, items);
    }

    // ---- Sell ------------------------------------------------------------------------------------

    private static CompletableFuture<MarketResult> list(ServerPlayer player, ConsignmentMenu menu,
                                                        ConsignmentSession session, List<ItemStack> askIn) {
        if (menu.ownItem(ConsignmentMenu.SELL_SLOT).isEmpty()) return failed("no_items");
        boolean barter = menu.pane() == ConsignmentPane.SELL_NEW_BARTER;
        String book = barter ? ConsignmentBooks.text(menu.ownItem(ConsignmentMenu.BOOK_SLOT)) : null;
        List<ItemStack> ask = barter ? List.of() : cleanAsk(askIn);
        if (barter ? book == null || book.isBlank() : ask == null || ask.isEmpty()) return failed("no_terms");
        ItemStack stack = menu.takeOwn(ConsignmentMenu.SELL_SLOT);
        return MarketService.sell(player, stack, barter ? null : ask, book, session.quotedOpen());
    }

    /** The ask as sent: 1 to {@link MarketService#MAX_STACKS} stacks, each 1 to a full stack. Else null. */
    static List<ItemStack> cleanAsk(List<ItemStack> ask) {
        if (ask == null) return null;
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : ask) {
            if (s == null || s.isEmpty()) continue;
            if (s.getCount() < 1 || s.getCount() > s.getMaxStackSize()) return null;
            out.add(s.copy());
        }
        return out.size() > MarketService.MAX_STACKS ? null : out;
    }

    private static CompletableFuture<MarketResult> failed(String code) {
        return CompletableFuture.completedFuture(MarketResult.failure(code));
    }
}
