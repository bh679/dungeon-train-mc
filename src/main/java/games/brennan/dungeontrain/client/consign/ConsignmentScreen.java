package games.brennan.dungeontrain.client.consign;

import games.brennan.dungeontrain.client.report.ReportReasonPicker;
import games.brennan.dungeontrain.client.report.ReportReasonTrees;
import games.brennan.dungeontrain.net.ConsignmentActionPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.trader.consign.ConsignmentAction;
import games.brennan.dungeontrain.trader.consign.ConsignmentLayout;
import games.brennan.dungeontrain.trader.consign.ConsignmentMenu;
import games.brennan.dungeontrain.trader.consign.ConsignmentPane;
import games.brennan.dungeontrain.trader.consign.ConsignmentView;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The trader's window over the shared market: one vanilla trade list on the left (green rows to
 * collect, your listings, your offers, a "New" row, then the trader's listings), the picked row on
 * the right, and "Take all" in the title row whenever something waits to be collected. Laid out by {@link ConsignmentLayout}; the market
 * state comes from the server ({@link ConsignmentView}), the Buy and Sell panes draw it
 * ({@link BuyPane}, {@link SellPane}) and every press goes back as a {@link ConsignmentActionPacket}.
 *
 * <p>Leaving never sends an offer back: undecided offers wait until the trader despawns. A listing row
 * is blue while it has offers for you to decide.</p>
 */
public final class ConsignmentScreen extends AbstractContainerScreen<ConsignmentMenu> {

    static final String KEY = "gui.dungeontrain.broker.";
    private static final long MESSAGE_MS = 4000;
    /** A message too long for the title row waits this long before it scrolls. */
    private static final long MESSAGE_HOLD_MS = 1000;
    private static final double MESSAGE_SCROLL_PX_PER_MS = 0.04;

    final ConsignUi ui = new ConsignUi();
    final BuyPane buy = new BuyPane(this);
    final SellPane sell = new SellPane(this);
    /** Looking inside a shulker box on offer, over the right pane (look only). */
    final ContainerPreview preview = new ContainerPreview();
    private final ReportReasonPicker report = new ReportReasonPicker();
    private boolean openedOnce;
    private int seenMessageSeq;
    private long messageUntil;
    private int listScroll;
    /** Vanilla's own label (merchant.trades), so it reads exactly as the villager screen does. */
    private static final Component TRADES_LABEL = Component.translatable("merchant.trades");
    /** How many {@code empty.buy.N} lines there are; one is picked per opening of the menu. */
    static final int EMPTY_BUY_LINES = 4;
    /** Picked once here, so the line holds still while the menu is open. */
    private final Component emptyBuyLine = Component.translatable(
        KEY + "empty.buy." + (1 + ThreadLocalRandom.current().nextInt(EMPTY_BUY_LINES)));

    public ConsignmentScreen(ConsignmentMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = ConsignmentLayout.WIDTH;
        this.imageHeight = ConsignmentLayout.HEIGHT;
        this.inventoryLabelY = -1000;
        this.titleLabelY = -1000;
    }

    ConsignmentView view() {
        ConsignmentView v = menu.view();
        return v == null ? ConsignmentView.EMPTY : v;
    }

    int left() {
        return leftPos;
    }

    int top() {
        return topPos;
    }

    // ---- talking to the server -----------------------------------------------------------------

    void send(ConsignmentAction action, String arg) {
        send(action, arg, List.of());
    }

    void send(ConsignmentAction action, String arg, List<ItemStack> ask) {
        send(action, arg, ask, "");
    }

    /** Ask why the player is reporting {@code listingId}; Report sends it with the picked reason as the note. */
    void openReport(String listingId) {
        report.open(ReportReasonTrees.listingTitle(), ReportReasonTrees.listing(),
            reason -> send(ConsignmentAction.REPORT, listingId, List.of(), reason));
    }

    void send(ConsignmentAction action, String arg, List<ItemStack> ask, String note) {
        DungeonTrainNet.sendToServer(new ConsignmentActionPacket(menu.containerId, action, arg, ask, note));
    }

    void setPane(ConsignmentPane pane) {
        if (menu.pane() == pane || minecraft == null || minecraft.gameMode == null) return;
        preview.close();
        menu.setClientPane(pane);
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, pane.ordinal());
    }

    // ---- frame -------------------------------------------------------------------------------

    @Override
    protected void containerTick() {
        super.containerTick();
        ConsignmentView v = view();
        if (!"loading".equals(v.status())) {
            boolean gone = menu.pane().isBuy() ? buy.selectionGone(v) : sell.selectionGone(v);
            if (!openedOnce || gone) pickDefaultRow(v);
            openedOnce = true;
        }
        if (v.messageSeq() != seenMessageSeq) {
            seenMessageSeq = v.messageSeq();
            messageUntil = Util.getMillis() + MESSAGE_MS;
        }
        buy.tick(v);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        ui.beginFrame();
        placeForBook();
        super.render(g, mouseX, mouseY, partialTick);
        if (report.isOpen()) {
            // Nothing under the box is hot while it is open.
            ui.beginFrame();
            report.render(g, width, height, mouseX, mouseY, partialTick);
        }
        drawHoverTooltip(g, mouseX, mouseY);
        if (!modal()) renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        ConsignmentView v = view();
        ConsignUi.window(g, x, y, x + imageWidth, y + imageHeight);
        // "Trades" over the list, where vanilla's villager screen puts it.
        g.drawString(font, TRADES_LABEL, x + 5 - font.width(TRADES_LABEL) / 2 + 48, y + ConsignmentLayout.TITLE_Y,
            ConsignUi.TEXT, false);
        if (!v.box().isEmpty()) drawTakeAll(g, mouseX, mouseY);
        ConsignUi.tradeListPanel(g, x + ConsignmentLayout.LIST_PANEL_X, y + ConsignmentLayout.LIST_Y - 1,
            ConsignmentLayout.LIST_PANEL_W, ConsignmentLayout.LIST_PANEL_H, x + ConsignmentLayout.SCROLL_X);
        for (int i = 0; i < 36; i++) {
            var s = menu.slots.get(ConsignmentMenu.OWN_SLOTS + i);
            ConsignUi.slot(g, x + s.x, y + s.y);
        }
        if (!v.ok() && !"loading".equals(v.status())) {
            drawUnavailable(g, v);
        } else {
            drawList(g, v, mouseX, mouseY);
            if (menu.pane().isBuy()) buy.draw(g, v, mouseX, mouseY);
            else sell.draw(g, v, mouseX, mouseY);
        }
        drawBannerRow(g, v);
        if (menu.pane().isNewListing()) {
            sell.book.draw(g, font, ui, itemBookX(), topPos, v.book(), mouseX, mouseY,
                sell::pickFromBook);
        } else if (sell.book.isOpen()) {
            sell.book.close();
        }
    }

    /**
     * Like vanilla's recipe book: while the item book is open the window slides right so the pair sits
     * centred; on a screen too narrow for both, the book overlaps the window's left side instead.
     */
    private void placeForBook() {
        int centred = (width - imageWidth) / 2;
        int pair = ItemBookPanel.W + 2 + imageWidth;
        boolean open = menu.pane().isNewListing() && sell.book.isOpen();
        leftPos = open && width >= pair ? (width - pair) / 2 + ItemBookPanel.W + 2 : centred;
    }

    // ---- the one list ------------------------------------------------------------------------

    /** Rows in the list: things to collect, your listings, your offers, "New", then the trader's listings. */
    private static int rowCount(ConsignmentView v) {
        return v.box().size() + v.mine().size() + v.myOffers().size() + 1 + v.buy().size();
    }

    /**
     * Everything in one vanilla trade list: your listings first (offer counts, blue while any wait
     * on you), then "New" to list something, then the trader's listings as trade rows. The row you pick
     * decides the right side.
     */
    private void drawList(GuiGraphics g, ConsignmentView v, int mouseX, int mouseY) {
        int rows = rowCount(v);
        listScroll = Math.max(0, Math.min(listScroll, rows - ConsignmentLayout.LIST_ROWS));
        int rx = leftPos + ConsignmentLayout.LIST_X;
        for (int i = 0; i < ConsignmentLayout.LIST_ROWS && listScroll + i < rows; i++) {
            int index = listScroll + i;
            int ry = topPos + ConsignmentLayout.LIST_Y + i * ConsignmentLayout.ROW_H;
            boolean hover = mouseX >= rx && mouseX < rx + ConsignmentLayout.LIST_W && mouseY >= ry
                && mouseY < ry + ConsignmentLayout.ROW_H;
            int box = v.box().size();
            int mine = box + v.mine().size();
            int offers = mine + v.myOffers().size();
            if (index < box) drawCollectRow(g, v.box().get(index), rx, ry, hover);
            else if (index < mine) sell.drawMineRow(g, font, v, v.mine().get(index - box), rx, ry, hover);
            else if (index < offers) buy.drawMyOfferRow(g, font, v.myOffers().get(index - mine), rx, ry, hover);
            else if (index == offers) sell.drawNewRow(g, font, rx, ry, hover);
            else buy.drawRow(g, font, v.buy().get(index - offers - 1), rx, ry, hover);
        }
        if (v.buy().isEmpty() && !"loading".equals(v.status()) && rows < ConsignmentLayout.LIST_ROWS) {
            int ty = topPos + ConsignmentLayout.LIST_Y + rows * ConsignmentLayout.ROW_H + 4;
            int line = 0;
            for (var seq : font.split(emptyBuyLine,ConsignmentLayout.LIST_W - 6)) {
                g.drawString(font, seq, rx + 3, ty + line++ * 10, 0xFFE0E0E0, true);
            }
        }
        buy.drawScrollbar(g, rows, listScroll);
    }

    /** Something waiting to collect, always at the top in green: click it to take it. */
    private void drawCollectRow(GuiGraphics g, ConsignmentView.BoxEntry e, int rx, int ry, boolean hover) {
        ConsignUi.ownButton(g, rx, ry, ConsignUi.OwnRow.COLLECT, false, hover);
        Runnable take = () -> send(ConsignmentAction.COLLECT, e.id());
        ItemStack stack = ConsignUi.stackOf(e.item());
        g.renderItem(stack, rx + ConsignUi.ROW_COST_A, ry + 2);
        g.renderItemDecorations(font, stack, rx + ConsignUi.ROW_COST_A, ry + 2);
        String name = ConsignUi.nameOf(e.item()).getString();
        g.drawString(font, ConsignUi.fit(font, name, ConsignmentLayout.LIST_W - 30), rx + 26, ry + 6, 0xFFFFFFFF, true);
        ui.hot(rx, ry, ConsignmentLayout.LIST_W, ConsignmentLayout.ROW_H, take, List.of(
            Component.literal(name),
            Component.translatable(KEY + "reason." + reasonKey(e.reason())).withColor(0xFFA0A0A0)));
    }

    /** The row to show when the window opens, or when the one on show goes away. */
    private void pickDefaultRow(ConsignmentView v) {
        ConsignmentView.Listing waiting = sell.firstUndecided(v);
        if (waiting != null) sell.pickListing(waiting.id());
        else if (!v.buy().isEmpty()) buy.select(v.buy().get(0).id());
        else sell.pickNew();
    }

    /** "Take all", in the title row, while anything waits to collect (the green rows). */
    private void drawTakeAll(GuiGraphics g, int mouseX, int mouseY) {
        Component takeAll = Component.translatable(KEY + "take_all");
        int w = Math.max(28, font.width(takeAll) + 10);
        ui.button(g, font, leftPos + imageWidth - 7 - w, topPos + 4, takeAll, true, mouseX, mouseY,
            () -> send(ConsignmentAction.COLLECT, ""), List.of());
    }

    /** The reasons the market gives, each with its own text; anything new reads as "returned". */
    static String reasonKey(String reason) {
        return switch (reason) {
            case "sold", "bought", "cancelled", "expired", "not_accepted", "rejected", "withdrawn",
                 "listing_sold", "listing_cancelled", "listing_expired", "refused", "listing_refused" -> reason;
            default -> "other";
        };
    }

    private void drawUnavailable(GuiGraphics g, ConsignmentView v) {
        int x = leftPos + ConsignmentLayout.LIST_X;
        int y = topPos + ConsignmentLayout.LIST_Y + 30;
        Component msg = Component.translatable(games.brennan.dungeontrain.trader.consign.ConsignmentMessages.errorKey(v.status()));
        int w = imageWidth - 2 * ConsignmentLayout.LIST_X;
        int line = 0;
        for (var seq : font.split(msg, w - 8)) {
            g.drawString(font, seq, x + (w - font.width(seq)) / 2, y + line++ * 10, ConsignUi.TEXT_RED, false);
        }
    }

    /**
     * The last action's outcome, for a moment, in the title row: level with the trader's name, over the
     * player card, up to "Take all". A line too long for the room holds still for a second, then scrolls
     * along to its end, and stays up long enough to be read.
     */
    private void drawBannerRow(GuiGraphics g, ConsignmentView v) {
        if (v.message().isEmpty()) return;
        Component text = Component.translatable(v.message());
        int x0 = leftPos + ConsignmentLayout.PANE_X;
        int x1 = v.box().isEmpty() ? leftPos + imageWidth - 7 : takeAllX() - 4;
        int room = Math.max(0, x1 - x0);
        int overflow = Math.max(0, font.width(text) - room);
        long now = Util.getMillis();
        long shown = now - (messageUntil - MESSAGE_MS);
        long scrollMs = overflow == 0 ? 0 : MESSAGE_HOLD_MS + (long) (overflow / MESSAGE_SCROLL_PX_PER_MS);
        if (now >= messageUntil + scrollMs) return;
        int offset = overflow == 0 ? 0
            : (int) Math.min(overflow, Math.max(0, (shown - MESSAGE_HOLD_MS) * MESSAGE_SCROLL_PX_PER_MS));
        int y = topPos + ConsignmentLayout.TITLE_Y;
        g.enableScissor(x0, y - 1, x1, y + 9);
        g.drawString(font, text, x0 - offset, y,
            v.messageOk() ? ConsignUi.TEXT_GREEN : ConsignUi.TEXT_RED, false);
        g.disableScissor();
    }

    private int takeAllX() {
        Component takeAll = Component.translatable(KEY + "take_all");
        return leftPos + imageWidth - 7 - Math.max(28, font.width(takeAll) + 10);
    }

    /**
     * {@code text} centred across {@code w}, flat like vanilla's container labels (a shadow muddies
     * coloured text on the grey). A long line wraps to a second one above, growing upwards into the
     * free space so it never covers the inventory. Every message fits in two.
     */
    private void lines(GuiGraphics g, Component text, int x, int y, int w, int color) {
        List<net.minecraft.util.FormattedCharSequence> rows = font.split(text, w - 6);
        int n = Math.min(2, rows.size());
        int top = y - (n - 1) * 9;
        for (int i = 0; i < n; i++) {
            net.minecraft.util.FormattedCharSequence row = rows.get(i);
            g.drawString(font, row, x + (w - font.width(row)) / 2, top + i * 9, color, false);
        }
    }

    private void drawHoverTooltip(GuiGraphics g, int mouseX, int mouseY) {
        for (ConsignUi.Hot h : topmostFirst()) {
            if (!h.contains(mouseX, mouseY)) continue;
            if (h.item() != null) {
                if (h.tooltip().isEmpty()) {
                    g.renderTooltip(font, h.item(), mouseX, mouseY);
                } else {
                    // The item's own tooltip, then what clicking it does.
                    List<Component> lines = new java.util.ArrayList<>(getTooltipFromItem(minecraft, h.item()));
                    lines.addAll(h.tooltip());
                    g.renderTooltip(font, lines, h.item().getTooltipImage(), h.item(), mouseX, mouseY);
                }
                return;
            }
            if (!h.tooltip().isEmpty()) {
                g.renderComponentTooltip(font, h.tooltip(), mouseX, mouseY);
                return;
            }
        }
    }

    private int itemBookX() {
        return Math.max(2, leftPos - ItemBookPanel.W - 2);
    }

    /** Whether the mouse is over the open item book. */
    private boolean overItemBook(double mx, double my) {
        if (!menu.pane().isNewListing() || !sell.book.isOpen()) return false;
        int x = itemBookX();
        return mx >= x && mx < x + ItemBookPanel.W && my >= topPos && my < topPos + ItemBookPanel.H;
    }

    private boolean insideItemBook(ConsignUi.Hot h) {
        int x = itemBookX();
        return h.x() >= x && h.x() + h.w() <= x + ItemBookPanel.W && h.y() >= topPos && h.y() + h.h() <= topPos + ItemBookPanel.H;
    }

    /** The hot regions, the last drawn (on top) first: where panels overlap, the top one gets the mouse. */
    private List<ConsignUi.Hot> topmostFirst() {
        List<ConsignUi.Hot> out = new java.util.ArrayList<>(ui.hots());
        java.util.Collections.reverse(out);
        return out;
    }

    /** A box over the window (the report reasons) that takes every click. */
    private boolean modal() {
        return report.isOpen();
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (menu.pane().isNewListing()) {
            if (sell.note.charTyped(c)) return true;
            if (sell.book.charTyped(c)) return true;
        }
        return super.charTyped(c, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (menu.pane().isNewListing()) {
            if (sell.note.keyPressed(key)) return true;
            if (sell.book.keyPressed(key)) return true;
        }
        boolean leaving = key == GLFW.GLFW_KEY_ESCAPE
            || (minecraft != null && minecraft.options.keyInventory.matches(key, scan) && !sell.isTyping());
        if (preview.isOpen() && !report.isOpen() && key == GLFW.GLFW_KEY_ESCAPE) {
            // Esc steps out of the shulker box first, one box at a time.
            preview.back();
            return true;
        }
        if (report.isOpen()) {
            // Esc steps through the box (clear, back, close); the inventory key closes it outright.
            if (key == GLFW.GLFW_KEY_ESCAPE) report.keyPressed(key);
            else if (leaving) report.close();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    // ---- input -------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (report.mouseClicked(mouseX, mouseY, button)) return true;
        boolean overBook = overItemBook(mouseX, mouseY);
        for (ConsignUi.Hot h : topmostFirst()) {
            // Where the item book overlaps the window (a narrow screen), only the book takes clicks.
            if (overBook && !insideItemBook(h)) continue;
            if (h.onClick() != null && h.contains(mouseX, mouseY)) {
                if (button == 0) h.onClick().run();
                return true;
            }
        }
        if (overBook) return true;
        // The payment slots are hidden under the open box: a shift-click would move items there out of sight.
        if (preview.isOpen() && menu.pane().isBuy() && hasShiftDown()) return true;
        if (buy.ghostClick(view(), mouseX, mouseY, button)) return true;
        if (!menu.pane().isBuy() && sell.mouseClicked(mouseX, mouseY, button)) return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (modal()) return true;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (modal()) return true;
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int left, int top, int button) {
        return !sell.book.contains(mouseX, mouseY) && super.hasClickedOutside(mouseX, mouseY, left, top, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        if (modal()) return true;
        if (preview.mouseScrolled(mouseX, mouseY, dy)) return true;
        if (!menu.pane().isBuy() && sell.mouseScrolled(mouseX, mouseY, dy)) return true;
        int lx = leftPos + ConsignmentLayout.LIST_X;
        int ly = topPos + ConsignmentLayout.LIST_Y;
        if (mouseX >= lx && mouseX < lx + ConsignmentLayout.LIST_W + 8 && mouseY >= ly
            && mouseY < ly + ConsignmentLayout.LIST_ROWS * ConsignmentLayout.ROW_H) {
            int rows = rowCount(view());
            int max = Math.max(0, rows - ConsignmentLayout.LIST_ROWS);
            listScroll = Math.max(0, Math.min(max, listScroll - (int) Math.signum(dy)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, dx, dy);
    }

}
