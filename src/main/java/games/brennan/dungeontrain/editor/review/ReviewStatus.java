package games.brennan.dungeontrain.editor.review;

/**
 * What a review tells the player, as lang keys. None takes an argument, so the client can show whichever it
 * is sent without knowing it. Empty means there is nothing to say.
 */
public final class ReviewStatus {

    private static final String ROOT = "gui.dungeontrain.review.status.";

    public static final String NOTHING = "";
    public static final String NO_CONSENT = ROOT + "no_consent";
    public static final String CONSENT_PENDING = ROOT + "consent_pending";
    public static final String DISABLED = ROOT + "disabled";
    public static final String UNREACHABLE = ROOT + "unreachable";
    public static final String NOT_AVAILABLE = ROOT + "not_available";
    public static final String NOT_REVIEWING = ROOT + "not_reviewing";
    public static final String BUSY = ROOT + "busy";
    public static final String EMPTY = ROOT + "empty";
    public static final String ONLY_ONE = ROOT + "only_one";
    public static final String ALL_VOTED = ROOT + "all_voted";
    public static final String SKIPPED = ROOT + "skipped";
    public static final String NONE_TESTABLE = ROOT + "none_testable";
    public static final String CANNOT_TEST = ROOT + "cannot_test";
    public static final String GONE = ROOT + "gone";
    public static final String CHESTS_EMPTY = ROOT + "chests_empty";
    public static final String REROLL_FAILED = ROOT + "reroll_failed";
    public static final String NO_ROOM = ROOT + "no_room";
    public static final String VOTE_SAVED = ROOT + "vote_saved";
    public static final String VOTE_FAILED = ROOT + "vote_failed";
    public static final String SUPER_SPENT = ROOT + "super_spent";
    public static final String OWN_BUILD = ROOT + "own_build";
    public static final String RATE_LIMITED = ROOT + "rate_limited";
    public static final String HELD = ROOT + "held";
    public static final String COMMENT_SAVED = ROOT + "comment_saved";
    public static final String COMMENT_PENDING = ROOT + "comment_pending";
    public static final String COMMENT_REMOVED = ROOT + "comment_removed";
    public static final String COMMENT_REJECTED = ROOT + "comment_rejected";
    public static final String COMMENT_TOO_LONG = ROOT + "comment_too_long";
    public static final String COMMENT_FAILED = ROOT + "comment_failed";
    public static final String COMMENT_KID = ROOT + "comment_kid";
    public static final String LOOK_ONLY = ROOT + "look_only";

    private ReviewStatus() {}

    /** What to say for a reason the relay gave, or {@code fallback} for one this build does not know. */
    static String ofReason(String reason, String fallback) {
        return switch (reason == null ? "" : reason) {
            case "not_in_review" -> GONE;
            case "own_build" -> OWN_BUILD;
            case "super_spent" -> SUPER_SPENT;
            case "rate_limited" -> RATE_LIMITED;
            case "held" -> HELD;
            case "comment_rejected" -> COMMENT_REJECTED;
            case "too_long" -> COMMENT_TOO_LONG;
            case "kid" -> COMMENT_KID;
            default -> fallback;
        };
    }
}
