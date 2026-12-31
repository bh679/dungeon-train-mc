package games.brennan.dungeontrain.client.archivebot;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One frame of drawing on the archive screen: the amber palette, scaled text, and the click regions
 * the frame lays out (rebuilt every frame, so nothing goes stale when the layout changes).
 */
final class ArchiveCanvas {

    static final int AMBER = 0xFFFFB000;
    static final int MID = 0xFFC98A00;
    static final int DIM = 0xFFA07212;
    static final int SHADOW = 0xFF6B4A00;
    static final int FAINT = 0xFF2A1C05;
    /** A locked program on the home screen: readable, but well back from everything else. */
    static final int LOCKED = 0xFF4A3304;
    static final int CRT = 0xFF140D03;

    /** A clickable rectangle and what it does. */
    record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    final GuiGraphics g;
    final Font font;
    final int mouseX;
    final int mouseY;
    final List<Hit> hits = new ArrayList<>();

    ArchiveCanvas(GuiGraphics g, Font font, int mouseX, int mouseY) {
        this.g = g;
        this.font = font;
        this.mouseX = mouseX;
        this.mouseY = mouseY;
    }

    static String upper(String s) {
        String lang = Minecraft.getInstance().getLanguageManager().getSelected();
        return s.toUpperCase(Locale.forLanguageTag(lang.replace('_', '-')));
    }

    /** Translated, in capitals. */
    static String tr(String key, Object... args) {
        return upper(Component.translatable(key, args).getString());
    }

    int width(String s, float scale) {
        return Math.round(font.width(s) * scale);
    }

    int lineHeight(float scale) {
        return Math.round(font.lineHeight * scale);
    }

    /** Draw {@code s} with its top-left at (x, y), at {@code scale}. */
    void text(String s, int x, int y, float scale, int colour) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, s, 0, 0, colour, false);
        g.pose().popPose();
    }

    /** {@code s} in the font's bold style: a section heading. */
    private static Component bold(String s) {
        return Component.literal(s).withStyle(ChatFormatting.BOLD);
    }

    int boldWidth(String s, float scale) {
        return Math.round(font.width(bold(s)) * scale);
    }

    /** Draw {@code s} in bold with its top-left at (x, y), at {@code scale}. */
    void boldText(String s, int x, int y, float scale, int colour) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, bold(s), 0, 0, colour, false);
        g.pose().popPose();
    }

    void centred(String s, int cx, int y, float scale, int colour) {
        text(s, cx - width(s, scale) / 2, y, scale, colour);
    }

    /** Draw {@code s} centred on {@code cx}, shrunk until it fits {@code maxW}. Returns the scale used. */
    float centredFit(String s, int cx, int y, float scale, int maxW, int colour) {
        float use = fitScale(s, scale, maxW);
        text(s, cx - width(s, use) / 2, y, use, colour);
        return use;
    }

    /** The largest scale up to {@code scale} at which {@code s} fits {@code maxW}. */
    float fitScale(String s, float scale, int maxW) {
        float use = scale;
        while (use > 0.5f && width(s, use) > maxW) use -= 0.05f;
        return use;
    }

    /** Draw {@code s} shrunk until it fits {@code maxW}. Returns the scale used. */
    float fitted(String s, int x, int y, float scale, int maxW, int colour) {
        float use = fitScale(s, scale, maxW);
        text(s, x, y, use, colour);
        return use;
    }

    /** How many lines {@code s} wraps to at {@code scale} in {@code maxW}. */
    int lines(String s, float scale, int maxW) {
        return font.split(Component.literal(s), Math.max(1, Math.round(maxW / scale))).size();
    }

    /** {@code s} wrapped to {@code maxW} at {@code scale}. */
    List<FormattedCharSequence> split(String s, float scale, int maxW) {
        return font.split(Component.literal(s), Math.max(1, Math.round(maxW / scale)));
    }

    /** One wrapped line, centred on {@code cx}. */
    void line(FormattedCharSequence s, int cx, int y, float scale, int colour) {
        g.pose().pushPose();
        g.pose().translate(cx - Math.round(font.width(s) * scale) / 2, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, s, 0, 0, colour, false);
        g.pose().popPose();
    }

    /** A straight line, {@code thick} wide, between two points. */
    void link(double x1, double y1, double x2, double y2, float thick, int colour) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        g.pose().pushPose();
        g.pose().translate(x1, y1, 0);
        g.pose().mulPose(com.mojang.math.Axis.ZP.rotation((float) Math.atan2(dy, dx)));
        g.pose().scale((float) Math.sqrt(dx * dx + dy * dy), thick, 1);
        g.pose().translate(0, -0.5f, 0);
        g.fill(0, 0, 1, 1, colour);
        g.pose().popPose();
    }

    /** Wrap {@code s} to {@code maxW} and draw up to {@code maxLines}. Returns the height used. */
    int wrapped(String s, int x, int y, float scale, int maxW, int maxLines, int colour) {
        List<FormattedCharSequence> lines = font.split(Component.literal(s), Math.max(1, Math.round(maxW / scale)));
        int lh = lineHeight(scale) + 1;
        int n = Math.min(lines.size(), maxLines);
        for (int i = 0; i < n; i++) {
            g.pose().pushPose();
            g.pose().translate(x, y + i * lh, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, lines.get(i), 0, 0, colour, false);
            g.pose().popPose();
        }
        return n * lh;
    }

    void box(int x, int y, int w, int h, int colour) {
        g.renderOutline(x, y, w, h, colour);
    }

    /** A dashed outline, for a program that is ready to unlock. */
    void dashedBox(int x, int y, int w, int h, int colour) {
        for (int i = 0; i < w; i += 4) {
            g.fill(x + i, y, Math.min(x + i + 2, x + w), y + 1, colour);
            g.fill(x + i, y + h - 1, Math.min(x + i + 2, x + w), y + h, colour);
        }
        for (int i = 0; i < h; i += 4) {
            g.fill(x, y + i, x + 1, Math.min(y + i + 2, y + h), colour);
            g.fill(x + w - 1, y + i, x + w, Math.min(y + i + 2, y + h), colour);
        }
    }

    /** How far row {@code dy} (from the top or bottom edge) is pulled in by a corner of radius {@code r}. */
    static int cornerInset(int dy, int r) {
        if (r <= 0 || dy >= r) return 0;
        double d = r - dy - 0.5;
        return (int) Math.round(r - Math.sqrt(Math.max(0, (double) r * r - d * d)));
    }

    /** A filled rectangle with rounded corners of radius {@code r}, drawn row by row. */
    void roundedFill(int x, int y, int w, int h, int r, int colour) {
        int rr = Math.min(r, Math.min(w, h) / 2);
        for (int row = 0; row < h; row++) {
            int in = cornerInset(Math.min(row, h - 1 - row), rr);
            g.fill(x + in, y + row, x + w - in, y + row + 1, colour);
        }
    }

    void fill(int x, int y, int w, int h, int colour) {
        g.fill(x, y, x + w, y + h, colour);
    }

    boolean hovered(int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    void click(int x, int y, int w, int h, Runnable action) {
        hits.add(new Hit(x, y, w, h, action));
    }

    /** A bordered text button; filled when hovered. Returns its width. */
    int button(String label, int x, int y, float scale, Runnable action) {
        int w = width(label, scale) + 8;
        int h = lineHeight(scale) + 4;
        boolean hot = hovered(x, y, w, h);
        if (hot) fill(x, y, w, h, AMBER);
        else box(x, y, w, h, AMBER);
        text(label, x + 4, y + 2, scale, hot ? CRT : AMBER);
        click(x, y, w, h, action);
        return w;
    }
}
