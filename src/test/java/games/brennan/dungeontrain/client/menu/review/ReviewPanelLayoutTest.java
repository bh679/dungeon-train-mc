package games.brennan.dungeontrain.client.menu.review;

import games.brennan.dungeontrain.client.review.ReviewAction;
import games.brennan.dungeontrain.client.review.ReviewFixtures;
import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The world panel's buttons: inside it, clear of each other, and hit where they are drawn. */
final class ReviewPanelLayoutTest {

    private static ReviewPanelLayout.Layout layout(boolean kid, List<String> status) {
        return ReviewPanelLayout.build(ReviewFixtures.testing(kid), false, status);
    }

    @Test
    @DisplayName("every button is inside the panel, under the title, and overlaps no other")
    void fits() {
        for (boolean kid : new boolean[] {false, true}) {
            ReviewPanelLayout.Layout l = layout(kid, List.of("one", "two"));
            for (ReviewPanelLayout.Button a : l.buttons()) {
                assertTrue(a.x1() >= l.x1() && a.x2() <= l.x2() && a.y1() >= l.y1() && a.y2() < l.ownerY(), a.action().name());
                assertTrue(a.y1() > l.statusY(), "the status is below every button");
                for (ReviewPanelLayout.Button b : l.buttons()) {
                    if (a == b) continue;
                    assertFalse(a.x1() < b.x2() && b.x1() < a.x2() && a.y1() < b.y2() && b.y1() < a.y2(),
                        a.action() + " over " + b.action());
                }
            }
        }
    }

    @Test
    @DisplayName("without a status the panel is centred on its anchor")
    void centred() {
        ReviewPanelLayout.Layout l = layout(false, List.of());
        assertEquals(l.y2(), -l.y1(), 1.0e-9);
        assertEquals(ReviewPanelLayout.halfHeight(false), l.y2(), 1.0e-9);
    }

    @Test
    @DisplayName("a status arriving moves no button and only lengthens the panel downward")
    void statusMovesNothing() {
        ReviewPanelLayout.Layout without = layout(false, List.of());
        ReviewPanelLayout.Layout with = layout(false, List.of("Vote saved."));
        assertEquals(without.buttons(), with.buttons());
        assertEquals(without.y2(), with.y2());
        assertTrue(with.y1() < without.y1());
        assertTrue(with.statusY() - ReviewPanelLayout.STATUS_H / 2 >= with.y1());
    }

    @Test
    @DisplayName("a point on a button hits it, on the title only the panel, and off the panel nothing")
    void hits() {
        ReviewPanelLayout.Layout l = layout(false, List.of());
        for (ReviewPanelLayout.Button b : l.buttons()) {
            assertEquals(Optional.of(b.action()),
                ReviewPanelLayout.hitFor(l, (b.x1() + b.x2()) / 2, (b.y1() + b.y2()) / 2).action());
        }
        assertEquals(ReviewPanelLayout.Hit.BACKDROP, ReviewPanelLayout.hitFor(l, 0, l.titleY()));
        assertEquals(ReviewPanelLayout.Hit.NONE, ReviewPanelLayout.hitFor(l, l.x2() + 0.1, 0));
    }

    @Test
    @DisplayName("a button that cannot be pressed is only panel")
    void disabled() {
        ReviewPanelLayout.Layout l = ReviewPanelLayout.build(ReviewFixtures.state(ReviewPhase.LOADING,
            ReviewFixtures.row(1, ReviewVote.NONE, false), 1, false), false, List.of());
        ReviewPanelLayout.Button reroll = l.buttons().get(0);
        assertEquals(ReviewAction.REROLL, reroll.action());
        assertEquals(ReviewPanelLayout.Hit.BACKDROP,
            ReviewPanelLayout.hitFor(l, 0, (reroll.y1() + reroll.y2()) / 2));
    }
}
