package games.brennan.dungeontrain.trader.consign;

/**
 * Where everything sits in the broker's window, in GUI pixels from its top-left corner. Shared by the
 * menu (real slot positions) and the screen (chrome, widgets), so the two can never drift apart.
 *
 * <pre>
 *  0 ┌ title (broker's name) ....... "For you" strip ┐
 * 18 │ trade list     │ pane: Buy detail / Sell detail │
 *    │ (9 vanilla     ├ last action's outcome          │
 *142 │  trade rows)   │ player inventory               │
 *222 └────────────────┴────────────────────────────────┘
 * </pre>
 */
public final class ConsignmentLayout {

    public static final int WIDTH = 276;
    public static final int HEIGHT = 222;

    public static final int TITLE_Y = 7;

    public static final int LIST_X = 5;
    public static final int LIST_Y = 18;
    /** One trade button, as vanilla's villager screen draws them: 88 x 20. */
    public static final int LIST_W = 88;
    public static final int ROW_H = 20;
    public static final int LIST_ROWS = 9;
    /** Vanilla's scroller sits just right of the buttons. */
    public static final int SCROLL_X = LIST_X + LIST_W + 1;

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
    public static final int SELL_X = PANE_X + 1;
    public static final int SELL_Y = PANE_Y + 23;
    /** The ask grid (ghost slots) and, in Barter mode, the book slot. */
    public static final int ASK_X = PANE_X + 25;
    public static final int ASK_Y = PANE_Y + 23;

    public static final int BUTTON_Y = PANE_Y + PANE_H - 13;
    /** Two lines under the pane, above the inventory: the last action's outcome. */
    public static final int BANNER_Y = 120;

    /** Where vanilla's trade screen puts the inventory: bottom right, beside the trade list. */
    public static final int INVENTORY_X = 108;
    public static final int INVENTORY_Y = 142;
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
