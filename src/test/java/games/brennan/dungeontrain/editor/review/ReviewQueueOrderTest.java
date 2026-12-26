package games.brennan.dungeontrain.editor.review;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins which build Next hands a reviewer, and that the X menu's list reads in that same order. */
final class ReviewQueueOrderTest {

    private static ReviewRow row(int id, ReviewVote vote, boolean stale) {
        return new ReviewRow(id, "carriage", "", "build" + id, "Alex", "", 9, 7, 7, 1000L, 3, 1, 0,
            vote, stale, "", "", true);
    }

    private static ReviewRow fresh(int id) {
        return row(id, ReviewVote.NONE, false);
    }

    private static ReviewRow voted(int id) {
        return row(id, ReviewVote.UP, false);
    }

    private static List<Integer> ids(List<ReviewRow> rows) {
        return rows.stream().map(ReviewRow::id).toList();
    }

    private static int next(List<ReviewRow> rows, List<Integer> back, int current) {
        return ReviewQueueOrder.next(rows, back, current).map(ReviewRow::id).orElse(0);
    }

    @Test
    @DisplayName("Builds not voted on come first, each half in the relay's order")
    void unvotedFirst() {
        List<ReviewRow> rows = List.of(voted(1), fresh(2), voted(3), fresh(4));
        assertEquals(List.of(2, 4, 1, 3), ids(ReviewQueueOrder.ordered(rows, List.of())));
        assertEquals(2, next(rows, List.of(), 0));
    }

    @Test
    @DisplayName("A vote on an older version of the build counts as not voted")
    void staleVoteIsUnvoted() {
        List<ReviewRow> rows = List.of(voted(1), row(2, ReviewVote.SUPER, true));
        assertEquals(2, next(rows, List.of(), 0));
        assertFalse(rows.get(1).voted());
    }

    @Test
    @DisplayName("Next moves a build behind the ones not yet shown, in the order they were passed")
    void nextSendsToBack() {
        List<ReviewRow> rows = List.of(fresh(1), fresh(2), fresh(3));
        List<Integer> back = ReviewQueueOrder.sendToBack(List.of(), 1);
        assertEquals(2, next(rows, back, 1));
        back = ReviewQueueOrder.sendToBack(back, 2);
        assertEquals(3, next(rows, back, 2));
        back = ReviewQueueOrder.sendToBack(back, 3);
        assertEquals(1, next(rows, back, 3), "round to the first one passed");
        back = ReviewQueueOrder.sendToBack(back, 1);
        assertEquals(List.of(2, 3, 1), back, "passing it again moves it, never lists it twice");
        assertEquals(2, next(rows, back, 1));
    }

    @Test
    @DisplayName("A passed-over build still comes before every voted one")
    void passedStillBeforeVoted() {
        List<ReviewRow> rows = List.of(voted(1), fresh(2), fresh(3));
        assertEquals(List.of(3, 2, 1), ids(ReviewQueueOrder.ordered(rows, List.of(2))));
    }

    @Test
    @DisplayName("With nothing left to vote on, Next walks round every voted build before repeating one")
    void wrapsThroughVoted() {
        List<ReviewRow> rows = List.of(voted(1), voted(2), voted(3));
        List<Integer> back = List.of();
        int current = 3;
        StringBuilder walk = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            back = ReviewQueueOrder.sendToBack(back, current);
            current = next(rows, back, current);
            walk.append(current);
        }
        assertEquals("123123", walk.toString());
    }

    @Test
    @DisplayName("After a jump, Next carries on from the front of the queue")
    void jumpThenNext() {
        List<ReviewRow> rows = List.of(fresh(1), fresh(2), voted(3));
        assertEquals(1, next(rows, ReviewQueueOrder.sendToBack(List.of(), 3), 3));
    }

    @Test
    @DisplayName("An empty queue, or one holding only the current build, has no next")
    void nothingNext() {
        assertEquals(Optional.empty(), ReviewQueueOrder.next(List.of(), List.of(), 0));
        assertEquals(Optional.empty(), ReviewQueueOrder.next(List.of(fresh(1)), List.of(1), 1));
        assertEquals(List.of(), ReviewQueueOrder.ordered(List.of(), List.of(4)));
    }

    @Test
    @DisplayName("A current build that has left the list excludes nothing, and an old skip of it does no harm")
    void currentVanished() {
        List<ReviewRow> rows = List.of(fresh(1), fresh(2));
        assertEquals(1, next(rows, List.of(9), 9));
        assertTrue(ReviewQueueOrder.find(rows, 9).isEmpty());
    }

    @Test
    @DisplayName("A build this world cannot stand up is listed but never offered")
    void untestableNeverOffered() {
        List<ReviewRow> rows = List.of(fresh(1).withTestable(false), voted(2));
        assertEquals(2, next(rows, List.of(), 0));
        assertEquals(List.of(1, 2), ids(ReviewQueueOrder.ordered(rows, List.of())));
        assertEquals(0, next(List.of(fresh(1).withTestable(false)), List.of(), 0));
    }

    @Test
    @DisplayName("A refreshed list remembers what could not be stood up, until the builder changes it")
    void refreshKeepsUntestable() {
        List<ReviewRow> known = List.of(fresh(1).withTestable(false), fresh(2));
        ReviewRow changed = new ReviewRow(1, "carriage", "", "build1", "Alex", "", 9, 7, 7, 2000L, 0, 0, 0,
            ReviewVote.NONE, false, "", "", true);
        assertFalse(ReviewQueueOrder.refreshed(List.of(fresh(1), fresh(3)), known).get(0).testable());
        assertTrue(ReviewQueueOrder.refreshed(List.of(changed), known).get(0).testable());
    }

    @Test
    @DisplayName("A vote moves the count from the old column to the new one, a stale vote's included")
    void voteMovesTally() {
        ReviewRow up = fresh(1).withVote(ReviewVote.UP);
        assertEquals(4, up.up());
        assertTrue(up.voted());
        assertEquals(4, up.withVote(ReviewVote.UP).up(), "the same vote twice is one vote");
        ReviewRow star = up.withVote(ReviewVote.SUPER);
        assertEquals(List.of(3, 1, 1), List.of(star.up(), star.down(), star.stars()));
        ReviewRow stale = row(2, ReviewVote.DOWN, true).withVote(ReviewVote.UP);
        assertEquals(List.of(4, 0), List.of(stale.up(), stale.down()));
        assertTrue(stale.voted());
    }

    @Test
    @DisplayName("Only the reserved form is a review's shelf id")
    void shelfIds() {
        assertTrue(ReviewShelf.isReviewId(ReviewShelf.idFor(4271)));
        assertFalse(ReviewShelf.isReviewId("review_5-12"), "a build named review_5, staged by the developer");
        assertFalse(ReviewShelf.isReviewId("brick_cabin-4271"));
        assertFalse(ReviewShelf.isReviewId(null));
    }
}
