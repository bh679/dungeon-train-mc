package games.brennan.dungeontrain.editor.review;

/** Where a player is in Review Builds. Sent by ordinal, so add only at the end. */
public enum ReviewPhase {
    /** Not reviewing. */
    NONE,
    /** Fetching the queue or a build, or waiting for a room's terrain. */
    LOADING,
    /** Standing in the test copy. */
    TESTING,
    /** Looking at the saved template in its bedrock frame. */
    SEEING_BUILD,
    /** The review ended, or never began, because nothing awaits approval. */
    EMPTY,
    /** The review ended, or never began, because something went wrong. The status says what. */
    UNAVAILABLE;

    /** Whether a review is running, and so whether its panels and menu should show. */
    public boolean active() {
        return this == LOADING || this == TESTING || this == SEEING_BUILD;
    }
}
