package games.brennan.dungeontrain.client;

/**
 * Where a found album's vote page sits: the page after its last real one. Exposure shows two pages at
 * a time (a spread), so that is the empty half beside the last photo, or the left half of a new spread. Pure.
 */
record AlbumVotePage(int index) {

    static AlbumVotePage after(int realPages) {
        return new AlbumVotePage(Math.max(0, realPages));
    }

    /** The spread showing the page, counted from 0. */
    int spread() {
        return index / 2;
    }

    boolean onRight() {
        return index % 2 == 1;
    }
}
