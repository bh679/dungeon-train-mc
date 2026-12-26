package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.builder.relay.ReviewTally;
import games.brennan.dungeontrain.client.menu.editorscreen.EditorScreenLang;

import java.util.List;
import java.util.Optional;

/** How other players' votes and comments read to the player whose build it is. */
public final class ReviewTallyText {

    private ReviewTallyText() {}

    /** The three counts on one line, or empty before anyone has voted. */
    public static Optional<String> votes(ReviewTally tally) {
        if (tally.up() + tally.down() + tally.stars() == 0) return Optional.empty();
        return Optional.of(EditorScreenLang.text(EditorScreenLang.REVIEW_VOTES, tally.up(), tally.down(), tally.stars()));
    }

    /** Each comment behind the name of who left it, newest first. Empty when there are none, as in Kid mode. */
    public static List<String> comments(ReviewTally tally) {
        return tally.comments().stream()
            .map(c -> c.name().isBlank() ? c.text() : c.name() + ": " + c.text())
            .toList();
    }
}
