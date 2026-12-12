package games.brennan.dungeontrain.trader.consign;

/** What the player did in the broker's window. {@code arg} is the listing, offer or lot id it acts on. */
public enum ConsignmentAction {
    /** Buy: show this listing ({@code arg}; empty = none). */
    SELECT,
    /** Buy: pay the exact ask from the inventory. */
    TRADE,
    /** Buy: hand over the offer slots. */
    OFFER,
    /** Buy: take back your own pending offer ({@code arg} = offer id). */
    WITHDRAW,
    /** Buy: report the seller's book. */
    REPORT,
    /** Sell: list the sell slot, for the ask stacks sent, or for the book slot's text. */
    LIST,
    /** Sell: take one of your listings back. */
    CANCEL,
    ACCEPT,
    REJECT,
    /** Collect one lot ({@code arg}), or everything ({@code arg} empty). */
    COLLECT,
    /** Buy: fill payment slot {@code arg} (the ask's index) from the inventory. */
    FILL,
    /** Buy: fill every asked stack from the inventory. */
    FILL_ALL,
    /** Buy: put asked stack {@code arg}'s item from the inventory on the cursor. */
    PICK,
    /** Sell: send the item book (what the player can craft or has ever held) for building an ask. */
    BOOK,
    /** Sell: show this offer on one of your listings in full ({@code arg}; empty = none). Read only. */
    SELECT_OFFER;

    public static ConsignmentAction byId(int id) {
        ConsignmentAction[] all = values();
        return id >= 0 && id < all.length ? all[id] : SELECT;
    }
}
