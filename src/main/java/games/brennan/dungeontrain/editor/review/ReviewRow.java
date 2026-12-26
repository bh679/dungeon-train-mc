package games.brennan.dungeontrain.editor.review;

/**
 * One build awaiting approval, as one reviewer sees it: what it is, how everybody voted, and what this
 * player said about it. No Minecraft types, so the queue rule can be tested without a bootstrap.
 *
 * <p>The builder is a name only. The relay never sends the mod whose uuid it is, so there is no field
 * here for one to leak through.</p>
 *
 * @param updatedTs      when the build last changed, epoch millis
 * @param myVoteStale    the build changed after this player voted, so the vote no longer counts as an answer
 * @param myCommentState {@code pending}, {@code approved}, {@code rejected}, or empty for no comment
 * @param testable       false once this world has tried and failed to stand the build up; such a build
 *                       stays in the list but Next never offers it
 */
public record ReviewRow(int id, String kind, String subKind, String buildName, String ownerName, String stage,
                        int l, int h, int w, long updatedTs, int up, int down, int stars,
                        ReviewVote myVote, boolean myVoteStale, String myComment, String myCommentState,
                        boolean testable) {

    public ReviewRow {
        kind = clean(kind);
        subKind = clean(subKind);
        buildName = clean(buildName);
        ownerName = clean(ownerName);
        stage = clean(stage);
        l = Math.max(0, l);
        h = Math.max(0, h);
        w = Math.max(0, w);
        up = Math.max(0, up);
        down = Math.max(0, down);
        stars = Math.max(0, stars);
        myVote = myVote == null ? ReviewVote.NONE : myVote;
        myComment = clean(myComment);
        myCommentState = clean(myCommentState);
    }

    private static String clean(String raw) {
        return raw == null ? "" : raw;
    }

    /** Whether this player's vote still stands for the build as it is now. */
    public boolean voted() {
        return myVote != ReviewVote.NONE && !myVoteStale;
    }

    /**
     * This row after the relay took {@code vote}. The answer to a vote carries no fresh tally, so the
     * player's old vote is moved to the new column here; a stale vote was still counted, so it moves too.
     */
    public ReviewRow withVote(ReviewVote vote) {
        return new ReviewRow(id, kind, subKind, buildName, ownerName, stage, l, h, w, updatedTs,
            up + delta(vote, ReviewVote.UP), down + delta(vote, ReviewVote.DOWN), stars + delta(vote, ReviewVote.SUPER),
            vote, false, myComment, myCommentState, testable);
    }

    private int delta(ReviewVote next, ReviewVote column) {
        return (next == column ? 1 : 0) - (myVote == column ? 1 : 0);
    }

    /** This row with this player's comment replaced. */
    public ReviewRow withComment(String text, String state) {
        return new ReviewRow(id, kind, subKind, buildName, ownerName, stage, l, h, w, updatedTs, up, down, stars,
            myVote, myVoteStale, text, state, testable);
    }

    /** This row marked as one this world can, or cannot, stand up. */
    public ReviewRow withTestable(boolean canTest) {
        return new ReviewRow(id, kind, subKind, buildName, ownerName, stage, l, h, w, updatedTs, up, down, stars,
            myVote, myVoteStale, myComment, myCommentState, canTest);
    }
}
