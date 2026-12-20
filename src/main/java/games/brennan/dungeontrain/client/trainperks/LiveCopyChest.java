package games.brennan.dungeontrain.client.trainperks;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;

/** One Ender Chest on {@link LiveCopyScreen}: its title and slots like the game's own screen, a caption below. */
@OnlyIn(Dist.CLIENT)
final class LiveCopyChest {

    private static final int COLUMNS = 9;
    private static final int ROWS = 3;
    private static final int SLOT = 18;
    private static final int PAD = 5;
    private static final int TITLE_H = 11;
    private static final int CAPTION_GAP = 3;
    static final int WIDTH = COLUMNS * SLOT + 2 * PAD;
    static final int BOX_H = TITLE_H + ROWS * SLOT + 2 * PAD;

    private static final int PANEL = 0xFFC6C6C6;
    private static final int BLACK = 0xFF000000;
    private static final int GREEN = 0xFF7FD97F;
    private static final int TITLE = 0xFF404040;
    private static final int SLOT_BG = 0xFF8B8B8B;
    private static final int SLOT_CHANGED = 0xFF7FA67F;
    private static final int SLOT_DARK = 0xFF373737;
    private static final int SLOT_LIGHT = 0xFFFFFFFF;

    private final Font font;
    private final Component title;
    private final int x;
    private final int y;

    LiveCopyChest(Font font, Component title, int x, int y) {
        this.font = font;
        this.title = title;
        this.x = x;
        this.y = y;
    }

    /** The height of a chest whose caption is the tallest of {@code captions}, so it never moves between them. */
    static int height(Font font, Component... captions) {
        int lines = 1;
        for (Component caption : captions) lines = Math.max(lines, font.split(caption, WIDTH).size());
        return BOX_H + CAPTION_GAP + lines * font.lineHeight;
    }

    /** @param changed previewing new contents: the frame and the filled slots turn green */
    void render(GuiGraphics g, List<ItemStack> items, boolean changed, Component caption, int captionColour) {
        int edge = changed ? GREEN : BLACK;
        g.fill(x, y, x + WIDTH, y + BOX_H, PANEL);
        g.renderOutline(x, y, WIDTH, BOX_H, edge);
        FormattedCharSequence name = font.split(title, WIDTH - 2 * PAD).getFirst();
        g.drawString(font, name, x + PAD, y + PAD, TITLE, false);
        for (int i = 0; i < COLUMNS * ROWS; i++) {
            ItemStack stack = i < items.size() ? items.get(i) : ItemStack.EMPTY;
            slot(g, x + PAD + i % COLUMNS * SLOT, y + PAD + TITLE_H + i / COLUMNS * SLOT, stack, changed);
        }
        int lineY = y + BOX_H + CAPTION_GAP;
        for (FormattedCharSequence line : font.split(caption, WIDTH)) {
            g.drawCenteredString(font, line, x + WIDTH / 2, lineY, captionColour);
            lineY += font.lineHeight;
        }
    }

    private void slot(GuiGraphics g, int sx, int sy, ItemStack stack, boolean changed) {
        g.fill(sx, sy, sx + SLOT, sy + SLOT, SLOT_LIGHT);
        g.fill(sx, sy, sx + SLOT - 1, sy + SLOT - 1, SLOT_DARK);
        g.fill(sx + 1, sy + 1, sx + SLOT - 1, sy + SLOT - 1, changed && !stack.isEmpty() ? SLOT_CHANGED : SLOT_BG);
        if (stack.isEmpty()) return;
        g.renderItem(stack, sx + 1, sy + 1);
        g.renderItemDecorations(font, stack, sx + 1, sy + 1);
    }
}
