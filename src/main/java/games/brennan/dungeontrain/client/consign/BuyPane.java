package games.brennan.dungeontrain.client.consign;

import games.brennan.dungeontrain.market.MarketWire;
import games.brennan.dungeontrain.trader.consign.ConsignmentAction;
import games.brennan.dungeontrain.trader.consign.ConsignmentLayout;
import games.brennan.dungeontrain.trader.consign.ConsignmentMenu;
import games.brennan.dungeontrain.trader.consign.ConsignmentPane;
import games.brennan.dungeontrain.trader.consign.PaymentCheck;
import games.brennan.dungeontrain.trader.consign.ConsignmentView;
import games.brennan.dungeontrain.trader.consign.EmeraldPrice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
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
    static final int SELLER_CARD_H = ConsignmentLayout.CARD_H;
    @Nullable private String selectedId;

    BuyPane(ConsignmentScreen screen) {
        this.screen = screen;
    }

    void tick(ConsignmentView v) {
        ConsignmentView.Listing sel = selectedId == null ? null : v.anyListing(selectedId);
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
            // The emerald price (blocks, then loose emeralds) comes first, then the asked items.
            List<ConsignmentView.Item> cost = new java.util.ArrayList<>(priceItems(l.price()));
            cost.addAll(l.ask());
            screen.ui.item(g, font, rx + ConsignUi.ROW_COST_A, iy, cost.get(0), null, pick);
            if (cost.size() > 1) screen.ui.item(g, font, rx + ConsignUi.ROW_COST_B, iy, cost.get(1), null, pick);
            if (cost.size() > 2) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                g.drawString(font, "+" + (cost.size() - 2), rx + ConsignUi.ROW_COST_B + 17, iy, 0xFFFFFF55, true);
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

    // ---- the payment pane ------------------------------------------------------------------------

    /** Where this frame put the payment slots' items (screen coordinates); set by {@link #drawDetail}. */
    private int payX;
    private int payY;
    private int lastFlashSeq;
    private long flashUntil;
    private int[] flashes = new int[0];
    private long lastShiftClick;
    private int lastShiftSlot = -1;
    static final long FLASH_MS = 600;
    static final long DOUBLE_CLICK_MS = 300;

    /**
     * One pane for every listing: the seller card, the item's name, the seller's note (barter only; it
     * pushes the rest down), then 8 payment slots with the ask ghosted in, vanilla's arrow and result
     * slot, and one button whose label follows what the slots hold: Trade, Offer or Overpay.
     */
    private void drawDetail(GuiGraphics g, Font font, ConsignmentView v, ConsignmentView.Listing l, int x, int y,
                            int mx, int my) {
        ConsignmentView.Selected sel = v.selected() != null && v.selected().id().equals(l.id()) ? v.selected() : null;
        ItemStack full = sel == null ? null : screen.ui.decode(sel.blob());
        boolean sold = l.sold() || (sel != null && sel.sold());
        // The card sits at the top, level with the list; the item itself is in the result slot.
        int cardY = screen.top() + ConsignmentLayout.LIST_Y;
        drawSellerCard(g, font, l.seller(), sel == null ? 0 : sel.offerCount(), sold, x, cardY);
        int itemY = cardY + SELLER_CARD_H + 8;
        if (l.book() != null && !l.book().isBlank()) {
            int noteY = cardY + SELLER_CARD_H + 2;
            int w = ConsignmentLayout.PANE_W - 2;
            book.draw(g, font, screen.ui, l.book(), x, noteY, w,
                sold ? null : () -> screen.openReport(l.id()));
            // The result slot's frame starts 4 above the items: 2 clear of the note.
            itemY = noteY + BookView.heightFor(font, l.book(), w) + 6;
        }
        List<ConsignmentView.Offer> mine = myOffersOn(v, sel, l.id());
        if (mine.isEmpty()) {
            placePaymentSlots(x + 1, itemY);
            drawPaymentSlots(g, font, v, l.ask(), x + 1, itemY);
            if (l.price() > 0) drawPrice(g, font, l.price(), x + 1, itemY + 2 * 18 + 2);
        } else {
            // Your offer waits: the slots show what you put up, and take nothing new.
            hidePaymentSlots();
            drawOfferedItems(g, font, mine.get(0), x + 1, itemY);
        }

        int arrowX = x + 4 * 18 + 8;
        ConsignUi.bigTradeArrow(g, arrowX, itemY - 4, sold);
        int resultX = arrowX + ConsignUi.VANILLA_RESULT_X - ConsignUi.VANILLA_ARROW_X;
        ConsignUi.resultSlot(g, resultX, itemY - 4);
        screen.ui.item(g, font, resultX + 5, itemY, l.item(), full, null);

        // Centred under the result slot, as the result of the payment.
        drawButton(g, font, l, mine, sold, resultX + 13, itemY + 24, mx, my);
    }

    /** The emerald price as display rows: blocks (one row, however many) then the loose emeralds. */
    static List<ConsignmentView.Item> priceItems(int price) {
        if (price <= 0) return List.of();
        List<ConsignmentView.Item> out = new java.util.ArrayList<>();
        int blocks = EmeraldPrice.blocksShown(price);
        int loose = EmeraldPrice.looseShown(price);
        if (blocks > 0) out.add(new ConsignmentView.Item("minecraft:emerald_block", blocks, "", "", "", 0));
        if (loose > 0) out.add(new ConsignmentView.Item("minecraft:emerald", loose, "", "", "", 0));
        return out;
    }

    /**
     * Under the payment slots: the emerald price, which Trade takes from your inventory (emeralds and
     * blocks alike, with change), so it never goes in the slots.
     */
    private void drawPrice(GuiGraphics g, Font font, int price, int x, int y) {
        List<ConsignmentView.Item> items = priceItems(price);
        for (int i = 0; i < items.size(); i++) {
            ItemStack s = ConsignUi.stackOf(items.get(i));
            g.renderItem(s, x + i * 18, y);
            g.renderItemDecorations(font, s, x + i * 18, y);
        }
        int tx = x + items.size() * 18 + 2;
        Component total = Component.translatable(KEY + (price == 1 ? "price.total.one" : "price.total"), price);
        g.drawString(font, ConsignUi.fit(font, total.getString(), ConsignmentLayout.PANE_W - (tx - x) - 4), tx, y + 4,
            ConsignUi.TEXT, false);
        screen.ui.hot(x, y, ConsignmentLayout.PANE_W - 4, 16, null, List.of(total,
            Component.translatable(KEY + "price.buy_hint").withColor(0xFFA0A0A0)));
    }

    /** Emeralds your inventory holds, counting each emerald block as 9. */
    private static long emeraldsHeld() {
        var p = Minecraft.getInstance().player;
        return p == null ? 0 : EmeraldPrice.valueOf(p.getInventory().items);
    }

    /** Your pending offers on {@code listingId}: from the selected listing once read, else your offer rows. */
    private static List<ConsignmentView.Offer> myOffersOn(ConsignmentView v, ConsignmentView.Selected sel, String listingId) {
        if (sel != null && !sel.myOffers().isEmpty()) return sel.myOffers();
        return v.myOffers().stream().filter(o -> listingId.equals(o.listingId())).toList();
    }

    /** Moves the payment slots out of reach while your own offer is shown in their place. */
    private void hidePaymentSlots() {
        var menu = screen.getMenu();
        // Nothing goes into them while they're hidden: a shift-click would send an item out of sight.
        menu.setClientPaymentLocked(true);
        for (int i = 0; i < ConsignmentMenu.OFFER_SLOTS; i++) {
            var acc = (games.brennan.dungeontrain.mixin.client.SlotPositionAccessor) menu.slots.get(ConsignmentMenu.OFFER_FIRST + i);
            acc.dungeontrain$setX(-10000);
            acc.dungeontrain$setY(-10000);
        }
    }

    /**
     * The slot frames holding the items of your waiting offer, as they went in. Taking any one of them out
     * withdraws the whole offer: every item goes back (straight into the inventory when there is room).
     */
    private void drawOfferedItems(GuiGraphics g, Font font, ConsignmentView.Offer offer, int itemX, int itemY) {
        List<ConsignmentView.Item> items = offer.items();
        Runnable withdraw = () -> screen.send(ConsignmentAction.WITHDRAW, offer.id());
        for (int i = 0; i < ConsignmentMenu.OFFER_SLOTS; i++) {
            int ix = itemX + (i % 4) * 18;
            int iy = itemY + (i / 4) * 18;
            ConsignUi.slot(g, ix, iy);
            if (i < items.size()) screen.ui.item(g, font, ix, iy, items.get(i), null, withdraw);
        }
    }

    /** Moves the menu's 8 payment slots (client side) to where this listing's pane puts them. */
    private void placePaymentSlots(int itemX, int itemY) {
        payX = itemX;
        payY = itemY;
        var menu = screen.getMenu();
        menu.setClientPaymentLocked(false);
        for (int i = 0; i < ConsignmentMenu.OFFER_SLOTS; i++) {
            var acc = (games.brennan.dungeontrain.mixin.client.SlotPositionAccessor) menu.slots.get(ConsignmentMenu.OFFER_FIRST + i);
            acc.dungeontrain$setX(itemX - screen.left() + (i % 4) * 18);
            acc.dungeontrain$setY(itemY - screen.top() + (i / 4) * 18);
        }
    }

    /** Slot frames, the ask as ghosts in the empty asked slots, and the last ghost fill's flashes. */
    private void drawPaymentSlots(GuiGraphics g, Font font, ConsignmentView v, List<ConsignmentView.Item> ask, int itemX, int itemY) {
        if (v.flashSeq() != lastFlashSeq) {
            lastFlashSeq = v.flashSeq();
            flashes = v.flash().clone();
            flashUntil = net.minecraft.Util.getMillis() + FLASH_MS;
        }
        boolean flashing = net.minecraft.Util.getMillis() < flashUntil;
        for (int i = 0; i < ConsignmentMenu.OFFER_SLOTS; i++) {
            int ix = itemX + (i % 4) * 18;
            int iy = itemY + (i / 4) * 18;
            ConsignUi.slot(g, ix, iy);
            int f = flashing && i < flashes.length ? flashes[i] : 0;
            if (f != 0) g.fill(ix, iy, ix + 16, iy + 16, f == ConsignmentMenu.FLASH_SHORT ? 0xFFD88A2A : 0xFFB03030);
            if (i < ask.size() && screen.getMenu().ownItem(ConsignmentMenu.OFFER_FIRST + i).isEmpty()) {
                ItemStack ghost = ConsignUi.stackOf(ask.get(i));
                g.renderItem(ghost, ix, iy);
                g.renderItemDecorations(font, ghost, ix, iy);
                g.pose().pushPose();
                g.pose().translate(0, 0, 250);
                g.fill(ix, iy, ix + 16, iy + 16, 0x998B8B8B);
                g.pose().popPose();
                screen.ui.hot(ix, iy, 16, 16, null, List.of(Component.literal(ask.get(i).name()),
                    Component.translatable(KEY + "ghost.tooltip").withColor(0xFFA0A0A0)));
            }
        }
    }

    /** Trade, Offer or Overpay, from what the slots hold; Withdraw when your own offer already waits. */
    private void drawButton(GuiGraphics g, Font font, ConsignmentView.Listing l, List<ConsignmentView.Offer> mine,
                            boolean sold, int centerX, int by, int mx, int my) {
        long held = emeraldsHeld();
        PaymentCheck.Result r = mine.isEmpty()
            ? PaymentCheck.classify(askStacks(l.ask()), slotStacks(), l.price(), held) : null;
        Component label = !mine.isEmpty() ? Component.translatable(KEY + "offer.withdraw")
            : switch (r) {
                case EXACT, NEED_EMERALDS -> Component.translatable(KEY + "trade");
                case OVER -> Component.translatable(KEY + "trade.overpay");
                default -> Component.translatable(KEY + "offer");
            };
        int bx = centerX - Math.max(28, font.width(label) + 10) / 2;
        if (!mine.isEmpty()) {
            String offerId = mine.get(0).id();
            screen.ui.button(g, font, bx, by, Component.translatable(KEY + "offer.withdraw"), true, mx, my,
                () -> screen.send(ConsignmentAction.WITHDRAW, offerId), List.of());
            return;
        }
        switch (r) {
            case NEED_EMERALDS -> screen.ui.button(g, font, bx, by, Component.translatable(KEY + "trade"), false, mx, my,
                () -> {}, List.of(l.price() - held <= 1 ? Component.translatable(KEY + "price.short.one")
                    : Component.translatable(KEY + "price.short", l.price() - held)));
            case EXACT -> screen.ui.button(g, font, bx, by, Component.translatable(KEY + "trade"), !sold, mx, my,
                () -> screen.send(ConsignmentAction.TRADE, l.id()), List.of());
            case OVER -> screen.ui.button(g, font, bx, by, Component.translatable(KEY + "trade.overpay"),
                !sold && ConsignUi.OVERPAY_LIVE, mx, my, () -> screen.send(ConsignmentAction.TRADE, l.id()),
                List.of(Component.translatable(KEY + "trade.overpay.tooltip")));
            default -> screen.ui.button(g, font, bx, by, Component.translatable(KEY + "offer"),
                !sold && r != PaymentCheck.Result.EMPTY, mx, my, () -> screen.send(ConsignmentAction.OFFER, l.id()),
                List.of(Component.translatable(KEY + "offer.tooltip")));
        }
    }

    private static List<PaymentCheck.Stack> askStacks(List<ConsignmentView.Item> ask) {
        return ask.stream().map(a -> new PaymentCheck.Stack(a.id(), a.hash(), a.count())).toList();
    }

    /** Each payment slot's stack as last hashed, and its hash: hashing serialises the stack, so only on change. */
    private final ItemStack[] hashedStacks = new ItemStack[ConsignmentMenu.OFFER_SLOTS];
    private final PaymentCheck.Stack[] hashedRows = new PaymentCheck.Stack[ConsignmentMenu.OFFER_SLOTS];

    private List<PaymentCheck.Stack> slotStacks() {
        Minecraft mc = Minecraft.getInstance();
        List<PaymentCheck.Stack> out = new java.util.ArrayList<>();
        if (mc.level == null) return out;
        for (int i = 0; i < ConsignmentMenu.OFFER_SLOTS; i++) {
            ItemStack st = screen.getMenu().ownItem(ConsignmentMenu.OFFER_FIRST + i);
            if (st.isEmpty()) continue;
            if (hashedStacks[i] == null || !ItemStack.matches(hashedStacks[i], st)) {
                hashedStacks[i] = st.copy();
                hashedRows[i] = new PaymentCheck.Stack(BuiltInRegistries.ITEM.getKey(st.getItem()).toString(),
                    MarketWire.componentHash(st, mc.level.registryAccess()), st.getCount());
            }
            out.add(hashedRows[i]);
        }
        return out;
    }

    /**
     * A click on a ghost (an empty payment slot the ask names), with nothing on the cursor: shift fills
     * it from the inventory (shift double-click fills all of them), a plain click picks the item up.
     * The server answers with a flash when the inventory is short. Anything else is an ordinary slot click.
     */
    boolean ghostClick(ConsignmentView v, double mx, double my, int button) {
        if (button != 0 || !screen.getMenu().pane().isBuy() || selectedId == null) return false;
        ConsignmentView.Listing l = v.anyListing(selectedId);
        if (l == null || l.ask().isEmpty() || l.sold() || !screen.getMenu().getCarried().isEmpty()) return false;
        if (!myOffersOn(v, null, l.id()).isEmpty()) return false;
        for (int i = 0; i < Math.min(l.ask().size(), ConsignmentMenu.OFFER_SLOTS); i++) {
            int ix = payX + (i % 4) * 18;
            int iy = payY + (i / 4) * 18;
            if (mx < ix - 1 || mx >= ix + 17 || my < iy - 1 || my >= iy + 17) continue;
            if (!screen.getMenu().ownItem(ConsignmentMenu.OFFER_FIRST + i).isEmpty()) return false;
            if (net.minecraft.client.gui.screens.Screen.hasShiftDown()) {
                long now = net.minecraft.Util.getMillis();
                boolean twice = lastShiftSlot == i && now - lastShiftClick < DOUBLE_CLICK_MS;
                lastShiftClick = now;
                lastShiftSlot = i;
                screen.send(twice ? ConsignmentAction.FILL_ALL : ConsignmentAction.FILL, String.valueOf(i));
            } else {
                screen.send(ConsignmentAction.PICK, String.valueOf(i));
            }
            return true;
        }
        return false;
    }

    /**
     * Who you'd be trading with: a bevelled card with the seller's skin face, their name and how many
     * offers already wait on the listing.
     */
    static void drawSellerCard(GuiGraphics g, Font font, String seller, int offers, boolean sold, int x, int y) {
        int w = ConsignmentLayout.PANE_W - 2;
        ConsignUi.bevel(g, x, y, w, SELLER_CARD_H, 0xFFB4B4B4);
        PlayerFaceRenderer.draw(g, PlayerFaces.skin(seller), x + 5, y + 4, 16);
        int tx = x + 27;
        int tw = w - 32;
        if (sold) {
            g.drawString(font, ConsignUi.fit(font, seller, tw), tx, y + 4, ConsignUi.TEXT, false);
            g.drawString(font, ConsignUi.fit(font, Component.translatable(KEY + "sold_while_looking").getString(), tw),
                tx, y + 13, ConsignUi.TEXT_RED, false);
        } else if (offers > 0) {
            Component count = Component.translatable(offers == 1 ? KEY + "offers.one" : KEY + "offers.many", offers);
            g.drawString(font, ConsignUi.fit(font, seller, tw), tx, y + 4, ConsignUi.TEXT, false);
            g.drawString(font, ConsignUi.fit(font, count.getString(), tw), tx, y + 13, ConsignUi.TEXT_DIM, false);
        } else {
            g.drawString(font, ConsignUi.fit(font, seller, tw), tx, y + 8, ConsignUi.TEXT, false);
        }
    }


}
