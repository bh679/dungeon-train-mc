package games.brennan.dungeontrain.client.widget;

import games.brennan.dungeontrain.compat.CarriedSlots;
import games.brennan.ediblebackpacks.menu.BackpackLayout;

/**
 * Where {@link InventoryPickGrid} puts its panels and slots, in screen pixels. Pure.
 *
 * <p>The inventory panel is laid out like the survival inventory, with the unlocked backpack slots on panels
 * either side of it, in Edible Backpacks' own order (down a column, outward, left panel first). A window too
 * narrow for that shows one or the other: {@code paged}, with {@code backpackPage} saying which.</p>
 *
 * @param left   left edge of the main panel (the backpack's own panel on the backpack page)
 * @param top    its top edge
 */
record PickGridLayout(int left, int top, int unlocked, boolean paged, boolean backpackPage) {

    static final int SLOT = 18;
    static final int PAD = 7;
    static final int GAP = 4;
    /** Top of the slots, under the title. */
    static final int SLOTS_TOP = 18;
    /** The page button: vanilla's recipe book arrow. */
    static final int ARROW_W = 12;
    static final int ARROW_H = 17;

    private static final int COLS = 9;
    private static final int GRID_W = COLS * SLOT;
    private static final int INVENTORY_W = PAD + SLOT + GAP + GRID_W + PAD;
    private static final int SUMMARY_H = 20 + PAD - 1;
    /** Between the main panel and a backpack panel. */
    private static final int PANEL_GAP = 2;
    private static final int ARMOUR_FIRST = 36;
    private static final int OFFHAND = 40;

    record Box(int x, int y, int w, int h) {
        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    /** The layout centred in the window, with {@code below} pixels of buttons under the main panel. */
    static PickGridLayout of(int screenW, int screenH, int below, int unlocked, boolean wantBackpackPage) {
        int slots = Math.max(0, Math.min(unlocked, BackpackLayout.MAX_SLOTS));
        int leftW = sideW(slots, false);
        int rightW = sideW(slots, true);
        boolean paged = leftW + INVENTORY_W + rightW > screenW;
        boolean backpack = paged && wantBackpackPage;
        PickGridLayout at0 = new PickGridLayout(0, 0, slots, paged, backpack);
        int w = at0.width();
        int h = at0.height() + below;
        if (!paged) h = Math.max(h, sideH(slots));
        int x = (screenW - w) / 2;
        // Off-centre only when a side panel would leave the window.
        if (!paged) x = Math.max(leftW, Math.min(x, screenW - w - rightW));
        return new PickGridLayout(x, Math.max(0, (screenH - h) / 2), slots, paged, backpack);
    }

    /** Width a side takes up, its gap included; 0 with no slots there. */
    private static int sideW(int unlocked, boolean right) {
        int cols = BackpackLayout.columnsFor(BackpackLayout.unlockedOnPanel(unlocked, right));
        return cols == 0 ? 0 : PANEL_GAP + cols * SLOT + BackpackLayout.BORDER * 2;
    }

    private static int sideH(int slotsOnPanel) {
        return Math.min(slotsOnPanel, BackpackLayout.ROWS) * SLOT + BackpackLayout.BORDER * 2;
    }

    int width() {
        if (!backpackPage) return INVENTORY_W;
        return Math.max(INVENTORY_W, pageCols() * SLOT + PAD * 2);
    }

    int height() {
        return summaryY() - top + SUMMARY_H;
    }

    /** Top of the summary lines: under the lowest slot. */
    int summaryY() {
        int slotsH = backpackPage ? BackpackLayout.ROWS * SLOT : SLOT * 4 + GAP + SLOT;
        return top + SLOTS_TOP + slotsH + GAP;
    }

    /** Slot numbers run from 0 to this ({@link CarriedSlots}). */
    int slotEnd() {
        return CarriedSlots.INVENTORY + unlocked;
    }

    /** The side panel left or right of the inventory, or null when nothing is there. */
    Box sidePanel(boolean right) {
        int w = sideW(unlocked, right);
        if (paged || w == 0) return null;
        int h = sideH(BackpackLayout.unlockedOnPanel(unlocked, right));
        return new Box(right ? left + INVENTORY_W + PANEL_GAP : left - w, top, w - PANEL_GAP, h);
    }

    /** The button that swaps inventory and backpack, or null when both are showing. */
    Box pageButton() {
        return paged ? new Box(left + width() - PAD - ARROW_W, top + 2, ARROW_W, ARROW_H - 2) : null;
    }

    /** Where {@code slot} is drawn, or null when it is on the other page, locked or unknown. */
    Box slot(int slot) {
        if (slot < 0 || slot >= slotEnd()) return null;
        boolean backpack = slot >= CarriedSlots.INVENTORY;
        if (paged && backpack != backpackPage) return null;
        return backpack ? backpackSlot(slot - CarriedSlots.INVENTORY) : inventorySlot(slot);
    }

    private Box backpackSlot(int index) {
        int row = BackpackLayout.rowOf(index);
        if (paged) {
            int gridX = left + (width() - pageCols() * SLOT) / 2;
            return slotBox(gridX + index / BackpackLayout.ROWS * SLOT, top + SLOTS_TOP + row * SLOT);
        }
        int col = BackpackLayout.columnOf(index);
        int edge = PANEL_GAP + BackpackLayout.BORDER;
        int x = BackpackLayout.isRightPanel(index)
            ? left + INVENTORY_W + edge + col * SLOT
            : left - edge - (col + 1) * SLOT;
        return slotBox(x, top + BackpackLayout.BORDER + row * SLOT);
    }

    /** Armour in a column on the left (helmet on top), offhand under it, the 3x9 grid beside it over the hotbar. */
    private Box inventorySlot(int slot) {
        int gx = left + PAD + SLOT + GAP;
        int gy = top + SLOTS_TOP;
        if (slot < COLS) return slotBox(gx + slot * SLOT, gy + SLOT * 3 + GAP);
        if (slot < ARMOUR_FIRST) return slotBox(gx + slot % COLS * SLOT, gy + (slot / COLS - 1) * SLOT);
        if (slot < OFFHAND) return slotBox(left + PAD, gy + (OFFHAND - 1 - slot) * SLOT);
        return slotBox(left + PAD, gy + SLOT * 4 + GAP);
    }

    private int pageCols() {
        return (unlocked + BackpackLayout.ROWS - 1) / BackpackLayout.ROWS;
    }

    private static Box slotBox(int x, int y) {
        return new Box(x, y, SLOT, SLOT);
    }
}
