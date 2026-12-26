package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.client.menu.MenuTestLanguage;
import games.brennan.dungeontrain.builder.relay.ReviewTally;
import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import games.brennan.dungeontrain.net.ReviewStatePacket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static games.brennan.dungeontrain.client.review.ReviewFixtures.row;
import static games.brennan.dungeontrain.client.review.ReviewFixtures.state;
import static games.brennan.dungeontrain.client.review.ReviewFixtures.testing;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which review buttons there are, which can be pressed, and which is lit. */
@ExtendWith(MenuTestLanguage.class)
final class ReviewControlsTest {

    private static Set<ReviewAction> enabled(ReviewStatePacket state) {
        return EnumSet.allOf(ReviewAction.class).stream()
            .filter(action -> ReviewControls.enabled(action, state)).collect(Collectors.toSet());
    }

    private static Set<ReviewAction> shown(boolean kid, boolean seeing) {
        return ReviewControls.rows(kid, seeing).stream().flatMap(List::stream).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("Kid mode has no Comment button, and could not press one")
    void kid() {
        assertFalse(shown(true, false).contains(ReviewAction.COMMENT));
        assertTrue(shown(false, false).contains(ReviewAction.COMMENT));
        assertFalse(ReviewControls.enabled(ReviewAction.COMMENT, testing(true)));
        assertTrue(ReviewControls.enabled(ReviewAction.COMMENT, testing(false)));
    }

    @Test
    @DisplayName("Back to test takes See Build's place while the build is up")
    void seeing() {
        assertTrue(shown(false, true).contains(ReviewAction.BACK));
        assertFalse(shown(false, true).contains(ReviewAction.SEE));
        assertFalse(shown(false, false).contains(ReviewAction.BACK));
    }

    @Test
    @DisplayName("while a build loads only Next and Exit answer, and with no review nothing does")
    void loading() {
        assertEquals(Set.of(ReviewAction.NEXT, ReviewAction.EXIT),
            enabled(state(ReviewPhase.LOADING, row(1, ReviewVote.NONE, false), 1, false)));
        assertEquals(Set.of(), enabled(ReviewStatePacket.ended(ReviewPhase.EMPTY, "")));
    }

    @Test
    @DisplayName("a spent Super Star greys the button, except on the build it was given to")
    void superStar() {
        assertTrue(ReviewControls.enabled(ReviewAction.SUPER, testing(false)));
        assertFalse(ReviewControls.enabled(ReviewAction.SUPER,
            state(ReviewPhase.TESTING, row(1, ReviewVote.UP, false), 0, false)));
        assertTrue(ReviewControls.answers(ReviewAction.SUPER,
            state(ReviewPhase.TESTING, row(1, ReviewVote.UP, false), 0, false)), "a press says why");
        assertFalse(ReviewControls.answers(ReviewAction.SUPER,
            state(ReviewPhase.LOADING, row(1, ReviewVote.NONE, false), 0, false)));
        ReviewStatePacket given = state(ReviewPhase.TESTING, row(1, ReviewVote.SUPER, false), 0, false);
        assertTrue(ReviewControls.enabled(ReviewAction.SUPER, given));
        assertTrue(ReviewControls.selected(ReviewAction.SUPER, given));
    }

    @Test
    @DisplayName("only the standing vote is lit, and one the build has since changed under is not")
    void selected() {
        ReviewStatePacket up = state(ReviewPhase.TESTING, row(1, ReviewVote.UP, false), 1, false);
        assertTrue(ReviewControls.selected(ReviewAction.UP, up));
        assertFalse(ReviewControls.selected(ReviewAction.DOWN, up));
        assertFalse(ReviewControls.selected(ReviewAction.NEXT, up));
        assertFalse(ReviewControls.selected(ReviewAction.UP,
            state(ReviewPhase.TESTING, row(1, ReviewVote.UP, true), 1, false)));
    }

    @Test
    @DisplayName("every button but Comment runs one of the review commands")
    void commands() {
        assertEquals("dungeontrain editor review vote super", ReviewAction.SUPER.command());
        assertEquals("dungeontrain editor review jump 42", ReviewAction.jumpCommand(42));
        for (ReviewAction action : ReviewAction.values()) {
            assertEquals(action == ReviewAction.COMMENT, action.command().isEmpty(), action.name());
        }
    }

    @Test
    @DisplayName("votes read on one line, comments one to a line, and nothing at all says nothing")
    void tally() {
        ReviewTally tally = new ReviewTally(3, 1, 2, List.of(
            new ReviewTally.Comment("Sam", "Nice", 2L), new ReviewTally.Comment("", "Dark", 1L)));
        assertEquals(Optional.of("Up 3, down 1, Super Stars 2"), ReviewTallyText.votes(tally));
        assertEquals(List.of("Sam: Nice", "Dark"), ReviewTallyText.comments(tally));
        assertEquals(Optional.empty(), ReviewTallyText.votes(ReviewTally.EMPTY));
        assertEquals(List.of(), ReviewTallyText.comments(ReviewTally.EMPTY));
    }
}
