package games.brennan.dungeontrain.client.consign;

import games.brennan.dungeontrain.trader.consign.ConsignmentAction;
import games.brennan.dungeontrain.trader.consign.ConsignmentLayout;
import games.brennan.dungeontrain.trader.consign.ConsignmentMenu;
import games.brennan.dungeontrain.trader.consign.ConsignmentPane;
import games.brennan.dungeontrain.trader.consign.ConsignmentView;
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
 * into ghost slots (nothing is taken) or a book saying what you'd barter for, and the broker's cut.
 * Offers that arrived after the window opened wait for the next visit and have no buttons.
 */
final class SellPane {

    private static final String KEY = ConsignmentScreen.KEY;
    private static final int OFFER_ROW_H = 19;
    private static final int OFFER_ROWS = 3;
    private static final ItemStack EMERALD = new ItemStack(Items.EMERALD);

    private final ConsignmentScreen screen;
    private final ItemStack[] ghosts = new ItemStack[ConsignmentMenu.OFFER_SLOTS];
    @Nullable private String selectedId;
    private int offerScroll;

    SellPane(ConsignmentScreen screen) {
        this.screen = screen;
        java.util.Arrays.fill(ghosts, ItemStack.EMPTY);
    }

    boolean isTyping() {
        return false;
    }

    int rowCount(ConsignmentView v) {
        return v.mine().size() + 1;
    }

    /** Where the Sell tab opens: the first listing with offers to decide, else the new-listing form. */
    ConsignmentPane defaultPane(ConsignmentView v) {
        if (selectedId != null && v.mineListing(selectedId) != null) return ConsignmentPane.SELL_LISTING;
        for (ConsignmentView.Listing l : v.mine()) {
            if (l.offers().stream().anyMatch(o -> v.shown().contains(o.id()))) {
                selectedId = l.id();
                return ConsignmentPane.SELL_LISTING;
            }
        }
        selectedId = null;
        return ConsignmentPane.SELL_NEW_ASK;
    }

    void tick(ConsignmentView v) {
        ConsignmentPane pane = screen.getMenu().pane();
        if (pane == ConsignmentPane.SELL_LISTING && (selectedId == null || v.mineListing(selectedId) == null)) {
            screen.setPane(defaultPane(v));
        }
    }

    void draw(GuiGraphics g, ConsignmentView v, int mx, int my, int scroll) {
        Font font = Minecraft.getInstance().font;
        drawList(g, font, v, scroll, mx, my);
        int x = screen.left() + ConsignmentLayout.PANE_X;
        int y = screen.top() + ConsignmentLayout.PANE_Y;
        ConsignmentView.Listing l = selectedId == null ? null : v.mineListing(selectedId);
        if (screen.getMenu().pane() == ConsignmentPane.SELL_LISTING && l != null) {
            drawListing(g, font, v, l, x, y, mx, my);
        } else {
            drawNew(g, font, v, x, y, mx, my);
        }
    }

    /**
     * Your listings in the same vanilla trade list: each row the item and how many offers wait on it
     * (a red dot while any are yours to decide), then a "New" row.
     */
    private void drawList(GuiGraphics g, Font font, ConsignmentView v, int scroll, int mx, int my) {
        List<ConsignmentView.Listing> mine = v.mine();
        int rows = mine.size() + 1;
        for (int i = 0; i < ConsignmentLayout.LIST_ROWS && scroll + i < rows; i++) {
            int index = scroll + i;
            int rx = screen.left() + ConsignmentLayout.LIST_X;
            int ry = screen.top() + ConsignmentLayout.LIST_Y + i * ConsignmentLayout.ROW_H;
            int w = ConsignmentLayout.LIST_W;
            boolean hover = mx >= rx && mx < rx + w && my >= ry && my < ry + ConsignmentLayout.ROW_H;
            if (index < mine.size()) {
                ConsignmentView.Listing l = mine.get(index);
                boolean on = screen.getMenu().pane() == ConsignmentPane.SELL_LISTING && l.id().equals(selectedId);
                ConsignUi.tradeButton(g, rx, ry, on, hover);
                Runnable pick = () -> pickListing(l.id());
                screen.ui.item(g, font, rx + ConsignUi.ROW_COST_A, ry + 2, l.item(), null, pick);
                int n = l.offers().size();
                Component count = n == 0 ? Component.translatable(KEY + "offers.none")
                    : Component.translatable(n == 1 ? KEY + "offers.one" : KEY + "offers.many", n);
                g.drawString(font, ConsignUi.fit(font, count.getString(), w - 32), rx + 26, ry + 6,
                    n == 0 ? 0xFFA0A0A0 : 0xFFFFFFFF, true);
                if (l.offers().stream().anyMatch(o -> v.shown().contains(o.id()))) g.fill(rx + w - 6, ry + 3, rx + w - 3, ry + 6, 0xFFE03030);
                screen.ui.hot(rx, ry, w, ConsignmentLayout.ROW_H, pick, List.of());
            } else {
                ConsignUi.tradeButton(g, rx, ry, screen.getMenu().pane().isNewListing(), hover);
                g.drawString(font, "+", rx + ConsignUi.ROW_COST_A + 5, ry + 6, 0xFFFFFFFF, true);
                g.drawString(font, Component.translatable(KEY + "new"), rx + 26, ry + 6, 0xFFFFFFFF, true);
                screen.ui.hot(rx, ry, w, ConsignmentLayout.ROW_H, this::pickNew, List.of());
            }
        }
        screen.buy.drawScrollbar(g, rows, scroll);
    }

    private void pickListing(String id) {
        selectedId = id;
        offerScroll = 0;
        screen.setPane(ConsignmentPane.SELL_LISTING);
    }

    private void pickNew() {
        selectedId = null;
        if (!screen.getMenu().pane().isNewListing()) screen.setPane(ConsignmentPane.SELL_NEW_ASK);
    }

    // ---- one listing's offers ----------------------------------------------------------------

    private void drawListing(GuiGraphics g, Font font, ConsignmentView v, ConsignmentView.Listing l, int x, int y,
                             int mx, int my) {
        String name = l.item() == null ? "" : l.item().name();
        g.drawString(font, ConsignUi.fit(font, name, ConsignmentLayout.PANE_W - 2), x, y + 2, ConsignUi.TEXT, false);
        List<ConsignmentView.Offer> offers = l.offers();
        if (offers.isEmpty()) {
            g.drawString(font, Component.translatable(KEY + "offers.none_yet"), x, y + 18, ConsignUi.TEXT_DIM, false);
        }
        offerScroll = Math.max(0, Math.min(offerScroll, offers.size() - OFFER_ROWS));
        for (int i = 0; i < OFFER_ROWS && offerScroll + i < offers.size(); i++) {
            drawOffer(g, font, v, offers.get(offerScroll + i), x, y + 13 + i * OFFER_ROW_H);
        }
        if (offers.size() > OFFER_ROWS) {
            g.drawString(font, (offerScroll + 1) + "-" + Math.min(offers.size(), offerScroll + OFFER_ROWS) + "/" + offers.size(),
                x + ConsignmentLayout.PANE_W - 40, y + 2, ConsignUi.TEXT_DIM, false);
        }
        screen.ui.button(g, font, x, screen.top() + ConsignmentLayout.BUTTON_Y, Component.translatable(KEY + "take_back"),
            true, mx, my, () -> screen.send(ConsignmentAction.CANCEL, l.id()),
            List.of(Component.translatable(KEY + "take_back.tooltip")));
    }

    private void drawOffer(GuiGraphics g, Font font, ConsignmentView v, ConsignmentView.Offer o, int x, int y) {
        boolean late = !v.shown().contains(o.id());
        int w = ConsignmentLayout.PANE_W - 2;
        ConsignUi.bevel(g, x, y, w, OFFER_ROW_H - 1, late ? ConsignUi.ROW_LATE : ConsignUi.ROW_FACE);
        g.drawString(font, ConsignUi.fit(font, o.buyer(), 44), x + 3, y + 5, ConsignUi.TEXT, false);
        int shown = late ? 3 : 4;
        for (int i = 0; i < Math.min(shown, o.items().size()); i++) {
            screen.ui.item(g, font, x + 50 + i * 17, y + 1, o.items().get(i), null, null);
        }
        if (o.items().size() > shown) g.drawString(font, "+" + (o.items().size() - shown), x + 50 + shown * 17, y + 5, ConsignUi.TEXT, false);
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

    // ---- the new-listing form ----------------------------------------------------------------

    private void drawNew(GuiGraphics g, Font font, ConsignmentView v, int x, int y, int mx, int my) {
        ConsignmentMenu menu = screen.getMenu();
        boolean barter = menu.pane() == ConsignmentPane.SELL_NEW_BARTER;
        int tx = x + 24;
        tx += toggle(g, font, tx, y, Component.translatable(KEY + "mode.ask"), !barter, mx, my,
            () -> screen.setPane(ConsignmentPane.SELL_NEW_ASK));
        toggle(g, font, tx, y, Component.translatable(KEY + "mode.barter"), barter, mx, my,
            () -> screen.setPane(ConsignmentPane.SELL_NEW_BARTER));
        int sx = screen.left() + ConsignmentLayout.SELL_X;
        int sy = screen.top() + ConsignmentLayout.SELL_Y;
        ConsignUi.slot(g, sx, sy);
        if (menu.ownItem(ConsignmentMenu.SELL_SLOT).isEmpty()) {
            screen.ui.hot(sx, sy, 16, 16, null, List.of(Component.translatable(KEY + "sell_slot")));
        }
        int ax = screen.left() + ConsignmentLayout.ASK_X;
        int ay = screen.top() + ConsignmentLayout.ASK_Y;
        if (barter) {
            ConsignUi.slot(g, ax, ay);
            ItemStack bookStack = menu.ownItem(ConsignmentMenu.BOOK_SLOT);
            if (bookStack.isEmpty()) screen.ui.hot(ax, ay, 16, 16, null, List.of(Component.translatable(KEY + "book_slot")));
            String text = games.brennan.dungeontrain.trader.consign.ConsignmentBooks.text(bookStack);
            if (text != null) {
                new BookView().draw(g, font, screen.ui, text, ax + 20, ay - 1, ConsignmentLayout.PANE_W - 46, 38, null);
            }
        } else {
            drawGhosts(g, font, ax, ay);
        }
        drawListRow(g, font, v, barter, x, mx, my);
    }

    private int toggle(GuiGraphics g, Font font, int x, int y, Component label, boolean on, int mx, int my, Runnable onClick) {
        int w = font.width(label) + 8;
        g.fill(x, y, x + w, y + 12, ConsignUi.OUTLINE);
        g.fill(x + 1, y + 1, x + w - 1, y + 11, on ? 0xFF6F8FB8 : ConsignUi.ROW_FACE);
        g.drawString(font, label, x + 4, y + 2, on ? 0xFFFFFFFF : ConsignUi.TEXT, false);
        if (!on) screen.ui.hot(x, y, w, 12, onClick, List.of());
        return w - 1;
    }

    private void drawGhosts(GuiGraphics g, Font font, int ax, int ay) {
        for (int i = 0; i < ghosts.length; i++) {
            int gx = ConsignmentLayout.gridX(ax, i);
            int gy = ConsignmentLayout.gridY(ay, i);
            ConsignUi.slot(g, gx, gy);
            if (!ghosts[i].isEmpty()) {
                g.renderItem(ghosts[i], gx, gy);
                g.renderItemDecorations(font, ghosts[i], gx, gy);
                g.fill(gx, gy, gx + 16, gy + 16, 0x408B8B8B);
            }
            screen.ui.hot(gx, gy, 16, 16, null, List.of(Component.translatable(KEY + "ask_slot")));
        }
    }

    private void drawListRow(GuiGraphics g, Font font, ConsignmentView v, boolean barter, int x, int mx, int my) {
        ConsignmentMenu menu = screen.getMenu();
        int by = screen.top() + ConsignmentLayout.BUTTON_Y;
        boolean hasItem = !menu.ownItem(ConsignmentMenu.SELL_SLOT).isEmpty();
        boolean hasTerms = barter
            ? games.brennan.dungeontrain.trader.consign.ConsignmentBooks.text(menu.ownItem(ConsignmentMenu.BOOK_SLOT)) != null
            : askStacks().size() > 0;
        boolean full = v.maxOpen() > 0 && v.open() >= v.maxOpen();
        ConsignmentView.Quote q = v.quote();
        boolean ready = hasItem && hasTerms && !full && q != null;
        List<Component> tip = full ? List.of(Component.translatable(KEY + "limit", v.maxOpen()))
            : ready ? List.of() : List.of(Component.translatable(KEY + "list.needs"));
        int bx = x + screen.ui.button(g, font, x, by, Component.translatable(KEY + "list"), ready, mx, my, () -> {
            screen.send(ConsignmentAction.LIST, "", barter ? List.of() : askStacks());
            java.util.Arrays.fill(ghosts, ItemStack.EMPTY);
        }, tip) + 4;
        if (hasItem && q != null) {
            Component cut = Component.translatable(KEY + "cut");
            g.drawString(font, cut, bx, by + 3, ConsignUi.TEXT, false);
            int ex = bx + font.width(cut) + 2;
            ItemStack fee = EMERALD.copyWithCount(Math.max(1, Math.min(64, q.fee())));
            g.renderItem(fee, ex, by - 2);
            g.renderItemDecorations(font, fee, ex, by - 2, q.fee() > 64 ? String.valueOf(q.fee()) : null);
            g.drawString(font, q.percent() + "%", ex + 18, by + 3, ConsignUi.TEXT_DIM, false);
            screen.ui.hot(bx, by - 2, ex + 30 - bx, 16, null, List.of(Component.translatable(KEY + "cut.tooltip", q.percent(), q.fee())));
        }
        Component count = Component.translatable(KEY + "listed", v.open(), v.maxOpen());
        g.drawString(font, count, x + ConsignmentLayout.PANE_W - font.width(count) - 2, by + 3,
            full ? ConsignUi.TEXT_RED : ConsignUi.TEXT_DIM, false);
    }

    private List<ItemStack> askStacks() {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : ghosts) if (!s.isEmpty()) out.add(s.copy());
        return out;
    }

    // ---- ghost slots -------------------------------------------------------------------------

    private int ghostAt(double mx, double my) {
        if (screen.getMenu().pane() != ConsignmentPane.SELL_NEW_ASK) return -1;
        int ax = screen.left() + ConsignmentLayout.ASK_X;
        int ay = screen.top() + ConsignmentLayout.ASK_Y;
        for (int i = 0; i < ghosts.length; i++) {
            int gx = ConsignmentLayout.gridX(ax, i);
            int gy = ConsignmentLayout.gridY(ay, i);
            if (mx >= gx - 1 && mx < gx + 17 && my >= gy - 1 && my < gy + 17) return i;
        }
        return -1;
    }

    /** Left click with an item copies it into the ask (nothing is taken); empty hand or right click clears. */
    boolean mouseClicked(double mx, double my, int button) {
        int i = ghostAt(mx, my);
        if (i < 0) return false;
        ItemStack carried = screen.getMenu().getCarried();
        ghosts[i] = button == 0 && !carried.isEmpty() ? carried.copy() : ItemStack.EMPTY;
        return true;
    }

    /** Scrolling over an ask slot changes its count; over the offers, scrolls them. */
    boolean mouseScrolled(double mx, double my, double dy) {
        int i = ghostAt(mx, my);
        if (i >= 0) {
            if (ghosts[i].isEmpty()) return true;
            int step = net.minecraft.client.gui.screens.Screen.hasShiftDown() ? 8 : 1;
            int next = ghosts[i].getCount() + (dy > 0 ? step : -step);
            ghosts[i] = ghosts[i].copyWithCount(Math.max(1, Math.min(ghosts[i].getMaxStackSize(), next)));
            return true;
        }
        if (screen.getMenu().pane() == ConsignmentPane.SELL_LISTING) {
            int x = screen.left() + ConsignmentLayout.PANE_X;
            int y = screen.top() + ConsignmentLayout.PANE_Y + 13;
            if (mx >= x && mx < x + ConsignmentLayout.PANE_W && my >= y && my < y + OFFER_ROWS * OFFER_ROW_H) {
                offerScroll = Math.max(0, offerScroll - (int) Math.signum(dy));
                return true;
            }
        }
        return false;
    }
}
