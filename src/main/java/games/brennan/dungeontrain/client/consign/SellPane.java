package games.brennan.dungeontrain.client.consign;

import games.brennan.dungeontrain.client.PlayerFaces;
import games.brennan.dungeontrain.trader.consign.ConsignmentAction;
import games.brennan.dungeontrain.trader.consign.ConsignmentLayout;
import games.brennan.dungeontrain.trader.consign.ConsignmentMenu;
import games.brennan.dungeontrain.trader.consign.ConsignmentPane;
import games.brennan.dungeontrain.trader.consign.ConsignmentView;
import games.brennan.dungeontrain.trader.consign.EmeraldPrice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Sell: your listings on the left (each with its offer count) and a "New" row; on the right either
 * one listing's offers, to accept or reject, or the new-listing form: the sell slot, an exact ask typed
 * into ghost slots (nothing is taken), a typed note, and the broker's cut.
 * Emeralds or emerald blocks put in an ask slot become the listing's emerald price instead
 * ({@link EmeraldPrice}): one number, shown in the free ask slots as real stacks (emeralds up to a
 * stack, blocks and the loose emeralds past it), which the buyer pays in the payment slots.
 * Offers that arrived after the window opened wait for the next visit and have no buttons.
 */
final class SellPane {

    private static final String KEY = ConsignmentScreen.KEY;
    private static final int OFFER_ROW_H = 19;
    private static final int OFFER_ROWS = 3;
    private static final ItemStack EMERALD = new ItemStack(Items.EMERALD);

    private final ConsignmentScreen screen;
    private final ItemStack[] ghosts = new ItemStack[ConsignmentMenu.OFFER_SLOTS];
    /** Which ghosts show the emerald price (its stacks), not an asked item. */
    private final boolean[] priceGhost = new boolean[ConsignmentMenu.OFFER_SLOTS];
    /** The emerald price, 0 for none; its stacks are drawn from {@link #priceSlot} on. */
    private int price;
    private int priceSlot = -1;
    @Nullable private String selectedId;
    /** The offer on the listing on show that is open in detail, or null for the list of offers. */
    @Nullable private String selectedOfferId;
    /** Which page of the listing's offers is on show, from 0; {@link #OFFER_ROWS} offers a page. */
    private int offerPage;

    SellPane(ConsignmentScreen screen) {
        this.screen = screen;
        java.util.Arrays.fill(ghosts, ItemStack.EMPTY);
    }

    /** The note or the item book's search has the keyboard (the inventory key must not close the window). */
    boolean isTyping() {
        return screen.getMenu().pane().isNewListing() && (note.focused() || book.isOpen());
    }

    /** The first of your listings with offers to decide this visit, or null. */
    ConsignmentView.Listing firstUndecided(ConsignmentView v) {
        for (ConsignmentView.Listing l : v.mine()) {
            if (l.offers().stream().anyMatch(o -> v.shown().contains(o.id()))) return l;
        }
        return null;
    }

    /** Whether the listing on show is gone (taken back or sold); the screen then picks another row. */
    boolean selectionGone(ConsignmentView v) {
        return screen.getMenu().pane() == ConsignmentPane.SELL_LISTING
            && (selectedId == null || v.mineListing(selectedId) == null);
    }

    void draw(GuiGraphics g, ConsignmentView v, int mx, int my) {
        Font font = Minecraft.getInstance().font;
        int x = screen.left() + ConsignmentLayout.PANE_X;
        int y = screen.top() + ConsignmentLayout.PANE_Y;
        ConsignmentView.Listing l = selectedId == null ? null : v.mineListing(selectedId);
        if (screen.getMenu().pane() == ConsignmentPane.SELL_LISTING && l != null) {
            ConsignmentView.Offer open = openOffer(l);
            if (open != null && screen.preview.isOpen()) {
                screen.preview.draw(g, font, screen.ui, x, screen.top() + ConsignmentLayout.LIST_Y, mx, my);
            } else if (open != null) {
                drawOfferDetail(g, font, v, l, open, x, mx, my);
            } else {
                drawListing(g, font, v, l, x, y, mx, my);
            }
        } else {
            drawNew(g, font, v, x, y, mx, my);
        }
    }

    /** One of your listings: the item and how many offers wait on it; blue while any are yours to decide this visit, else grey. */
    void drawMineRow(GuiGraphics g, Font font, ConsignmentView v, ConsignmentView.Listing l, int rx, int ry, boolean hover) {
        int w = ConsignmentLayout.LIST_W;
        boolean on = screen.getMenu().pane() == ConsignmentPane.SELL_LISTING && l.id().equals(selectedId);
        boolean toDecide = l.offers().stream().anyMatch(o -> v.shown().contains(o.id()));
        ConsignUi.ownButton(g, rx, ry, toDecide ? ConsignUi.OwnRow.WITH_OFFERS : ConsignUi.OwnRow.NO_OFFERS, on, hover);
        Runnable pick = () -> pickListing(l.id());
        screen.ui.item(g, font, rx + ConsignUi.ROW_COST_A, ry + 2, l.item(), null, pick);
        int n = l.offers().size();
        Component count = n == 0 ? Component.translatable(KEY + "offers.none")
            : Component.translatable(n == 1 ? KEY + "offers.one" : KEY + "offers.many", n);
        g.drawString(font, ConsignUi.fit(font, count.getString(), w - 32), rx + 26, ry + 6,
            n == 0 ? 0xFFA0A0A0 : 0xFFFFFFFF, true);
        screen.ui.hot(rx, ry, w, ConsignmentLayout.ROW_H, pick, List.of());
    }

    /** The row that opens the new-listing form. */
    void drawNewRow(GuiGraphics g, Font font, int rx, int ry, boolean hover) {
        ConsignUi.ownButton(g, rx, ry, ConsignUi.OwnRow.NEW, screen.getMenu().pane().isNewListing(), hover);
        g.drawString(font, "+", rx + ConsignUi.ROW_COST_A + 5, ry + 6, 0xFFFFFFFF, true);
        g.drawString(font, Component.translatable(KEY + "new"), rx + 26, ry + 6, 0xFFFFFFFF, true);
        screen.ui.hot(rx, ry, ConsignmentLayout.LIST_W, ConsignmentLayout.ROW_H, this::pickNew, List.of());
    }

    void pickListing(String id) {
        screen.buy.clear();
        closeOffer();
        selectedId = id;
        offerPage = 0;
        screen.setPane(ConsignmentPane.SELL_LISTING);
    }

    void pickNew() {
        screen.buy.clear();
        closeOffer();
        selectedId = null;
        if (!screen.getMenu().pane().isNewListing()) screen.setPane(ConsignmentPane.SELL_NEW_ASK);
    }

    // ---- one listing's offers ----------------------------------------------------------------

    private void drawListing(GuiGraphics g, Font font, ConsignmentView v, ConsignmentView.Listing l, int x, int y,
                             int mx, int my) {
        String name = ConsignUi.nameOf(l.item()).getString();
        g.drawString(font, ConsignUi.fit(font, name, ConsignmentLayout.PANE_W - 2), x, y + 2, ConsignUi.TEXT, false);
        List<ConsignmentView.Offer> offers = l.offers();
        if (offers.isEmpty()) {
            g.drawString(font, Component.translatable(KEY + "offers.none_yet"), x, y + 18, ConsignUi.TEXT_DIM, false);
        }
        offerPage = OfferPages.clamp(offerPage, offers.size(), OFFER_ROWS);
        int first = offerPage * OFFER_ROWS;
        for (int i = 0; i < OFFER_ROWS && first + i < offers.size(); i++) {
            drawOffer(g, font, v, offers.get(first + i), x, y + 13 + i * OFFER_ROW_H);
        }
        if (offers.size() > OFFER_ROWS) drawPager(g, font, offers.size(), x);
        screen.ui.button(g, font, x, screen.top() + ConsignmentLayout.BUTTON_Y, Component.translatable(KEY + "take_back"),
            true, mx, my, () -> screen.send(ConsignmentAction.CANCEL, l.id()),
            List.of(Component.translatable(KEY + "take_back.tooltip")));
    }

    /** ◀ page/pages ▶ on the right of the Take it back row; an arrow greys out at its end. */
    private void drawPager(GuiGraphics g, Font font, int total, int x) {
        int pages = OfferPages.count(total, OFFER_ROWS);
        String label = (offerPage + 1) + "/" + pages;
        int labelW = font.width(label);
        int by = screen.top() + ConsignmentLayout.BUTTON_Y;
        int next = x + ConsignmentLayout.PANE_W - 2 - 13;
        int prev = next - 4 - labelW - 4 - 13;
        screen.ui.iconButton(g, font, prev, by, "◀", ConsignUi.ICON_FACE, offerPage > 0, () -> turnPage(-1, total));
        g.drawString(font, label, prev + 13 + 4, by + 3, ConsignUi.TEXT, false);
        screen.ui.iconButton(g, font, next, by, "▶", ConsignUi.ICON_FACE, offerPage < pages - 1, () -> turnPage(1, total));
    }

    private void turnPage(int by, int total) {
        offerPage = OfferPages.clamp(offerPage + by, total, OFFER_ROWS);
    }

    private void drawOffer(GuiGraphics g, Font font, ConsignmentView v, ConsignmentView.Offer o, int x, int y) {
        boolean late = !v.shown().contains(o.id());
        int w = ConsignmentLayout.PANE_W - 2;
        ConsignUi.bevel(g, x, y, w, OFFER_ROW_H - 1, late ? ConsignUi.ROW_LATE : ConsignUi.ROW_FACE);
        // The whole row opens the offer in full; registered first, so the buttons on it still take their clicks.
        screen.ui.hot(x, y, w, OFFER_ROW_H - 1, () -> openOfferDetail(o.id()),
            List.of(Component.translatable(KEY + "offer.open.tooltip")));
        net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g, PlayerFaces.skin(o.buyer()), x + 2, y + 1, 16);
        g.drawString(font, ConsignUi.fit(font, o.buyer(), 44), x + 20, y + 5, ConsignUi.TEXT, false);
        int shown = 3;
        for (int i = 0; i < Math.min(shown, o.items().size()); i++) {
            screen.ui.item(g, font, x + 66 + i * 17, y + 1, o.items().get(i), null, null);
        }
        if (o.items().size() > shown) g.drawString(font, "+" + (o.items().size() - shown), x + 66 + shown * 17, y + 5, ConsignUi.TEXT, false);
        if (late) {
            Component next = Component.translatable(KEY + "offers.next_visit");
            g.drawString(font, next, x + w - font.width(next) - 3, y + 5, ConsignUi.TEXT_DIM, false);
            screen.ui.hot(x, y, w, OFFER_ROW_H - 1, null, List.of(Component.translatable(KEY + "offers.next_visit.tooltip")));
            return;
        }
        screen.ui.iconButton(g, font, x + w - 31, y + 2, "✔", 0xFF4E8A2E,
            () -> screen.send(ConsignmentAction.ACCEPT, o.id()), Component.translatable(KEY + "accept"));
        screen.ui.iconButton(g, font, x + w - 16, y + 2, "✖", 0xFF9A3030,
            () -> screen.send(ConsignmentAction.REJECT, o.id()), Component.translatable(KEY + "reject"));
    }

    // ---- one offer in full ----------------------------------------------------------------------

    /** The offer open in detail, while it still waits on {@code l}; else null (and the detail closes). */
    @Nullable
    private ConsignmentView.Offer openOffer(ConsignmentView.Listing l) {
        if (selectedOfferId == null) return null;
        for (ConsignmentView.Offer o : l.offers()) if (o.id().equals(selectedOfferId)) return o;
        // Accepted, rejected or withdrawn: back to the listing's offers.
        closeOffer();
        return null;
    }

    private void openOfferDetail(String offerId) {
        screen.preview.close();
        if (offerId.equals(selectedOfferId)) return;
        selectedOfferId = offerId;
        screen.send(ConsignmentAction.SELECT_OFFER, offerId);
    }

    /** Back to the listing's offers (and the server stops holding the offer's stacks). */
    void closeOffer() {
        screen.preview.close();
        if (selectedOfferId == null) return;
        selectedOfferId = null;
        screen.send(ConsignmentAction.SELECT_OFFER, "");
    }

    /**
     * One offer in full: the buyer's card, every offered stack as the real item (full tooltip; a shulker
     * box opens to look inside), Accept and Reject when it is yours to decide this visit, and Back.
     * Until the stacks arrive in full (or when they can't), their display rows stand in.
     */
    private void drawOfferDetail(GuiGraphics g, Font font, ConsignmentView v, ConsignmentView.Listing l,
                                 ConsignmentView.Offer o, int x, int mx, int my) {
        int w = ConsignmentLayout.PANE_W - 2;
        int cardY = screen.top() + ConsignmentLayout.LIST_Y;
        ConsignUi.bevel(g, x, cardY, w, BuyPane.SELLER_CARD_H, 0xFFB4B4B4);
        net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g, PlayerFaces.skin(o.buyer()), x + 5, cardY + 4, 16);
        Component back = Component.translatable(KEY + "preview.back");
        int bw = Math.max(28, font.width(back) + 10);
        int tw = w - 32 - bw - 4;
        g.drawString(font, ConsignUi.fit(font, o.buyer(), tw), x + 27, cardY + 4, ConsignUi.TEXT, false);
        String forWhat = Component.translatable(KEY + "offer.detail.for", ConsignUi.nameOf(l.item())).getString();
        g.drawString(font, ConsignUi.fit(font, forWhat, tw), x + 27, cardY + 13, ConsignUi.TEXT_DIM, false);
        screen.ui.button(g, font, x + w - bw - 4, cardY + 6, back, true, mx, my, this::closeOffer, List.of());

        ConsignmentView.OfferDetail detail = v.offerDetail() != null && v.offerDetail().id().equals(o.id())
            ? v.offerDetail() : null;
        int itemX = x + 1;
        int itemY = cardY + BuyPane.SELLER_CARD_H + 8;
        for (int i = 0; i < ConsignmentMenu.OFFER_SLOTS; i++) {
            int ix = itemX + (i % 4) * 18;
            int iy = itemY + (i / 4) * 18;
            ConsignUi.slot(g, ix, iy);
            if (i >= o.items().size()) continue;
            ItemStack full = detail == null ? null : screen.ui.decode(detail.blob(i));
            screen.ui.item(g, font, ix, iy, o.items().get(i), full, null, screen.preview);
        }
        int bx = itemX + 4 * 18 + 8;
        if (!v.shown().contains(o.id())) {
            int line = 0;
            for (var seq : font.split(Component.translatable(KEY + "offers.next_visit"), w - (bx - x))) {
                g.drawString(font, seq, bx, itemY + 4 + line++ * 10, ConsignUi.TEXT_DIM, false);
            }
            return;
        }
        screen.ui.button(g, font, bx, itemY, Component.translatable(KEY + "accept"), true, mx, my,
            () -> screen.send(ConsignmentAction.ACCEPT, o.id()), List.of());
        screen.ui.button(g, font, bx, itemY + 18, Component.translatable(KEY + "reject"), true, mx, my,
            () -> screen.send(ConsignmentAction.REJECT, o.id()), List.of());
    }

    // ---- the new-listing form ----------------------------------------------------------------

    /** The seller's typed note and the item book that fills the ask; the screen routes typing to them. */
    final NoteField note = new NoteField();
    final ItemBookPanel book = new ItemBookPanel();
    /** Where the note sits and the List row below it, relative to the window's top. */
    static final int NOTE_Y = ConsignmentLayout.NOTE_Y;
    static final int NOTE_H = ConsignmentLayout.NOTE_H;
    /** The List button sits under the big sell slot, as Trade / Offer sits under the result on Buy. */
    static final int LIST_ROW_Y = ConsignmentLayout.SELL_Y + 26;

    /**
     * The new-listing form: the item to sell, up to 8 asked stacks (ghosts you set from your cursor or
     * from the item book), a yellow note for anything else, and the List row with the trader's cut. An
     * ask, a note, or both: with no ask the listing takes offers.
     */
    private void drawNew(GuiGraphics g, Font font, ConsignmentView v, int x, int y, int mx, int my) {
        ConsignmentMenu menu = screen.getMenu();
        var me = net.minecraft.client.Minecraft.getInstance().player;
        BuyPane.drawSellerCard(g, font, me == null ? "" : me.getGameProfile().getName(), 0, false, x,
            screen.top() + ConsignmentLayout.LIST_Y);
        int sx = screen.left() + ConsignmentLayout.SELL_X;
        int sy = screen.top() + ConsignmentLayout.SELL_Y;
        ConsignUi.resultSlot(g, sx - 5, sy - 4);
        ConsignUi.bigTradeArrow(g, screen.left() + ConsignmentLayout.SELL_ARROW_X, sy - 4, false);
        if (menu.ownItem(ConsignmentMenu.SELL_SLOT).isEmpty()) {
            screen.ui.hot(sx, sy, 16, 16, null, List.of(Component.translatable(KEY + "sell_slot")));
        }
        drawGhosts(g, font, screen.left() + ConsignmentLayout.ASK_X, screen.top() + ConsignmentLayout.ASK_Y);
        note.draw(g, font, x, screen.top() + NOTE_Y, ConsignmentLayout.PANE_W - 2, NOTE_H,
            Component.translatable(KEY + "note.placeholder"));
        drawListRow(g, font, v, x, mx, my);
    }

    private void drawGhosts(GuiGraphics g, Font font, int ax, int ay) {
        for (int i = 0; i < ghosts.length; i++) {
            int gx = ConsignmentLayout.gridX(ax, i);
            int gy = ConsignmentLayout.gridY(ay, i);
            ConsignUi.slot(g, gx, gy);
            if (book.isOpen() && book.target() == i) g.fill(gx, gy, gx + 16, gy + 16, 0x80FFFFFF);
            if (!ghosts[i].isEmpty()) {
                g.renderItem(ghosts[i], gx, gy);
                g.renderItemDecorations(font, ghosts[i], gx, gy);
                g.fill(gx, gy, gx + 16, gy + 16, 0x408B8B8B);
                if (priceGhost[i]) {
                    screen.ui.hot(gx, gy, 16, 16, null, List.of(Component.translatable(KEY + (price == 1 ? "price.total.one" : "price.total"), price),
                        Component.translatable(KEY + "price.sell_hint").withColor(0xFFA0A0A0)));
                } else {
                    screen.ui.hotItem(gx, gy, ghosts[i], null);
                }
            }
        }
    }

    private void drawListRow(GuiGraphics g, Font font, ConsignmentView v, int x, int mx, int my) {
        ConsignmentMenu menu = screen.getMenu();
        int by = screen.top() + LIST_ROW_Y;
        boolean hasItem = !menu.ownItem(ConsignmentMenu.SELL_SLOT).isEmpty();
        boolean hasTerms = !askStacks().isEmpty() || price > 0 || !note.text().isBlank();
        boolean full = v.maxOpen() > 0 && v.open() >= v.maxOpen();
        ConsignmentView.Quote q = v.quote();
        boolean ready = hasItem && hasTerms && !full && q != null;
        // The price sits in the button; hovering says what it buys.
        ItemStack cut = hasItem && q != null ? EMERALD.copyWithCount(Math.max(1, q.fee())) : ItemStack.EMPTY;
        List<Component> tip = full ? List.of(Component.translatable(KEY + "limit", v.maxOpen()))
            : ready ? List.of(Component.translatable(KEY + "list.tooltip", q.fee()))
            : List.of(Component.translatable(KEY + "list.needs"));
        screen.ui.priceButton(g, font, screen.left() + ConsignmentLayout.SELL_X - 5, by, Component.translatable(KEY + "list"), cut, ready, mx, my, () -> {
            screen.send(ConsignmentAction.LIST, price > 0 ? Integer.toString(price) : "", askStacks(), note.text());
            java.util.Arrays.fill(ghosts, ItemStack.EMPTY);
            java.util.Arrays.fill(priceGhost, false);
            price = 0;
            priceSlot = -1;
            note.clear();
            book.close();
        }, tip);
    }

    /** The item book picked {@code item}: it becomes the targeted ask slot, one of it. */
    void pickFromBook(net.minecraft.world.item.Item item) {
        int i = book.target();
        if (i >= 0 && i < ghosts.length && !games.brennan.dungeontrain.trader.consign.Untradable.is(item)) {
            ItemStack picked = new ItemStack(item);
            if (EmeraldPrice.isPlain(picked)) setPrice(i, EmeraldPrice.valueOf(picked));
            else putItem(i, picked);
        }
        book.close();
    }

    /** The asked items, without the emerald price (that travels as one number). */
    private List<ItemStack> askStacks() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < ghosts.length; i++) if (!priceGhost[i] && !ghosts[i].isEmpty()) out.add(ghosts[i].copy());
        return out;
    }

    // ---- the emerald price -------------------------------------------------------------------

    /** An asked item in slot {@code i}; a price shown there moves to the next free slots. */
    private void putItem(int i, ItemStack stack) {
        boolean wasPrice = priceGhost[i];
        if (wasPrice) clearPriceGhosts();
        ghosts[i] = stack;
        if (wasPrice && priceSlot == i) priceSlot = -1;
        layoutPrice();
    }

    /** The price becomes {@code value} emeralds, drawn from slot {@code i} (an item there gives way). */
    private void setPrice(int i, long value) {
        clearPriceGhosts();
        if (!ghosts[i].isEmpty()) ghosts[i] = ItemStack.EMPTY;
        price = EmeraldPrice.clamp(value);
        priceSlot = price > 0 ? i : -1;
        layoutPrice();
    }

    private void clearPriceGhosts() {
        for (int i = 0; i < ghosts.length; i++) {
            if (priceGhost[i]) {
                ghosts[i] = ItemStack.EMPTY;
                priceGhost[i] = false;
            }
        }
    }

    /**
     * Draws the price into the free ghosts as the real stacks the buyer pays
     * ({@link EmeraldPrice#stacks}): emeralds up to a stack, past it full stacks of blocks, the rest of
     * the blocks, then the loose emeralds, starting at {@link #priceSlot}. A price that won't fit beside
     * the asked items drops to what does ({@link EmeraldPrice#fitting}); with no free slot it goes.
     */
    private void layoutPrice() {
        clearPriceGhosts();
        int start = priceSlot >= 0 && ghosts[priceSlot].isEmpty() ? priceSlot : nextFree(-1);
        int free = 0;
        for (ItemStack g : ghosts) if (g.isEmpty()) free++;
        price = start < 0 ? 0 : EmeraldPrice.fitting(price, free);
        if (price <= 0) {
            price = 0;
            priceSlot = -1;
            return;
        }
        priceSlot = start;
        int at = start;
        for (ItemStack st : EmeraldPrice.stacks(price)) {
            putPriceGhost(at, st.getItem(), st.getCount());
            at = nextFree(at);
            if (at < 0) break;
        }
    }

    private void putPriceGhost(int i, net.minecraft.world.item.Item item, int count) {
        ghosts[i] = new ItemStack(item, count);
        priceGhost[i] = true;
    }

    /** The first empty ghost after {@code from} (wrapping), or -1. */
    private int nextFree(int from) {
        for (int k = 1; k <= ghosts.length; k++) {
            int i = Math.floorMod(from + k, ghosts.length);
            if (i != from && ghosts[i].isEmpty()) return i;
        }
        return -1;
    }

    // ---- ghost slots -------------------------------------------------------------------------

    private int ghostAt(double mx, double my) {
        if (!screen.getMenu().pane().isNewListing()) return -1;
        int ax = screen.left() + ConsignmentLayout.ASK_X;
        int ay = screen.top() + ConsignmentLayout.ASK_Y;
        for (int i = 0; i < ghosts.length; i++) {
            int gx = ConsignmentLayout.gridX(ax, i);
            int gy = ConsignmentLayout.gridY(ay, i);
            if (mx >= gx - 1 && mx < gx + 17 && my >= gy - 1 && my < gy + 17) return i;
        }
        return -1;
    }

    /**
     * On an ask slot: a click with an item copies it in (nothing is taken); an empty-handed click opens
     * the item book for that slot; a right click clears it. Elsewhere the note takes focus on a click.
     */
    boolean mouseClicked(double mx, double my, int button) {
        if (!screen.getMenu().pane().isNewListing()) return false;
        int i = ghostAt(mx, my);
        if (i < 0) {
            note.mouseClicked(mx, my);
            return note.focused();
        }
        note.mouseClicked(-1, -1);
        ItemStack carried = screen.getMenu().getCarried();
        if (button == 1) {
            if (priceGhost[i]) setPrice(i, 0);
            else ghosts[i] = ItemStack.EMPTY;
        } else if (!carried.isEmpty()) {
            // Emeralds and emerald blocks set the price; anything else is an asked item.
            // The trader never deals in Cosmic Apples, so one can't be asked for either.
            if (EmeraldPrice.isPlain(carried)) setPrice(i, EmeraldPrice.valueOf(carried));
            else if (!games.brennan.dungeontrain.trader.consign.Untradable.holds(carried)) putItem(i, carried.copy());
        } else {
            book.open(i);
            if (screen.view().book() == null) screen.send(ConsignmentAction.BOOK, "");
        }
        return true;
    }

    /**
     * Scrolling over an ask slot changes its count; over the price, the price (one emerald on the
     * emerald slot, one block on the block slot; shift x8, ctrl x64); over the offers, turns their pages.
     */
    boolean mouseScrolled(double mx, double my, double dy) {
        int i = ghostAt(mx, my);
        if (i >= 0) {
            if (ghosts[i].isEmpty()) return true;
            if (priceGhost[i]) {
                int unit = ghosts[i].is(Items.EMERALD_BLOCK) ? EmeraldPrice.PER_BLOCK : 1;
                int times = net.minecraft.client.gui.screens.Screen.hasControlDown() ? 64
                    : net.minecraft.client.gui.screens.Screen.hasShiftDown() ? 8 : 1;
                long next = price + (long) (dy > 0 ? 1 : -1) * unit * times;
                int before = price;
                setPrice(priceSlot, Math.max(1, next));
                // Past what the free slots hold the price stops; scrolling up never lowers it.
                if (dy > 0 && price < before) setPrice(priceSlot, before);
                return true;
            }
            int step = net.minecraft.client.gui.screens.Screen.hasShiftDown() ? 8 : 1;
            int next = ghosts[i].getCount() + (dy > 0 ? step : -step);
            ghosts[i] = ghosts[i].copyWithCount(Math.max(1, Math.min(ghosts[i].getMaxStackSize(), next)));
            return true;
        }
        if (screen.getMenu().pane() == ConsignmentPane.SELL_LISTING) {
            int x = screen.left() + ConsignmentLayout.PANE_X;
            int y = screen.top() + ConsignmentLayout.PANE_Y + 13;
            if (mx >= x && mx < x + ConsignmentLayout.PANE_W && my >= y && my < y + OFFER_ROWS * OFFER_ROW_H) {
                // Turns a page; drawListing clamps it to the offers there are.
                offerPage = Math.max(0, offerPage - (int) Math.signum(dy));
                return true;
            }
        }
        return false;
    }
}
