package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkStats;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A small box of text standing on something pointed at in the perk details bar. */
final class HoverBox {

    private static final int PAD = 4, LINE = 10, EDGE_GAP = 2, MAX_TEXT = 190, Z = 300;
    private static final int BG = 0x140A20, EDGE = 0x4A2A86;

    /** This frame's box, held until everything it could stand over is drawn. */
    private static Consumer<GuiGraphics> pending;

    private HoverBox() {}

    /** Draws the box asked for this frame, if any: after the screen's own buttons, which draw late. */
    static void flush(GuiGraphics g) {
        Consumer<GuiGraphics> box = pending;
        pending = null;
        if (box != null) box.accept(g);
    }

    /**
     * Asks for a box this frame ({@link #flush}): {@code title}, then {@code value} when there is one, then {@code lines} wrapped, in a box centred on
     * {@code cx} with its foot at {@code bottom}, kept within {@code screenW}.
     */
    static void show(Font font, Component title, PerkStats.Value value, List<Component> lines, int cx, int bottom,
                     int screenW, int a) {
        pending = g -> draw(g, font, title, value, lines, cx, bottom, screenW, a);
    }

    private static void draw(GuiGraphics g, Font font, Component title, PerkStats.Value value, List<Component> lines,
                             int cx, int bottom, int screenW, int a) {
        int room = Math.min(MAX_TEXT, screenW - (EDGE_GAP + PAD) * 2);
        List<FormattedCharSequence> text = new ArrayList<>();
        for (Component line : lines) text.addAll(font.split(line, room));
        int w = Math.max(font.width(title), value == null ? 0 : StatChips.valueWidth(font, value));
        for (FormattedCharSequence line : text) w = Math.max(w, font.width(line));
        w += PAD * 2;
        int h = PAD * 2 - 1 + LINE * (1 + (value == null ? 0 : 1) + text.size()) - 1;
        int x = Math.max(EDGE_GAP, Math.min(cx - w / 2, screenW - EDGE_GAP - w)), y = Math.max(EDGE_GAP, bottom - h);
        int fg = (a << 24) | (SkyPalette.FG & 0xFFFFFF), muted = (a << 24) | (SkyPalette.MUTED & 0xFFFFFF);
        g.pose().pushPose();
        g.pose().translate(0, 0, Z);
        g.fill(x, y, x + w, y + h, (a << 24) | BG);
        g.renderOutline(x, y, w, h, (a << 24) | EDGE);
        int ty = y + PAD;
        g.drawString(font, title, x + PAD, ty, fg, false);
        ty += LINE;
        if (value != null) {
            StatChips.drawValue(g, font, value, x + PAD, ty, fg);
            ty += LINE;
        }
        for (FormattedCharSequence line : text) {
            g.drawString(font, line, x + PAD, ty, muted, false);
            ty += LINE;
        }
        g.pose().popPose();
    }
}
