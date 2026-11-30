package games.brennan.dungeontrain.client.consign;

import games.brennan.dungeontrain.market.MarketWire;
import games.brennan.dungeontrain.trader.consign.ConsignmentAction;
import games.brennan.dungeontrain.trader.consign.ConsignmentLayout;
import games.brennan.dungeontrain.trader.consign.ConsignmentPane;
import games.brennan.dungeontrain.trader.consign.ConsignmentView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Buy: the broker's ten listings on the left; on the right the selected one, its exact ask (Trade
 * pays it from the inventory) or the seller's barter book, and the offer slots (Offer hands them over).
 * A listing that closes while you look stays in the list, greyed and marked sold, until you pick another.
 */
final class BuyPane {

    private static final String KEY = ConsignmentScreen.KEY;
    private static final ItemStack BOOK_ICON = new ItemStack(Items.WRITABLE_BOOK);

    private final ConsignmentScreen screen;
    private final BookView book = new BookView();
    /** The seller card's height; the item name and the ask sit below it. */
    static final int SELLER_CARD_H = 24;
    @Nullable private String selectedId;
    /** Whether the inventory covers the selected ask, re-checked every few ticks, not every frame. */
    private boolean hasAsk;
    private int hasAskAge;

    BuyPane(ConsignmentScreen screen) {
        this.screen = screen;
    }

    void tick(ConsignmentView v) {
        ConsignmentView.Listing sel = selectedId == null ? null : v.anyListing(selectedId);
        if (++hasAskAge >= 5) {
            hasAskAge = 0;
            hasAsk = sel != null && !sel.isBarter() && hasAll(sel.ask());
        }
        if (sel != null && sel.sold() && screen.getMenu().pane() == ConsignmentPane.BUY_OFFER) {
            screen.setPane(ConsignmentPane.BUY_VIEW);
        }
        // Once your offer is in, the offer slots are done: back to the listing, which shows it waiting.
        ConsignmentView.Selected detail = v.selected();
        if (screen.getMenu().pane() == ConsignmentPane.BUY_OFFER && detail != null && detail.id().equals(selectedId)
            && !detail.myOffers().isEmpty()) {
            screen.setPane(ConsignmentPane.BUY_VIEW);
        }
    }

    /** Show this listing on the right (and tell the server, which reads its full item). */
    void select(String id) {
        screen.setPane(ConsignmentPane.BUY_VIEW);
        if (id.equals(selectedId)) return;
        selectedId = id;
        book.reset();
        hasAskAge = 5;
        hasAsk = false;
        screen.send(ConsignmentAction.SELECT, id);
    }

    /**
     * One of your own offers that hasn't been accepted, as a trade row in light purple: what you put
     * up, the arrow, and the item you want. Picking it shows that listing, with Withdraw.
     */
    void drawMyOfferRow(GuiGraphics g, Font font, ConsignmentView.Offer o, int rx, int ry, boolean hover) {
        ConsignUi.ownButton(g, rx, ry, ConsignUi.OwnRow.MY_OFFER, isSelected(o.listingId()), hover);
        Runnable pick = () -> select(o.listingId());
        int iy = ry + 2;
        if (!o.items().isEmpty()) screen.ui.item(g, font, rx + ConsignUi.ROW_COST_A, iy, o.items().get(0), null, pick);
        if (o.items().size() > 1) screen.ui.item(g, font, rx + ConsignUi.ROW_COST_B, iy, o.items().get(1), null, pick);
        ConsignUi.tradeArrow(g, rx, ry, o.listing() == null);
        if (o.listing() != null) screen.ui.item(g, font, rx + ConsignUi.ROW_RESULT, iy, o.listing().item(), null, pick);
        screen.ui.hot(rx, ry, ConsignmentLayout.LIST_W, ConsignmentLayout.ROW_H, pick,
            List.of(Component.translatable(KEY + "offer.waiting")));
    }

    /** Nothing of the trader's on show any more: a sold row left in the list goes with it. */
    void clear() {
        if (selectedId == null) return;
        selectedId = null;
        screen.send(ConsignmentAction.SELECT, "");
    }

    /** Whether the Buy row on show is gone from the list (the screen then picks another row). */
    boolean selectionGone(ConsignmentView v) {
        return selectedId == null || v.anyListing(selectedId) == null;
    }

    boolean isSelected(String id) {
        return screen.getMenu().pane().isBuy() && id.equals(selectedId);
    }

    void draw(GuiGraphics g, ConsignmentView v, int mx, int my) {
        int x = screen.left() + ConsignmentLayout.PANE_X;
        int y = screen.top() + ConsignmentLayout.PANE_Y;
        Font font = Minecraft.getInstance().font;
        ConsignmentView.Listing l = selectedId == null ? null : v.anyListing(selectedId);
        if (l == null) return;
        drawDetail(g, font, v, l, x, y, mx, my);
    }

    /**
     * One of the trader's listings as a vanilla villager trade row: what it costs (the first two asked
     * stacks, "+N" for more; a book for a barter), vanilla's trade arrow and the item. A listing that
     * sold while you looked keeps its row with the red out-of-stock arrow.
     */
    void drawRow(GuiGraphics g, Font font, ConsignmentView.Listing l, int rx, int ry, boolean hover) {
        ConsignUi.tradeButton(g, rx, ry, isSelected(l.id()), hover);
        Runnable pick = () -> select(l.id());
        int iy = ry + 2;
        if (l.isBarter()) {
            g.renderItem(BOOK_ICON, rx + ConsignUi.ROW_COST_A, iy);
            screen.ui.hot(rx + ConsignUi.ROW_COST_A, iy, 16, 16, pick, List.of(Component.translatable(KEY + "barter")));
        } else {
            screen.ui.item(g, font, rx + ConsignUi.ROW_COST_A, iy, l.ask().get(0), null, pick);
            if (l.ask().size() > 1) screen.ui.item(g, font, rx + ConsignUi.ROW_COST_B, iy, l.ask().get(1), null, pick);
            if (l.ask().size() > 2) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                g.drawString(font, "+" + (l.ask().size() - 2), rx + ConsignUi.ROW_COST_B + 17, iy, 0xFFFFFF55, true);
                g.pose().popPose();
            }
        }
        ConsignUi.tradeArrow(g, rx, ry, l.sold());
        screen.ui.item(g, font, rx + ConsignUi.ROW_RESULT, iy, l.item(), null, pick);
        if (l.sold()) screen.ui.hot(rx, ry, ConsignmentLayout.LIST_W, ConsignmentLayout.ROW_H, pick,
            List.of(Component.translatable(KEY + "sold")));
        screen.ui.hot(rx, ry, ConsignmentLayout.LIST_W, ConsignmentLayout.ROW_H, pick, List.of());
    }

    /** Vanilla's scroller beside the trade list. */
    void drawScrollbar(GuiGraphics g, int rows, int scroll) {
        ConsignUi.scroller(g, screen.left() + ConsignmentLayout.SCROLL_X, screen.top() + ConsignmentLayout.LIST_Y,
            ConsignmentLayout.LIST_ROWS * ConsignmentLayout.ROW_H, rows, ConsignmentLayout.LIST_ROWS, scroll);
    }

    private void drawDetail(GuiGraphics g, Font font, ConsignmentView v, ConsignmentView.Listing l, int x, int y,
                            int mx, int my) {
        ConsignmentView.Selected sel = v.selected() != null && v.selected().id().equals(l.id()) ? v.selected() : null;
        ItemStack full = sel == null ? null : screen.ui.decode(sel.blob());
        drawSellerCard(g, font, l.seller(), sel == null ? 0 : sel.offerCount(), x, y);
        String name = l.item() == null ? "" : l.item().name();
        g.drawString(font, ConsignUi.fit(font, name, ConsignmentLayout.PANE_W - 2), x, y + SELLER_CARD_H + 3, ConsignUi.TEXT, false);

        boolean sold = l.sold() || (sel != null && sel.sold());
        boolean offering = screen.getMenu().pane() == ConsignmentPane.BUY_OFFER;
        int bodyY = screen.top() + ConsignmentLayout.OFFER_Y;
        if (offering) {
            for (int i = 0; i < 8; i++) {
                ConsignUi.slot(g, screen.left() + ConsignmentLayout.gridX(ConsignmentLayout.OFFER_X, i),
                    screen.top() + ConsignmentLayout.gridY(ConsignmentLayout.OFFER_Y, i));
            }
        } else if (l.isBarter()) {
            book.draw(g, font, screen.ui, l.book() == null ? "" : l.book(), x, bodyY - 1, ConsignmentLayout.PANE_W - 2, 38,
                sold ? null : () -> screen.send(ConsignmentAction.REPORT, l.id()));
        } else {
            drawAsk(g, font, l, full, sold, x, bodyY);
        }

        List<ConsignmentView.Offer> mine = sel == null ? List.of() : sel.myOffers();
        int noteY = y + 63;
        if (sold) {
            g.drawString(font, Component.translatable(KEY + "sold_while_looking"), x, noteY, ConsignUi.TEXT_RED, false);
        }
        drawButtons(g, font, l, mine, sold, offering, mx, my);
    }

    private void drawButtons(GuiGraphics g, Font font, ConsignmentView.Listing l, List<ConsignmentView.Offer> mine,
                             boolean sold, boolean offering, int mx, int my) {
        int bx = screen.left() + ConsignmentLayout.PANE_X;
        int by = screen.top() + ConsignmentLayout.BUTTON_Y;
        if (offering) {
            bx += screen.ui.button(g, font, bx, by, Component.translatable(KEY + "offer.leave"), !sold, mx, my,
                () -> screen.send(ConsignmentAction.OFFER, l.id()), List.of()) + 4;
            screen.ui.button(g, font, bx, by, Component.translatable(KEY + "back"), true, mx, my,
                () -> screen.setPane(ConsignmentPane.BUY_VIEW), List.of());
            return;
        }
        if (!l.isBarter()) {
            boolean has = hasAsk;
            List<Component> tip = has || sold ? List.of() : List.of(Component.translatable(KEY + "trade.missing"));
            bx += screen.ui.button(g, font, bx, by, Component.translatable(KEY + "trade"), has && !sold, mx, my,
                () -> screen.send(ConsignmentAction.TRADE, l.id()), tip) + 4;
        }
        if (!mine.isEmpty()) {
            String offerId = mine.get(0).id();
            screen.ui.button(g, font, bx, by, Component.translatable(KEY + "offer.withdraw"), true, mx, my,
                () -> screen.send(ConsignmentAction.WITHDRAW, offerId), List.of());
        } else {
            screen.ui.button(g, font, bx, by, Component.translatable(KEY + "offer"), !sold, mx, my,
                () -> screen.setPane(ConsignmentPane.BUY_OFFER), List.of(Component.translatable(KEY + "offer.tooltip")));
        }
    }

    /**
     * The exact ask as vanilla's trade screen lays out a trade: two 18px cost slots 8px apart, the big
     * arrow, and the 26px result slot, at vanilla's spacing. An ask of more than two stacks puts the
     * costs in a 4-wide grid (as {@code MerchantScreenExtraCostsMixin} does) and the arrow and result
     * follow it.
     */
    private void drawAsk(GuiGraphics g, Font font, ConsignmentView.Listing l, @Nullable ItemStack full, boolean sold,
                         int x, int itemY) {
        int costX = x + 1;
        int afterCosts;
        if (l.ask().size() <= 2) {
            for (int i = 0; i < l.ask().size(); i++) {
                int ix = costX + i * ConsignUi.VANILLA_COST_GAP;
                ConsignUi.slot(g, ix, itemY);
                screen.ui.item(g, font, ix, itemY, l.ask().get(i), null, null);
            }
            afterCosts = costX - 1 + ConsignUi.VANILLA_ARROW_X;
        } else {
            for (int i = 0; i < l.ask().size(); i++) {
                int ix = costX + (i % 4) * 18;
                int iy = itemY + (i / 4) * 18;
                ConsignUi.slot(g, ix, iy);
                screen.ui.item(g, font, ix, iy, l.ask().get(i), null, null);
            }
            afterCosts = costX - 1 + 4 * 18 + 8;
        }
        ConsignUi.bigTradeArrow(g, afterCosts, itemY - 4, sold);
        int resultX = afterCosts + ConsignUi.VANILLA_RESULT_X - ConsignUi.VANILLA_ARROW_X;
        ConsignUi.resultSlot(g, resultX, itemY - 4);
        screen.ui.item(g, font, resultX + 5, itemY, l.item(), full, null);
    }

    /**
     * Who you'd be trading with: a bevelled card with the seller's skin face, their name and how many
     * offers already wait on the listing.
     */
    private void drawSellerCard(GuiGraphics g, Font font, String seller, int offers, int x, int y) {
        int w = ConsignmentLayout.PANE_W - 2;
        ConsignUi.bevel(g, x, y, w, SELLER_CARD_H, 0xFFB4B4B4);
        PlayerFaceRenderer.draw(g, PlayerFaces.skin(seller), x + 5, y + 4, 16);
        int tx = x + 27;
        int tw = w - 32;
        if (offers > 0) {
            Component count = Component.translatable(offers == 1 ? KEY + "offers.one" : KEY + "offers.many", offers);
            g.drawString(font, ConsignUi.fit(font, seller, tw), tx, y + 4, ConsignUi.TEXT, false);
            g.drawString(font, ConsignUi.fit(font, count.getString(), tw), tx, y + 13, ConsignUi.TEXT_DIM, false);
        } else {
            g.drawString(font, ConsignUi.fit(font, seller, tw), tx, y + 8, ConsignUi.TEXT, false);
        }
    }

    /** Whether the inventory holds every asked stack (same item, same components, enough of it). */
    private static boolean hasAll(List<ConsignmentView.Item> ask) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return false;
        Map<String, Integer> need = new HashMap<>();
        for (ConsignmentView.Item a : ask) need.merge(a.id() + "#" + a.hash(), a.count(), Integer::sum);
        Inventory inv = mc.player.getInventory();
        Map<String, Integer> have = new HashMap<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            String key = BuiltInRegistries.ITEM.getKey(s.getItem()) + "#" + MarketWire.componentHash(s, mc.level.registryAccess());
            if (need.containsKey(key)) have.merge(key, s.getCount(), Integer::sum);
        }
        for (var e : need.entrySet()) if (have.getOrDefault(e.getKey(), 0) < e.getValue()) return false;
        return true;
    }

}
