package games.brennan.dungeontrain.client.consign;

import games.brennan.dungeontrain.trader.consign.ConsignmentLayout;
import games.brennan.dungeontrain.trader.consign.PeekContents;
import games.brennan.dungeontrain.trader.consign.Untradable;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Looking inside a shulker box (or bundle) on offer, in place of the right pane: its slots as a grid,
 * each item with its full tooltip, a box inside it opened with a click, and Back / Done to step out.
 *
 * <p>Look only, by construction: the grid is drawn, not made of menu slots, so nothing in it can be
 * clicked out, dragged or shift-clicked, and nothing about it reaches the server. It holds copies.</p>
 */
final class ContainerPreview {

    private static final String KEY = ConsignmentScreen.KEY;
    static final int COLUMNS = 9;
    /** Rows on show at once; a bigger container scrolls. A shulker's 3 fit with room for the hint. */
    static final int VISIBLE_ROWS = 4;
    private static final int GRID_TOP = 16;

    /** The boxes looked into, outermost first; empty when closed. */
    private final List<ItemStack> path = new ArrayList<>();
    private int scroll;
    /** Where this frame drew the grid (screen coordinates), for the wheel. */
    private int gridX;
    private int gridY;

    boolean isOpen() {
        return !path.isEmpty();
    }

    /** Look inside {@code stack}; nothing happens for a stack that holds nothing to look at. */
    void open(ItemStack stack) {
        if (!PeekContents.canOpen(stack)) return;
        path.clear();
        path.add(stack.copy());
        scroll = 0;
    }

    void close() {
        path.clear();
        scroll = 0;
    }

    /** One box out (Back), or closed from the outermost (Done). */
    void back() {
        if (!path.isEmpty()) path.remove(path.size() - 1);
        scroll = 0;
    }

    private void into(ItemStack stack) {
        if (path.size() > Untradable.MAX_DEPTH || !PeekContents.canOpen(stack)) return;
        path.add(stack.copy());
        scroll = 0;
    }

    /**
     * The open box at {@code (x, y)} (the pane's top-left, screen coordinates), {@link ConsignmentLayout#PANE_W}
     * wide: where you are, Back or Done, the grid, and the look-only line under it.
     */
    void draw(GuiGraphics g, Font font, ConsignUi ui, int x, int y, int mx, int my) {
        if (path.isEmpty()) return;
        ItemStack top = path.get(path.size() - 1);
        Component button = Component.translatable(KEY + (path.size() > 1 ? "preview.back" : "preview.done"));
        int bw = Math.max(28, font.width(button) + 10);
        int w = ConsignmentLayout.PANE_W;
        g.drawString(font, ConsignUi.fit(font, crumbs(), w - bw - 6), x, y + 3, ConsignUi.TEXT, false);
        ui.button(g, font, x + w - bw - 1, y, button, true, mx, my, this::back, List.of());

        List<ItemStack> slots = PeekContents.slots(top);
        int rows = Math.max(1, (slots.size() + COLUMNS - 1) / COLUMNS);
        scroll = Math.max(0, Math.min(scroll, rows - VISIBLE_ROWS));
        gridX = x + 1;
        gridY = y + GRID_TOP;
        int shown = Math.min(rows, VISIBLE_ROWS);
        for (int r = 0; r < shown; r++) {
            for (int c = 0; c < COLUMNS; c++) {
                int ix = gridX + c * 18;
                int iy = gridY + r * 18;
                ConsignUi.slot(g, ix, iy);
                int i = (scroll + r) * COLUMNS + c;
                if (i >= slots.size() || slots.get(i).isEmpty()) continue;
                ItemStack s = slots.get(i);
                g.renderItem(s, ix, iy);
                g.renderItemDecorations(font, s, ix, iy);
                boolean opens = PeekContents.canOpen(s) && path.size() <= Untradable.MAX_DEPTH;
                ui.hotItem(ix, iy, s, opens ? () -> into(s) : null, opens ? List.of(lookInside()) : List.of());
            }
        }
        int below = gridY + shown * 18 + 3;
        if (rows > VISIBLE_ROWS) {
            String where = (scroll + 1) + "-" + (scroll + shown) + "/" + rows;
            g.drawString(font, where, x + w - font.width(where) - 2, below, ConsignUi.TEXT_DIM, false);
        }
        g.drawString(font, ConsignUi.fit(font, Component.translatable(KEY + "preview.read_only").getString(), w - 40),
            x, below, ConsignUi.TEXT_DIM, false);
    }

    /** The wheel over the grid scrolls a container bigger than {@link #VISIBLE_ROWS} rows. */
    boolean mouseScrolled(double mx, double my, double dy) {
        if (path.isEmpty()) return false;
        if (mx < gridX - 1 || mx >= gridX + COLUMNS * 18 || my < gridY - 1 || my >= gridY + VISIBLE_ROWS * 18) return false;
        scroll = Math.max(0, scroll - (int) Math.signum(dy));
        return true;
    }

    /** "Red Shulker Box › Purple Shulker Box": the boxes you are inside, outermost first. */
    private String crumbs() {
        StringBuilder b = new StringBuilder();
        for (ItemStack s : path) {
            if (!b.isEmpty()) b.append(" › ");
            b.append(s.getHoverName().getString());
        }
        return b.toString();
    }

    /** The tooltip line under an item that can be looked inside. */
    static Component lookInside() {
        return Component.translatable(KEY + "look_inside").withColor(0xFFFFFF55);
    }
}
