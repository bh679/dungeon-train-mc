package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import games.brennan.dungeontrain.net.ReviewStatePacket;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A comment that was refused is still there to correct; one that was taken is not kept. */
final class ReviewDraftsTest {

    private static final ReviewRow BARE = ReviewFixtures.row(1, ReviewVote.NONE, false);

    private static ReviewStatePacket showing(ReviewRow row) {
        return ReviewFixtures.state(ReviewPhase.TESTING, row, 1, false);
    }

    @AfterEach
    void end() {
        ReviewDrafts.follow(ReviewStatePacket.ended(ReviewPhase.NONE, ""));
    }

    @Test
    @DisplayName("refused, it stays until one is saved")
    void refused() {
        assertEquals("", ReviewDrafts.textFor(BARE));
        ReviewDrafts.remember(1, "bad words");
        ReviewDrafts.follow(showing(BARE));
        assertEquals("bad words", ReviewDrafts.textFor(BARE));
        ReviewDrafts.remember(1, "good words");
        ReviewDrafts.follow(showing(BARE.withComment("good words", "pending")));
        assertEquals("", ReviewDrafts.textFor(BARE));
    }

    @Test
    @DisplayName("each build has its own, and taking a comment back clears it too")
    void perBuildAndRemoval() {
        ReviewRow commented = BARE.withComment("old", "approved");
        ReviewDrafts.remember(2, "for the other");
        ReviewDrafts.remember(1, "");
        ReviewDrafts.follow(showing(commented));
        assertEquals("", ReviewDrafts.textFor(commented), "still on its way");
        ReviewDrafts.follow(showing(BARE));
        assertEquals("old", ReviewDrafts.textFor(commented));
        assertEquals("for the other", ReviewDrafts.textFor(ReviewFixtures.row(2, ReviewVote.NONE, false)));
    }

    @Test
    @DisplayName("the end of the review forgets them all")
    void ended() {
        ReviewDrafts.remember(1, "bad words");
        ReviewDrafts.follow(ReviewStatePacket.ended(ReviewPhase.NONE, ""));
        assertEquals("", ReviewDrafts.textFor(BARE));
    }
}
