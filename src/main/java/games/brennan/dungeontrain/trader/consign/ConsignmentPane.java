package games.brennan.dungeontrain.trader.consign;

/**
 * What the right-hand pane shows, which decides which of the menu's own slots are live. The client
 * switches it and tells the server through the container-button packet (the ordinal is the button id),
 * so a shift-click lands in the right slots and items in a slot that goes away are handed back.
 */
public enum ConsignmentPane {
    /** Buy: a listing's ask or book, Trade and Offer. No slots. */
    BUY_VIEW,
    /** Buy: putting items up as an offer. The 8 offer slots. */
    BUY_OFFER,
    /** Sell: one of your listings and its offers. No slots. */
    SELL_LISTING,
    /** Sell, New, exact ask: the sell slot (the ask itself is ghost slots on the client). */
    SELL_NEW_ASK,
    /** Sell, New, barter: the sell slot and the book slot. */
    SELL_NEW_BARTER;

    public boolean isBuy() {
        return this == BUY_VIEW || this == BUY_OFFER;
    }

    public boolean isNewListing() {
        return this == SELL_NEW_ASK || this == SELL_NEW_BARTER;
    }

    public static ConsignmentPane byId(int id) {
        ConsignmentPane[] all = values();
        return id >= 0 && id < all.length ? all[id] : BUY_VIEW;
    }
}
