package games.brennan.dungeontrain.client.engine;

import games.brennan.dungeontrain.client.PlayerFaces;
import games.brennan.dungeontrain.train.visits.LogbookEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;

/**
 * The Logbook beside the Drifting Engine Block's window: everyone who has been aboard the carriage, oldest
 * first, opening on the newest. Each visit is a head, a name, the coal they added and the day, over one
 * short sentence.
 *
 * <p>It sits to the right of the window, over any backpack slots there. Where a centred window leaves too
 * little room on that side, the window moves left while the Logbook is open, as it does for a recipe book.</p>
 */
public final class LogbookPanel {

    private static final int WIDTH = 176, GAP = 2, SCREEN_EDGE = 2;
    private static final int PAD = 6, TITLE_H = 12, INSET_PAD = 4, LINE_H = 10, ROW_GAP = 4;
    private static final int FACE = 8, FACE_GAP = 3, SCROLLBAR_W = 4, THUMB_MIN = 12, WHEEL_STEP = 24;
    /** Window corners on the texture, and the plain grey between them. */
    private static final int CORNER = 4, PLAIN = 6;
    /** Above the items in slots underneath (z 250 to 300), below the stack in the player's hand (382) and tooltips. */
    private static final int Z = 310;

    private static final int TITLE = 0x404040, INSET = 0xFF2C2C2C, INSET_DARK = 0xFF373737, INSET_LIGHT = 0xFFFFFFFF;
    private static final int NAME = 0xFFFAC775, TEXT = 0xFFD1D1D1, DATE = 0xFFB3B3B3, FUEL = 0xFFFFFFFF;
    private static final int TRACK = 0xFF1A1A1A, THUMB = 0xFF8B8B8B;

    /** One visit laid out for the current width; {@code y} counts from the top of the list. */
    private record Row(LogbookEntry entry, FormattedCharSequence who, String date, List<FormattedCharSequence> sentence, int y, int height) {}

    private final ResourceLocation window;
    private final List<LogbookEntry> entries;
    private final ItemStack coal = new ItemStack(Items.COAL);
    private boolean open;
    private List<Row> rows = List.of();
    private int x, y, width, height;
    private int contentHeight;
    /** Pixels scrolled from the top; -1 until first laid out, which starts at the newest. */
    private double scroll = -1;
    private boolean dragging;

    /** @param window the engine screen's texture, whose frame the panel borrows so resource packs reach it too */
    public LogbookPanel(ResourceLocation window, List<LogbookEntry> entries, boolean open) {
        this.window = window;
        this.entries = entries;
        this.open = open;
    }

    public boolean isOpen() { return open; }

    public void toggle() {
        open = !open;
        dragging = false;
    }

    /**
     * Where the window's left edge goes on a screen {@code screenWidth} wide: in the middle, unless the open
     * Logbook would not fit beside it there. Then the two are centred together. Pure.
     */
    static int windowLeft(boolean open, int windowWidth, int screenWidth) {
        int centred = (screenWidth - windowWidth) / 2;
        if (!open || centred + windowWidth + GAP + WIDTH + SCREEN_EDGE <= screenWidth) return centred;
        return Math.max(SCREEN_EDGE, (screenWidth - windowWidth - GAP - WIDTH) / 2);
    }

    public int windowLeft(int windowWidth, int screenWidth) {
        return windowLeft(open, windowWidth, screenWidth);
    }

    /** Place the panel beside the window at ({@code left}, {@code top}) on a screen {@code screenWidth} wide. */
    public void layout(Font font, int left, int top, int windowWidth, int windowHeight, int screenWidth) {
        x = left + windowWidth + GAP;
        y = top;
        width = Math.min(WIDTH, screenWidth - SCREEN_EDGE - x);
        height = windowHeight;
        rows = rows(font);
        contentHeight = rows.isEmpty() ? 0 : rows.getLast().y() + rows.getLast().height();
        scroll = scroll < 0 ? maxScroll() : Mth.clamp(scroll, 0, maxScroll());
    }

    private List<Row> rows(Font font) {
        List<Row> out = new ArrayList<>(entries.size());
        int textWidth = listWidth() - FACE - FACE_GAP;
        int at = 0;
        for (LogbookEntry e : entries) {
            int fuelWidth = e.fuel() > 0 ? FACE_GAP + FACE + 1 + font.width(Integer.toString(e.fuel())) : 0;
            int forNameAndDate = textWidth - fuelWidth - FACE_GAP;
            Component who = VisitText.who(e);
            // The day in words when it fits beside the name, in figures when it does not, and only then a cut name.
            String date = VisitText.date(e.ts(), FormatStyle.MEDIUM);
            if (font.width(who) + font.width(date) > forNameAndDate) date = VisitText.date(e.ts(), FormatStyle.SHORT);
            int nameWidth = Math.max(0, forNameAndDate - font.width(date));
            List<FormattedCharSequence> sentence = font.split(VisitText.sentence(e.sentence()), textWidth);
            int h = LINE_H * (1 + sentence.size());
            out.add(new Row(e, cut(font, who, nameWidth), date, sentence, at, h));
            at += h + ROW_GAP;
        }
        return List.copyOf(out);
    }

    private static FormattedCharSequence cut(Font font, Component text, int width) {
        if (font.width(text) <= width) return text.getVisualOrderText();
        return Component.literal(font.plainSubstrByWidth(text.getString(), Math.max(0, width - font.width("..."))) + "...").getVisualOrderText();
    }

    // ---- the list's box inside the panel ----

    private int insetTop() { return y + PAD + TITLE_H; }
    private int insetBottom() { return y + height - PAD; }
    private int listLeft() { return x + PAD + INSET_PAD; }
    private int listTop() { return insetTop() + INSET_PAD; }
    private int listHeight() { return insetBottom() - INSET_PAD - listTop(); }
    private int listWidth() { return width - 2 * (PAD + INSET_PAD) - SCROLLBAR_W - 1; }
    private int barLeft() { return x + width - PAD - 1 - SCROLLBAR_W; }
    private int maxScroll() { return Math.max(0, contentHeight - listHeight()); }

    private int thumbHeight() {
        return Math.max(THUMB_MIN, listHeight() * listHeight() / Math.max(1, contentHeight));
    }

    // ---- mouse ----

    public boolean contains(double mouseX, double mouseY) {
        return open && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    /** What the panel covers, nothing while it is closed. */
    public List<Rect2i> area() {
        return open ? List.of(new Rect2i(x, y, width, height)) : List.of();
    }

    public void scroll(double notches) {
        scroll = Mth.clamp(scroll - notches * WHEEL_STEP, 0, maxScroll());
    }

    public void press(double mouseX, double mouseY, int button) {
        dragging = button == 0 && maxScroll() > 0 && mouseX >= barLeft() - 1 && mouseY >= listTop() && mouseY < listTop() + listHeight();
        drag(mouseY);
    }

    /** Move the thumb to the mouse while it is held; whether it was. */
    public boolean drag(double mouseY) {
        if (!dragging) return false;
        double travel = Math.max(1, listHeight() - thumbHeight());
        scroll = Mth.clamp((mouseY - listTop() - thumbHeight() / 2.0) / travel, 0, 1) * maxScroll();
        return true;
    }

    public boolean release() {
        boolean was = dragging;
        dragging = false;
        return was;
    }

    // ---- drawing ----

    public void render(GuiGraphics graphics, Font font) {
        if (!open) return;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, Z);
        frame(graphics);
        graphics.drawString(font, Component.translatable("gui.dungeontrain.logbook"), x + PAD + 2, y + PAD, TITLE, false);
        int left = x + PAD, right = x + width - PAD, top = insetTop(), bottom = insetBottom();
        graphics.fill(left, top, right, bottom, INSET_DARK);
        graphics.fill(left + 1, top + 1, right, bottom, INSET_LIGHT);
        graphics.fill(left + 1, top + 1, right - 1, bottom - 1, INSET);
        graphics.enableScissor(left + 1, listTop(), right - 1, listTop() + listHeight());
        int offset = listTop() - (int) Math.round(scroll);
        for (Row row : rows) {
            int at = offset + row.y();
            if (at + row.height() > listTop() && at < listTop() + listHeight()) drawRow(graphics, font, row, at);
        }
        graphics.disableScissor();
        if (rows.isEmpty()) {
            graphics.drawWordWrap(font, Component.translatable("gui.dungeontrain.logbook.empty"), listLeft(), listTop(), listWidth(), TEXT);
        }
        if (maxScroll() > 0) {
            int thumbTop = listTop() + (int) Math.round((listHeight() - thumbHeight()) * (scroll / maxScroll()));
            graphics.fill(barLeft(), listTop(), barLeft() + SCROLLBAR_W, listTop() + listHeight(), TRACK);
            graphics.fill(barLeft(), thumbTop, barLeft() + SCROLLBAR_W, thumbTop + thumbHeight(), THUMB);
        }
        graphics.pose().popPose();
    }

    private void drawRow(GuiGraphics graphics, Font font, Row row, int at) {
        LogbookEntry e = row.entry();
        String faceOf = e.mine() ? Minecraft.getInstance().getUser().getName() : e.name();
        // Nobody to show a face for: the space stays, so the names line up.
        if (!faceOf.isEmpty()) PlayerFaceRenderer.draw(graphics, PlayerFaces.skin(faceOf), listLeft(), at, FACE);
        int textLeft = listLeft() + FACE + FACE_GAP;
        graphics.drawString(font, row.who(), textLeft, at, NAME, false);
        if (e.fuel() > 0) {
            int coalLeft = textLeft + font.width(row.who()) + FACE_GAP;
            graphics.pose().pushPose();
            graphics.pose().translate(coalLeft, at, 0);
            graphics.pose().scale(FACE / 16f, FACE / 16f, 0.01f); // flat, or the item would rise above the player's own stack
            graphics.renderFakeItem(coal, 0, 0);
            graphics.pose().popPose();
            graphics.drawString(font, Integer.toString(e.fuel()), coalLeft + FACE + 1, at, FUEL, false);
        }
        graphics.drawString(font, row.date(), listLeft() + listWidth() - font.width(row.date()), at, DATE, false);
        for (int i = 0; i < row.sentence().size(); i++) {
            graphics.drawString(font, row.sentence().get(i), textLeft, at + LINE_H * (i + 1), TEXT, false);
        }
    }

    /** The engine window's own frame, stretched to the panel's size: its corners, its edges and its plain grey. */
    private void frame(GuiGraphics graphics) {
        int[] atX = {x, x + CORNER, x + width - CORNER}, w = {CORNER, width - 2 * CORNER, CORNER};
        int[] atY = {y, y + CORNER, y + height - CORNER}, h = {CORNER, height - 2 * CORNER, CORNER};
        int[] u = {0, PLAIN, 176 - CORNER}, v = {0, PLAIN, 186 - CORNER};
        for (int col = 0; col < 3; col++) {
            for (int row = 0; row < 3; row++) {
                graphics.blit(window, atX[col], atY[row], w[col], h[row], u[col], v[row],
                        col == 1 ? 1 : CORNER, row == 1 ? 1 : CORNER, 256, 256);
            }
        }
    }
}
