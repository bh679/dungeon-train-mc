package games.brennan.dungeontrain.editor.review;

import java.util.Locale;
import java.util.Optional;

/** One player's answer to one build. {@link #SUPER} is a stronger thumbs up, one a day. */
public enum ReviewVote {
    NONE(""),
    UP("up"),
    DOWN("down"),
    SUPER("super");

    private final String id;

    ReviewVote(String id) {
        this.id = id;
    }

    /** The word the relay and the command use; empty for {@link #NONE}. */
    public String id() {
        return id;
    }

    /** What a relay row says, with anything unrecognised read as no vote. */
    public static ReviewVote of(String raw) {
        return castable(raw).orElse(NONE);
    }

    /** A vote somebody may cast: never {@link #NONE}, which is only the absence of one. */
    public static Optional<ReviewVote> castable(String raw) {
        String needle = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) return Optional.empty();
        for (ReviewVote vote : values()) {
            if (vote.id.equals(needle)) return Optional.of(vote);
        }
        return Optional.empty();
    }
}
