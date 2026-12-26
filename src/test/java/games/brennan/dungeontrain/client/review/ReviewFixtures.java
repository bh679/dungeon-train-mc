package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import games.brennan.dungeontrain.net.ReviewStatePacket;

import java.util.List;

/** Snapshots of a review for the button and layout tests. Build 1 is the one being reviewed. */
public final class ReviewFixtures {

    private ReviewFixtures() {}

    public static ReviewRow row(int id, ReviewVote vote, boolean stale) {
        return new ReviewRow(id, "carriage", "", "cabin_" + id, "Sam", "", 9, 7, 7, 0L, 0, 0, 0, vote, stale, "", "", true);
    }

    public static ReviewStatePacket state(ReviewPhase phase, ReviewRow current, int superLeft, boolean kid) {
        return new ReviewStatePacket(phase, 1, List.of(current, row(2, ReviewVote.NONE, false)), superLeft, kid,
            List.of(), "");
    }

    public static ReviewStatePacket testing(boolean kid) {
        return state(ReviewPhase.TESTING, row(1, ReviewVote.NONE, false), 1, kid);
    }
}
