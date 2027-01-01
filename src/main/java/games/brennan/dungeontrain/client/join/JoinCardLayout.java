package games.brennan.dungeontrain.client.join;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * The shared look of the join cards and the LAN run cards ({@code client/nap/party}): one centred dark panel, a title, wrapped lines of text and a
 * row of buttons along the bottom. Sized to the window, so nothing runs off a small one.
 */
public final class JoinCardLayout {

    static final int MAX_WIDTH = 300;
    static final int MARGIN = 16;
    static final int PAD = 12;
    public static final int LINE = 11;
    public static final int GAP = 8;
    public static final int BUTTON_H = 20;

    public static final int WHITE = 0xFFFFFFFF;
    public static final int GREY = 0xFFA0A0A0;
    public static final int GREEN = 0xFF55FF55;
    private static final int PANEL = 0xE0101018;
    private static final int BORDER = 0xFF5A5A6E;

    /** One wrapped run of text in one colour, with the gap that follows it. */
    private record Block(List<FormattedCharSequence> lines, int color, int indent, String marker, int gapAfter) {}

    private final Font font;
    private final int width;
    private final List<Block> blocks = new ArrayList<>();
    private int textHeight;
    private int x;
    private int y;
    private int height;

    public JoinCardLayout(Font font, int screenWidth) {
        this.font = font;
        this.width = Math.min(MAX_WIDTH, screenWidth - 2 * MARGIN);
    }

    public int innerWidth() {
        return width - 2 * PAD;
    }

    public JoinCardLayout text(Component text, int color) {
        return add(text, color, 0, null, GAP);
    }

    /** A line with a green tick in front, set close to the next one. */
    JoinCardLayout ticked(Component text) {
        return add(text, WHITE, 12, "\u2714", 2);
    }

    JoinCardLayout gap() {
        textHeight += GAP - 2;
        return this;
    }

    private JoinCardLayout add(Component text, int color, int indent, String marker, int gapAfter) {
        List<FormattedCharSequence> lines = font.split(text, innerWidth() - indent);
        blocks.add(new Block(lines, color, indent, marker, gapAfter));
        textHeight += lines.size() * LINE + gapAfter;
        return this;
    }

    /** Centre the card, leaving {@code extra} pixels between the text and the buttons for widgets. */
    public void place(int screenWidth, int screenHeight, int extra) {
        height = PAD + LINE + GAP + textHeight + extra + BUTTON_H + PAD;
        x = (screenWidth - width) / 2;
        y = Math.max(4, (screenHeight - height) / 2);
    }

    public int left() {
        return x + PAD;
    }

    /** Where widgets placed between the text and the buttons start. */
    int widgetsY() {
        return y + PAD + LINE + GAP + textHeight;
    }

    public int buttonY() {
        return y + height - PAD - BUTTON_H;
    }

    public void render(GuiGraphics g, Component title) {
        g.fill(x - 1, y - 1, x + width + 1, y + height + 1, BORDER);
        g.fill(x, y, x + width, y + height, PANEL);
        g.drawCenteredString(font, title, x + width / 2, y + PAD, WHITE);
        int lineY = y + PAD + LINE + GAP;
        for (Block block : blocks) {
            if (block.marker() != null) g.drawString(font, block.marker(), left(), lineY, GREEN, false);
            for (FormattedCharSequence line : block.lines()) {
                g.drawString(font, line, left() + block.indent(), lineY, block.color(), false);
                lineY += LINE;
            }
            lineY += block.gapAfter();
        }
    }
}
