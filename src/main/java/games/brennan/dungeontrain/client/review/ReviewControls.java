package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.builder.BuilderLabels;
import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import games.brennan.dungeontrain.net.ReviewStatePacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Which review buttons there are, which can be pressed and which is lit, worked out from the server's
 * snapshot alone. Shared by the panel and the X menu so the two always agree; pure, so it can be tested.
 */
public final class ReviewControls {

    private ReviewControls() {}

    /** The buttons, row by row, top to bottom. {@code seeing} swaps See Build for the way back. */
    public static List<List<ReviewAction>> rows(boolean kid, boolean seeing) {
        List<List<ReviewAction>> out = new ArrayList<>();
        out.add(List.of(ReviewAction.REROLL));
        out.add(List.of(ReviewAction.UP, ReviewAction.DOWN, ReviewAction.SUPER, ReviewAction.NEXT));
        if (!kid) out.add(List.of(ReviewAction.COMMENT));
        out.add(List.of(seeing ? ReviewAction.BACK : ReviewAction.SEE, ReviewAction.EXIT));
        return List.copyOf(out);
    }

    /** The build being reviewed or loaded, as {@code state} lists it. */
    public static Optional<ReviewRow> current(ReviewStatePacket state) {
        return state.rows().stream().filter(row -> row.id() == state.currentId()).findFirst();
    }

    /** Whether pressing {@code action} would do anything: the server refuses the rest while a build loads. */
    public static boolean enabled(ReviewAction action, ReviewStatePacket state) {
        boolean settled = state.phase() == ReviewPhase.TESTING || state.phase() == ReviewPhase.SEEING_BUILD;
        Optional<ReviewRow> current = current(state);
        return switch (action) {
            case NEXT, EXIT -> state.phase().active();
            case REROLL, SEE, BACK -> settled;
            case UP, DOWN -> settled && current.isPresent();
            // While one loads, the current build is one they have not seen yet.
            case COMMENT -> settled && current.isPresent() && !state.kid();
            case SUPER -> settled && current.isPresent() && !superSpent(state);
        };
    }

    /**
     * Whether a press on {@code action} is worth sending. A spent Super Star is, though it is greyed out: the
     * server says it is spent, or takes it if a new day has begun since the list was fetched.
     */
    public static boolean answers(ReviewAction action, ReviewStatePacket state) {
        return enabled(action, state) || action == ReviewAction.SUPER && enabled(ReviewAction.UP, state);
    }

    /** Whether today's Super Star has gone to some other build. */
    public static boolean superSpent(ReviewStatePacket state) {
        return state.superLeft() <= 0
            && current(state).map(row -> row.myVote() != ReviewVote.SUPER).orElse(true);
    }

    /** Whether {@code action} is the vote this player has standing on the current build. */
    public static boolean selected(ReviewAction action, ReviewStatePacket state) {
        return action.isVote()
            && current(state).map(row -> row.voted() && row.myVote() == action.vote()).orElse(false);
    }

    /** What a build is called on screen: its name, or its number when it has none. */
    public static String nameOf(ReviewRow row) {
        return row.buildName().isBlank() ? "#" + row.id() : BuilderLabels.pretty(row.buildName());
    }
}
