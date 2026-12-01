package games.brennan.dungeontrain.client.report;

import games.brennan.dungeontrain.client.menu.DarkTintedButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The one "why are you reporting this?" box every reason-picking report uses: a dark panel over the
 * host screen with a gold title, a row per reason, and Cancel (Back on an inner page) and Report along
 * the bottom.
 *
 * <p>It is not a screen of its own: opening one would close the host (a found photo burns when it closes,
 * the Riding Trader's window would drop its menu). The host owns an instance and forwards
 * {@link #render}, {@link #mouseClicked} and {@link #keyPressed} to it, and swallows every other input
 * while {@link #isOpen()}.</p>
 *
 * <p>Clicking a reason selects it (outlined) and lights Report, which stays greyed until then. Report
 * closes the box and hands the reason's wire string to the caller; nothing is sent before that. A
 * {@link ReportReason.Page} row opens its page; Back, in Cancel's place there, returns. Esc clears the selection, then steps
 * back, then closes. A click off every button clears the selection.</p>
 */
public final class ReportReasonPicker {

    private static final int PANEL_WIDTH = 220;
    private static final int PANEL_PAD = 8;
    private static final int ROW_HEIGHT = 16;
    private static final int MIN_ROW_HEIGHT = 11;
    private static final int ROW_GAP = 2;
    private static final int TITLE_HEIGHT = 14;
    private static final int FOOTER_GAP = 6;
    private static final int FOOTER_WIDTH = 60;
    private static final int FOOTER_SPACING = 4;
    private static final int SCREEN_MARGIN = 2;
    private static final int Z = 400;
    private static final int COLOR_DIM = 0xA0000000;
    private static final int COLOR_PANEL = 0xF0100A06;
    private static final int COLOR_PANEL_EDGE = 0xFF6B4A1E;
    private static final int COLOR_TITLE = 0xFFE7C77B;
    private static final int COLOR_SELECTED = 0xFFFFD45E;
    /** Report button tint over the vanilla sprite: a clear red that survives its shading. */
    private static final float SEND_TINT_R = 1.6F;
    private static final float SEND_TINT_G = 0.45F;
    private static final float SEND_TINT_B = 0.45F;

    // --- render thread only ---
    @Nullable private Component rootTitle;
    private List<ReportReason> root = List.of();
    @Nullable private Consumer<String> onSend;
    /** Pages opened from the root, innermost last. */
    private List<ReportReason.Page> path = List.of();
    @Nullable private String armed;

    private List<Button> buttons = List.of();
    @Nullable private Button selectedRow;
    @Nullable private Button sendButton;
    private boolean dirty;
    private int screenWidth;
    private int screenHeight;
    private int panelLeft;
    private int panelTop;
    private int panelHeight;

    /** Show the box with {@code reasons} under {@code title}; {@code onSend} gets the picked reason's wire string. */
    public void open(Component title, List<ReportReason> reasons, Consumer<String> onSend) {
        if (reasons.isEmpty()) throw new IllegalArgumentException("a report picker needs at least one reason");
        this.rootTitle = title;
        this.root = List.copyOf(reasons);
        this.onSend = onSend;
        this.path = List.of();
        this.armed = null;
        this.dirty = true;
    }

    public void close() {
        rootTitle = null;
        root = List.of();
        onSend = null;
        path = List.of();
        armed = null;
        buttons = List.of();
        selectedRow = null;
        sendButton = null;
    }

    public boolean isOpen() {
        return rootTitle != null;
    }

    /** Draw over the host, which is {@code width} by {@code height}. Call after the host has drawn itself. */
    public void render(GuiGraphics g, int width, int height, int mouseX, int mouseY, float partialTick) {
        if (!isOpen()) return;
        if (dirty || width != screenWidth || height != screenHeight) {
            screenWidth = width;
            screenHeight = height;
            build();
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, Z);
        g.fill(0, 0, width, height, COLOR_DIM);
        g.fill(panelLeft - 1, panelTop - 1, panelLeft + PANEL_WIDTH + 1, panelTop + panelHeight + 1, COLOR_PANEL_EDGE);
        g.fill(panelLeft, panelTop, panelLeft + PANEL_WIDTH, panelTop + panelHeight, COLOR_PANEL);
        g.drawCenteredString(Minecraft.getInstance().font, title(), panelLeft + PANEL_WIDTH / 2,
            panelTop + PANEL_PAD, COLOR_TITLE);
        for (Button b : buttons) b.render(g, mouseX, mouseY, partialTick);
        if (selectedRow != null) outline(g, selectedRow);
        if (sendButton != null && armed != null) outline(g, sendButton);
        g.pose().popPose();
    }

    /** Takes every click while open; a click off every button clears the selection. */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!isOpen()) return false;
        for (Button b : List.copyOf(buttons)) {
            if (b.mouseClicked(mouseX, mouseY, button)) {
                if (dirty && isOpen()) build();
                return true;
            }
        }
        if (armed != null) {
            armed = null;
            build();
        }
        return true;
    }

    /** Takes every key while open. Esc clears the selection, then steps back, then closes. */
    public boolean keyPressed(int key) {
        if (!isOpen()) return false;
        if (key != GLFW.GLFW_KEY_ESCAPE) return true;
        if (armed != null) {
            armed = null;
        } else if (!path.isEmpty()) {
            path = path.subList(0, path.size() - 1);
        } else {
            close();
            return true;
        }
        build();
        return true;
    }

    private Component title() {
        return path.isEmpty() ? rootTitle : path.get(path.size() - 1).title();
    }

    private List<ReportReason> page() {
        return path.isEmpty() ? root : path.get(path.size() - 1).children();
    }

    private void openPage(ReportReason.Page page) {
        List<ReportReason.Page> next = new ArrayList<>(path);
        next.add(page);
        path = List.copyOf(next);
        armed = null;
        dirty = true;
    }

    private void back() {
        if (!path.isEmpty()) path = path.subList(0, path.size() - 1);
        armed = null;
        dirty = true;
    }

    private void arm(String wire) {
        armed = wire;
        dirty = true;
    }

    private void send() {
        String reason = armed;
        Consumer<String> sink = onSend;
        if (reason == null || sink == null) return;
        close();
        sink.accept(reason);
    }

    /** Row height that lets the page fit the screen: full height when it can, squeezed when it can't. */
    private int rowHeight(int rowCount) {
        int fixed = 2 * PANEL_PAD + TITLE_HEIGHT + FOOTER_GAP + rowCount * ROW_GAP;
        int fit = (screenHeight - 2 * SCREEN_MARGIN - fixed) / (rowCount + 1);
        return Math.max(MIN_ROW_HEIGHT, Math.min(ROW_HEIGHT, fit));
    }

    /** Lay out the current page's buttons, centred on the screen. */
    private void build() {
        dirty = false;
        List<ReportReason> rows = page();
        int rowH = rowHeight(rows.size());
        int listHeight = rows.size() * (rowH + ROW_GAP) - ROW_GAP;
        panelHeight = PANEL_PAD + TITLE_HEIGHT + listHeight + FOOTER_GAP + rowH + PANEL_PAD;
        panelLeft = (screenWidth - PANEL_WIDTH) / 2;
        panelTop = Math.max(SCREEN_MARGIN, (screenHeight - panelHeight) / 2);
        int x = panelLeft + PANEL_PAD;
        int w = PANEL_WIDTH - 2 * PANEL_PAD;
        int y = panelTop + PANEL_PAD + TITLE_HEIGHT;
        List<Button> next = new ArrayList<>();
        selectedRow = null;
        for (ReportReason reason : rows) {
            next.add(row(x, y, w, rowH, reason));
            y += rowH + ROW_GAP;
        }
        y += FOOTER_GAP - ROW_GAP;
        int sendX = x + w - FOOTER_WIDTH;
        int leaveX = sendX - FOOTER_SPACING - FOOTER_WIDTH;
        // One way out beside Report: Back on an inner page, Cancel on the first.
        next.add(path.isEmpty()
            ? new DarkTintedButton(leaveX, y, FOOTER_WIDTH, rowH,
                Component.translatable("gui.dungeontrain.photo_report.cancel"), b -> close())
            : new DarkTintedButton(leaveX, y, FOOTER_WIDTH, rowH,
                Component.translatable("gui.dungeontrain.photo_report.back"), b -> back()));
        Component sendLabel = Component.translatable("gui.dungeontrain.photo_report.send");
        DarkTintedButton report = armed != null
            ? new DarkTintedButton(sendX, y, FOOTER_WIDTH, rowH, sendLabel, b -> send(),
                SEND_TINT_R, SEND_TINT_G, SEND_TINT_B).withStrongHover()
            : new DarkTintedButton(sendX, y, FOOTER_WIDTH, rowH, sendLabel, b -> send());
        report.active = armed != null;
        sendButton = report;
        next.add(report);
        buttons = List.copyOf(next);
    }

    private Button row(int x, int y, int w, int h, ReportReason reason) {
        if (reason instanceof ReportReason.Page page) {
            return new DarkTintedButton(x, y, w, h, page.label().copy().append(" >"), b -> openPage(page));
        }
        ReportReason.Leaf leaf = (ReportReason.Leaf) reason;
        Button row = new DarkTintedButton(x, y, w, h, leaf.label(), b -> arm(leaf.wire()));
        if (leaf.wire().equals(armed)) selectedRow = row;
        return row;
    }

    /** A 1px frame just outside {@code b}. */
    private static void outline(GuiGraphics g, Button b) {
        int x0 = b.getX() - 1;
        int y0 = b.getY() - 1;
        int x1 = b.getX() + b.getWidth() + 1;
        int y1 = b.getY() + b.getHeight() + 1;
        g.fill(x0, y0, x1, y0 + 1, COLOR_SELECTED);
        g.fill(x0, y1 - 1, x1, y1, COLOR_SELECTED);
        g.fill(x0, y0, x0 + 1, y1, COLOR_SELECTED);
        g.fill(x1 - 1, y0, x1, y1, COLOR_SELECTED);
    }
}
