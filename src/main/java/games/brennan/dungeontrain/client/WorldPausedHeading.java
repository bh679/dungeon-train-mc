package games.brennan.dungeontrain.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** The "World paused" heading both pause screens draw: a title and its lines on a dark panel. */
final class WorldPausedHeading {

    static final Component TITLE = Component.translatable("gui.dungeontrain.world_paused.title");
    /** Top of the panel. High on the screen, clear of the chat in the bottom left. */
    static final int TOP = 28;
    private static final int PADDING = 8;
    private static final int LINE_GAP = 3;
    private static final int TITLE_GAP = 6;
    private static final int MAX_WIDTH = 300;
    private static final int BACKDROP = 0xC0000000;
    private static final int TITLE_COLOR = 0xFFFFFFFF;
    private static final int TEXT_COLOR = 0xFFE0E0E0;

    private WorldPausedHeading() {}

    private static List<FormattedCharSequence> wrap(Font font, int screenWidth, List<Component> lines) {
        int width = Math.min(MAX_WIDTH, screenWidth - 40);
        List<FormattedCharSequence> out = new ArrayList<>();
        for (Component line : lines) out.addAll(font.split(line, width));
        return out;
    }

    /** The y just under the panel, where a screen puts its button. */
    static int bottom(Font font, int screenWidth, List<Component> lines) {
        int rows = wrap(font, screenWidth, lines).size();
        return TOP + PADDING + font.lineHeight + TITLE_GAP + rows * (font.lineHeight + LINE_GAP) + PADDING;
    }

    static void draw(GuiGraphics graphics, Font font, int screenWidth, List<Component> lines) {
        List<FormattedCharSequence> rows = wrap(font, screenWidth, lines);
        int textWidth = font.width(TITLE);
        for (FormattedCharSequence row : rows) textWidth = Math.max(textWidth, font.width(row));
        int left = (screenWidth - textWidth) / 2 - PADDING;
        graphics.fill(left, TOP, left + textWidth + PADDING * 2, bottom(font, screenWidth, lines), BACKDROP);
        int y = TOP + PADDING;
        graphics.drawCenteredString(font, TITLE, screenWidth / 2, y, TITLE_COLOR);
        y += font.lineHeight + TITLE_GAP;
        for (FormattedCharSequence row : rows) {
            graphics.drawString(font, row, (screenWidth - font.width(row)) / 2, y, TEXT_COLOR, false);
            y += font.lineHeight + LINE_GAP;
        }
    }
}
