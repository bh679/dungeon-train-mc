package games.brennan.dungeontrain.client.widget;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The player's inventory as a panel of slots to tick, laid out like the survival inventory: shared by the hack
 * report's item picker ({@code HackReportPickerScreen}) and {@code /bug}'s ({@code BugItemPickerScreen}).
 * It holds which slots are ticked; the screen around it owns the buttons and the summary line's text.
 */
public final class InventoryPickGrid {

    static final int SLOT = 18;
    private static final int PAD = 7;
    private static final int COLS = 9;
    private static final int GRID_W = COLS * SLOT;
    /** Gap between the armour column and the grid, and above the hotbar (vanilla's 4). */
    public static final int GAP = 4;
    /** Top of the slots, under the title. */
    private static final int SLOTS_TOP = 18;
    /** Inventory index of the first armour slot (feet) and of the offhand. */
    private static final int ARMOUR_FIRST = 36;
    private static final int OFFHAND = 40;

    /** Vanilla slot sprite, so slots look like (and are re-skinned with) every vanilla container. */
    private static final ResourceLocation SLOT_SPRITE = ResourceLocation.withDefaultNamespace("container/slot");

    /** Vanilla container panel colours: fill, light bevel, dark bevel, outline. */
    private static final int PANEL = 0xFFC6C6C6;
    private static final int BEVEL_LIGHT = 0xFFFFFFFF;
    private static final int BEVEL_DARK = 0xFF555555;
    private static final int OUTLINE = 0xFF000000;
    /** Vanilla container label grey. */
    public static final int TEXT = 0x404040;
    private static final int PICKED_TINT = 0x9040C040;
    private static final int HOVER = 0x80FFFFFF;
    private static final int TICK = 0xFFFF55;

    private final Set<Integer> picked = new LinkedHashSet<>();
    private int left;
    private int top;

    /** {@code preTicked} slots start ticked; anything that is not an inventory slot is ignored. */
    public InventoryPickGrid(Collection<Integer> preTicked) {
        for (int slot : preTicked) if (slot >= 0 && slot <= OFFHAND) picked.add(slot);
    }

    /** Centre the panel in the window, with {@code below} pixels of buttons under it. */
    public void centre(int screenW, int screenH, int below) {
        left = (screenW - panelW()) / 2;
        top = (screenH - panelH() - below) / 2;
    }

    public int left() {
        return left;
    }

    public int bottom() {
        return top + panelH();
    }

    public int width() {
        return panelW();
    }

    /** The slots ticked, in the order they were. */
    public List<Integer> picked() {
        return List.copyOf(picked);
    }

    /** Tick or untick the item under the mouse; false when there is none. */
    public boolean click(double mx, double my, Inventory inv) {
        int slot = slotAt(mx, my);
        if (slot < 0 || inv.getItem(slot).isEmpty()) return false;
        if (!picked.remove(slot)) picked.add(slot);
        return true;
    }

    public void render(GuiGraphics g, Font font, Component title, Inventory inv, int mx, int my) {
        drawPanel(g, left, top, panelW(), panelH());
        g.drawString(font, title, left + PAD + 1, top + 6, TEXT, false);
        for (int i = 0; i <= OFFHAND; i++) drawSlot(g, font, inv, i, mx, my);
    }

    /** The line under the slots, wrapped to the panel. */
    public void drawSummary(GuiGraphics g, Font font, Component line, int colour) {
        int y = summaryY();
        for (var part : font.split(line, panelW() - PAD * 2 - 2)) {
            g.drawString(font, part, left + PAD + 1, y, colour, false);
            y += 10;
        }
    }

    public void renderTooltip(GuiGraphics g, Font font, Inventory inv, int mx, int my) {
        int hover = slotAt(mx, my);
        if (hover >= 0 && !inv.getItem(hover).isEmpty()) g.renderTooltip(font, inv.getItem(hover), mx, my);
    }

    /** Left edge of the 9-wide grid: right of the armour column. */
    private int gridX() {
        return left + PAD + SLOT + GAP;
    }

    private int panelW() {
        return PAD + SLOT + GAP + GRID_W + PAD;
    }

    /** Top of the summary lines: under the offhand, the lowest slot. */
    private int summaryY() {
        return top + SLOTS_TOP + SLOT * 4 + GAP + SLOT + GAP;
    }

    private int panelH() {
        return summaryY() - top + 20 + PAD - 1;
    }

    /**
     * Screen x/y of inventory slot {@code index}, laid out like the survival inventory: armour in a column on
     * the left (helmet at the top) with the offhand under it, the 3x9 grid beside it, the hotbar under the grid.
     */
    private int[] slotPos(int index) {
        int gy = top + SLOTS_TOP;
        if (index >= 9 && index < 36) {
            int row = (index - 9) / COLS;
            return new int[] {gridX() + ((index - 9) % COLS) * SLOT, gy + row * SLOT};
        }
        if (index >= 0 && index < 9) return new int[] {gridX() + index * SLOT, gy + SLOT * 3 + GAP};
        int ax = left + PAD;
        if (index >= ARMOUR_FIRST && index < OFFHAND) return new int[] {ax, gy + (OFFHAND - 1 - index) * SLOT};
        if (index == OFFHAND) return new int[] {ax, gy + SLOT * 4 + GAP};
        return null;
    }

    private int slotAt(double mx, double my) {
        for (int i = 0; i <= OFFHAND; i++) {
            int[] p = slotPos(i);
            if (p != null && mx >= p[0] && mx < p[0] + SLOT && my >= p[1] && my < p[1] + SLOT) return i;
        }
        return -1;
    }

    /** The light grey bevelled panel every vanilla container is drawn on (black outline with cut corners). */
    private static void drawPanel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 2, y, x + w - 3, y + 1, OUTLINE);
        g.fill(x + 2, y + h - 1, x + w - 2, y + h, OUTLINE);
        g.fill(x, y + 2, x + 1, y + h - 3, OUTLINE);
        g.fill(x + w - 1, y + 3, x + w, y + h - 2, OUTLINE);
        g.fill(x + 1, y + 1, x + 2, y + 2, OUTLINE);
        g.fill(x + w - 3, y + 1, x + w - 1, y + 3, OUTLINE);
        g.fill(x + 1, y + h - 3, x + 2, y + h - 1, OUTLINE);
        g.fill(x + w - 2, y + h - 2, x + w - 1, y + h - 1, OUTLINE);
        g.fill(x + 1, y + 2, x + w - 1, y + h - 1, PANEL);
        g.fill(x + 2, y + 1, x + w - 3, y + h - 1, PANEL);
        g.fill(x + 2, y + 1, x + w - 3, y + 3, BEVEL_LIGHT);
        g.fill(x + 1, y + 2, x + 3, y + h - 3, BEVEL_LIGHT);
        g.fill(x + 3, y + 3, x + 4, y + 4, BEVEL_LIGHT);
        g.fill(x + 3, y + h - 3, x + w - 2, y + h - 1, BEVEL_DARK);
        g.fill(x + w - 3, y + 3, x + w - 1, y + h - 2, BEVEL_DARK);
        g.fill(x + w - 4, y + h - 4, x + w - 3, y + h - 3, BEVEL_DARK);
    }

    /** A vanilla slot; picked ones get a green tint under the item and a tick over it. */
    private void drawSlot(GuiGraphics g, Font font, Inventory inv, int index, int mx, int my) {
        int[] p = slotPos(index);
        if (p == null) return;
        int x = p[0] + 1;
        int y = p[1] + 1;
        boolean on = picked.contains(index);
        g.blitSprite(SLOT_SPRITE, p[0], p[1], SLOT, SLOT);
        if (on) g.fill(x, y, x + 16, y + 16, PICKED_TINT);
        ItemStack stack = inv.getItem(index);
        if (!stack.isEmpty()) {
            g.renderItem(stack, x, y);
            g.renderItemDecorations(font, stack, x, y);
        }
        if (mx >= p[0] && mx < p[0] + SLOT && my >= p[1] && my < p[1] + SLOT) {
            g.fillGradient(RenderType.guiOverlay(), x, y, x + 16, y + 16, HOVER, HOVER, 0);
        }
        if (on) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            g.drawString(font, "\u2714", x + 16 - font.width("\u2714") + 1, y - 1, TICK, true);
            g.pose().popPose();
        }
    }
}
