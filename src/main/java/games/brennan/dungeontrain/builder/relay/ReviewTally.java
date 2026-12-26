package games.brennan.dungeontrain.builder.relay;

import java.util.List;

/**
 * What other players made of a build while it waits for approval: how they voted, and the comments the
 * relay has cleared for the author to read. Advice only, so nothing in the mod decides anything by it.
 *
 * @param up       thumbs up, Super Stars not included
 * @param down     thumbs down
 * @param stars    Super Stars
 * @param comments approved comments, newest first, at most {@link #MAX_COMMENTS}
 */
public record ReviewTally(int up, int down, int stars, List<Comment> comments) {

    /** The relay's own limit on how many comments a row carries. */
    public static final int MAX_COMMENTS = 20;
    /** Longest comment a reviewer may leave. The relay refuses a longer one rather than cutting it. */
    public static final int COMMENT_MAX = 280;
    /** Longest commenter name that is kept. */
    public static final int NAME_MAX = 64;

    /** No votes and no comments, which is also what a relay without reviews says. */
    public static final ReviewTally EMPTY = new ReviewTally(0, 0, 0, List.of());

    public ReviewTally {
        up = Math.max(0, up);
        down = Math.max(0, down);
        stars = Math.max(0, stars);
        comments = comments == null ? List.of() : comments.stream().limit(MAX_COMMENTS).toList();
    }

    public boolean isEmpty() {
        return up == 0 && down == 0 && stars == 0 && comments.isEmpty();
    }

    /** One approved comment. {@code ts} is epoch millis. Cut to the wire's bounds on construction. */
    public record Comment(String name, String text, long ts) {
        public Comment {
            name = cut(name, NAME_MAX);
            text = cut(text, COMMENT_MAX);
        }

        private static String cut(String raw, int max) {
            if (raw == null) return "";
            return raw.length() > max ? raw.substring(0, max) : raw;
        }
    }
}
