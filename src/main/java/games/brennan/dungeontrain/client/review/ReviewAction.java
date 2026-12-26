package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.client.menu.editorscreen.EditorScreenLang;
import games.brennan.dungeontrain.editor.BuilderModeCategory;
import games.brennan.dungeontrain.editor.review.ReviewVote;

/**
 * One button of a review. The in-world panel and the X menu offer the same ones, so what a button is called
 * and what it runs is said once, here.
 */
public enum ReviewAction {
    REROLL("reroll", EditorScreenLang.REVIEW_REROLL, ReviewVote.NONE, false),
    UP("vote up", EditorScreenLang.REVIEW_VOTE_UP, ReviewVote.UP, false),
    DOWN("vote down", EditorScreenLang.REVIEW_VOTE_DOWN, ReviewVote.DOWN, false),
    SUPER("vote super", EditorScreenLang.REVIEW_VOTE_SUPER, ReviewVote.SUPER, false),
    NEXT("next", EditorScreenLang.REVIEW_NEXT, ReviewVote.NONE, false),
    /** Opens a screen rather than running a command: what it says is free text. */
    COMMENT("", EditorScreenLang.REVIEW_COMMENT, ReviewVote.NONE, false),
    SEE("see", EditorScreenLang.REVIEW_SEE, ReviewVote.NONE, true),
    BACK("back", EditorScreenLang.REVIEW_BACK, ReviewVote.NONE, true),
    EXIT("exit", EditorScreenLang.REVIEW_EXIT, ReviewVote.NONE, true);

    private final String verb;
    private final String labelKey;
    private final ReviewVote vote;
    private final boolean closesMenu;

    ReviewAction(String verb, String labelKey, ReviewVote vote, boolean closesMenu) {
        this.verb = verb;
        this.labelKey = labelKey;
        this.vote = vote;
        this.closesMenu = closesMenu;
    }

    /** The command, without its slash; empty for {@link #COMMENT}. */
    public String command() {
        return verb.isEmpty() ? "" : BuilderModeCategory.REVIEW_COMMAND + " " + verb;
    }

    /** The command that goes to one build by its relay id. */
    public static String jumpCommand(int relayId) {
        return BuilderModeCategory.REVIEW_COMMAND + " jump " + relayId;
    }

    public String labelKey() {
        return labelKey;
    }

    /** The vote this button casts, or {@link ReviewVote#NONE} for a button that casts none. */
    public ReviewVote vote() {
        return vote;
    }

    /** Whether it is drawn as a picture rather than a word. */
    public boolean isVote() {
        return vote != ReviewVote.NONE;
    }

    /** Whether the X menu gets out of the way after it, because the point is to look at the world. */
    public boolean closesMenu() {
        return closesMenu;
    }
}
