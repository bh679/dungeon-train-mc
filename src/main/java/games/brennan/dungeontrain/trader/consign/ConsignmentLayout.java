package games.brennan.dungeontrain.trader.consign;

/**
 * Where everything sits in the broker's window, in GUI pixels from its top-left corner. Shared by the
 * menu (real slot positions) and the screen (chrome, widgets), so the two can never drift apart.
 *
 * <pre>
 *  0 ┌ "Trades"       │ last outcome │ "Take all"      ┐
 * 18 │ trade list     │ pane: Buy detail / Sell detail │
 *    │ (9 vanilla     │                                │
 *124 │  trade rows)   │ player inventory               │
 *203 └────────────────┴────────────────────────────────┘
 *
 * The pane's tallest content (a three-line note over a full payment grid and its button) ends at 119,
 * so the inventory sits straight under it. The last action's outcome shows in the title row. The trade
 * list and the inventory stand {@link #EDGE} in from the window's outer edge on the side and bottom alike.
 * </pre>
 */
public final class ConsignmentLayout {

    public static final int WIDTH = 273;
    public static final int HEIGHT = 203;

    /** From the window's outer edge to the trade list's and the inventory's frames (left, right, bottom). */
    public static final int EDGE = 4;
    /** Vanilla's title row ("Trades" over the list). */
    public static final int TITLE_Y = 6;

    public static final int LIST_X = 5;
    public static final int LIST_Y = 18;
    /** One trade button, as vanilla's villager screen draws them: 88 x 20. */
    public static final int LIST_W = 88;
    public static final int ROW_H = 20;
    public static final int LIST_ROWS = 9;
    /** Vanilla's scroller sits just right of the buttons, over the divider. */
    public static final int SCROLL_X = LIST_X + LIST_W + 1;
    /** The list's sunken panel, as villager.png draws it: buttons, a divider, the scroller's track. */
    public static final int LIST_PANEL_X = LIST_X - 1;
    public static final int LIST_PANEL_W = SCROLL_X + 8 - LIST_PANEL_X;
    public static final int LIST_PANEL_H = LIST_ROWS * ROW_H + 2;

    public static final int PANE_X = 106;
    public static final int PANE_Y = 28;
    public static final int PANE_W = 164;
    public static final int PANE_H = 90;

    /** One slot frame is 18px; the item inside it starts 1px in. */
    public static final int PITCH = 18;
    public static final int GRID_COLUMNS = 4;

    /** The 4x2 offer grid (Buy) and the sell slot (Sell, New) start here; item coordinates. */
    public static final int OFFER_X = PANE_X + 1;
    /** Below the seller card (24) and the item's name. */
    public static final int OFFER_Y = PANE_Y + 38;
    /**
     * New listing, laid out like a listing on the Buy pane: your own player card at the top, your note
     * under it, then the trade reversed: the item you sell in a big result-style slot on the left (its
     * frame 5 left of and 4 above the item), vanilla's trade arrow, then the ask grid.
     */
    public static final int CARD_H = 24;
    public static final int NOTE_Y = LIST_Y + CARD_H + 3;
    /** Two lines of note; it scrolls past that. */
    public static final int NOTE_H = 23;
    public static final int SELL_X = PANE_X + 6;
    public static final int SELL_Y = NOTE_Y + NOTE_H + 8;
    public static final int SELL_ARROW_X = SELL_X - 5 + 26 + 4;
    /** The ask grid (ghost slots), level with the sell slot's item. */
    public static final int ASK_X = SELL_ARROW_X + 29 + 6;
    public static final int ASK_Y = SELL_Y;

    public static final int BUTTON_Y = PANE_Y + PANE_H - 13;

    /** Where vanilla's trade screen puts the inventory: bottom right, beside the trade list. */
    public static final int INVENTORY_X = 108;
    public static final int INVENTORY_Y = 124;
    public static final int HOTBAR_Y = INVENTORY_Y + 3 * PITCH + 4;

    private ConsignmentLayout() {}

    /** Item x of cell {@code i} in a 4-wide grid starting at {@code x}. */
    public static int gridX(int x, int i) {
        return x + (i % GRID_COLUMNS) * PITCH;
    }

    public static int gridY(int y, int i) {
        return y + (i / GRID_COLUMNS) * PITCH;
    }
}
