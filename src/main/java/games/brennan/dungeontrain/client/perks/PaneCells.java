package games.brennan.dungeontrain.client.perks;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * What the perks' second screens ({@link PerkPane}) are drawn from: an icon with its name and a value, beside
 * it in rows or under it in columns, and the box that opens over one when it is pointed at.
 */
final class PaneCells {

    /** A picture drawn {@code size} square; {@code lit} false draws it dark. */
    @FunctionalInterface
    interface Icon {
        void draw(GuiGraphics g, int x, int y, int size, boolean lit, int a);
    }

    /** {@code tip} is shown when pointed at, under the name when the name has no room; empty for none. */
    record Cell(Icon icon, Component name, Component value, boolean lit, boolean struck, List<Component> tip) {}

    private static final float SMALL = 0.75F;
    /** Names needing more shrinking than this are left to the tip instead. */
    private static final float MIN_NAME = 0.55F;
    private static final int GREY = 0x5A5A6E;
    private static final int ROW_TOP = 17, ROW = 18, ICON = 16, TEXT_GAP = 3;
    static final int TIP_PAD = 3;
    private static final int TIP_BG = 0x140A20, TIP_EDGE = 0x4A2A86, TIP_W = 210, MARK_BG = 0x2A2F55;
    private static final float DARK = 0.3F;

    private PaneCells() {}

    static Icon item(Item item) {
        return (g, x, y, size, lit, a) -> {
            if (!lit) g.setColor(DARK, DARK, DARK, 1F);
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(size / 16F, size / 16F, 1F);
            g.renderItem(new ItemStack(item), 0, 0);
            g.pose().popPose();
            if (!lit) g.setColor(1F, 1F, 1F, 1F);
        };
    }

    /** Rows of {@code columns} cells under the screen's title, each icon with its name and value beside it. */
    static void beside(GuiGraphics g, Font font, List<Cell> cells, int columns, PerkPane.Area area, int colour, int a,
                       double mx, double my) {
        int cellW = Math.max(1, (area.right() - area.x()) / columns), room = cellW - ICON - TEXT_GAP * 2;
        boolean names = cells.stream().allMatch(c -> font.width(c.name()) * MIN_NAME <= room);
        Cell pointed = null;
        int px = 0;
        for (int i = 0; i < cells.size(); i++) {
            Cell c = cells.get(i);
            int x = area.x() + i % columns * cellW, y = area.top() + ROW_TOP + i / columns * ROW;
            if (mx >= x - 1 && mx < x - 1 + cellW && my >= y - 1 && my < y - 1 + ROW) {
                pointed = c;
                px = x;
                if (!tip(c, names).isEmpty()) g.fill(x - 1, y - 1, x + cellW - 2, y - 1 + ROW, (a << 24) | MARK_BG);
            }
            c.icon().draw(g, x, y, ICON, c.lit(), a);
            int tx = x + ICON + TEXT_GAP;
            if (names) text(g, font, c.name(), tx, y, room, SMALL, false, nameColour(c, a), c.struck());
            text(g, font, c.value(), tx, names ? y + 8 : y + 4, room, SMALL, false, valueColour(c, colour, a), false);
        }
        if (pointed != null) renderTip(g, font, tip(pointed, names), px, area.top() + ROW_TOP - TIP_PAD, area.right(), a);
    }

    /** One column a cell between {@code left} and {@code right}: a large icon over its name and value. */
    static void over(GuiGraphics g, Font font, List<Cell> cells, int left, int right, int iconY, int size, int nameY,
                     PerkPane.Area area, int colour, int a, double mx, double my) {
        int cellW = Math.max(1, (right - left) / cells.size()), room = cellW - 4;
        boolean names = cells.stream().allMatch(c -> font.width(c.name()) * MIN_NAME <= room);
        Cell pointed = null;
        int px = 0;
        for (int i = 0; i < cells.size(); i++) {
            Cell c = cells.get(i);
            int x = left + i * cellW, cx = x + cellW / 2, s = Math.min(size, cellW);
            if (mx >= x && mx < x + cellW && my >= iconY && my < area.top() + PerkDetailsBar.HEIGHT) {
                pointed = c;
                px = x;
            }
            c.icon().draw(g, cx - s / 2, iconY + (size - s) / 2, s, c.lit(), a);
            if (names) text(g, font, c.name(), cx, nameY, room, SMALL, true, nameColour(c, a), c.struck());
            text(g, font, c.value(), cx, names ? nameY + 8 : nameY + 4, room, SMALL, true, valueColour(c, colour, a), false);
        }
        if (pointed != null) renderTip(g, font, tip(pointed, names), px, area.top() - TIP_PAD, area.right(), a);
    }

    private static List<Component> tip(Cell c, boolean names) {
        if (names) return c.tip();
        List<Component> out = new ArrayList<>();
        out.add(c.name());
        out.addAll(c.tip());
        return out;
    }

    private static int nameColour(Cell c, int a) {
        return (a << 24) | ((c.lit() ? SkyPalette.FG : GREY) & 0xFFFFFF);
    }

    private static int valueColour(Cell c, int colour, int a) {
        return (a << 24) | ((c.lit() ? colour : GREY) & 0xFFFFFF);
    }

    /** {@code text} at {@code scale}, or smaller when {@code room} needs it; from {@code x}, or centred on it. */
    static void text(GuiGraphics g, Font font, Component text, int x, int y, int room, float scale, boolean centred,
                     int colour, boolean struck) {
        int w = font.width(text);
        float s = w * scale <= room ? scale : Math.max(0.1F, room / (float) w);
        fit(g, centred ? x - w * s / 2F : x, y + font.lineHeight * (scale - s) / 2F, s, () -> {
            g.drawString(font, text, 0, 0, colour, false);
            if (struck) g.fill(0, 3, w, 4, colour);
        });
    }

    static void fit(GuiGraphics g, float x, float y, float scale, Runnable content) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1F);
        content.run();
        g.pose().popPose();
    }

    /** The box for something pointed at: {@code w} by {@code h} with its foot at {@code bottom}, from {@code x} but within {@code right}. */
    static void box(GuiGraphics g, int x, int bottom, int right, int w, int h, int a, TipContent content) {
        int bx = Math.max(2, Math.min(x, right - w)), by = bottom - h;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(bx, by, bx + w, by + h, ((int) (a * 0.96) << 24) | TIP_BG);
        g.renderOutline(bx, by, w, h, (a << 24) | TIP_EDGE);
        content.draw(bx + TIP_PAD, by + TIP_PAD);
        g.pose().popPose();
    }

    @FunctionalInterface
    interface TipContent {
        void draw(int x, int y);
    }

    private static void renderTip(GuiGraphics g, Font font, List<Component> lines, int x, int bottom, int right, int a) {
        if (lines.isEmpty()) return;
        var wrapped = lines.stream().flatMap(l -> font.split(l, TIP_W).stream()).toList();
        int w = wrapped.stream().mapToInt(font::width).max().orElse(0) + TIP_PAD * 2 + 2;
        int h = wrapped.size() * (font.lineHeight + 1) + TIP_PAD * 2;
        box(g, x, bottom, right, w, h, a, (tx, ty) -> {
            for (int i = 0; i < wrapped.size(); i++) {
                g.drawString(font, wrapped.get(i), tx + 1, ty + 1 + i * (font.lineHeight + 1), (a << 24) | (SkyPalette.FG & 0xFFFFFF), false);
            }
        });
    }
}
