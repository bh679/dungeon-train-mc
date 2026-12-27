package games.brennan.dungeontrain.client.consign;

/**
 * Page math for a listing's offers on the Sell pane: a page holds {@code perPage} offers, pages
 * count from 0, and no list has fewer than one page (an empty list shows its one empty page).
 */
final class OfferPages {

    private OfferPages() {}

    /** How many pages {@code total} offers fill; at least 1. */
    static int count(int total, int perPage) {
        if (perPage <= 0) throw new IllegalArgumentException("perPage must be positive: " + perPage);
        return Math.max(1, (Math.max(0, total) + perPage - 1) / perPage);
    }

    /** {@code page} pulled back into range, e.g. after the last offer on the last page went. */
    static int clamp(int page, int total, int perPage) {
        return Math.max(0, Math.min(page, count(total, perPage) - 1));
    }
}
