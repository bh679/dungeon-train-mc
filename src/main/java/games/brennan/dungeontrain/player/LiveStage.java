package games.brennan.dungeontrain.player;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

/**
 * Which takeover stage a streamer is in, for the Live effect they wear (Live, Live: Vote, Live: Open).
 * The relay decides the stages from the streamer's on-air time, carried across re-wears:
 * <ul>
 *   <li>{@link Stage#SAFE} until {@code holderVoteMs}: a takeover needs a vote the streamer takes part in;</li>
 *   <li>{@link Stage#VOTE} until {@code takeoverMinMs}: a takeover needs the audience's vote alone;</li>
 *   <li>{@link Stage#OPEN} after that: anyone who puts on a Live Eye takes over.</li>
 * </ul>
 * The claim reply says how far in the streamer already is ({@link Times#fromClaim}); the client turns
 * that into "ms until each stage" and the server keeps the deadlines. Pure.
 */
public final class LiveStage {

    public enum Stage { SAFE, VOTE, OPEN }

    /** The relay's defaults, for a relay that does not send its deadlines: 10 and 20 minutes. */
    public static final long DEFAULT_HOLDER_VOTE_MS = 10L * 60_000L;
    public static final long DEFAULT_TAKEOVER_MIN_MS = 20L * 60_000L;

    private LiveStage() {}

    /**
     * How long from now until Live: Vote and until Live: Open. {@link #NEVER}: a stream nobody can
     * take over (the second channel), which stays {@link Stage#SAFE}.
     */
    public record Times(long voteInMs, long openInMs) {
        public static final Times NEVER = new Times(Long.MAX_VALUE, Long.MAX_VALUE);
        public static final Times DEFAULTS = new Times(DEFAULT_HOLDER_VOTE_MS, DEFAULT_TAKEOVER_MIN_MS);

        public Times {
            voteInMs = Math.max(0L, voteInMs);
            openInMs = Math.max(voteInMs, openInMs);
        }

        /**
         * The stages from a claim reply: {@code tenureMs}, {@code holderVoteMs} and {@code takeoverMinMs}.
         * A relay that sends none of them gets the defaults, counted from now; {@code second} (the Two
         * Streams channel, which no claim ever takes over) never leaves Safe.
         */
        public static Times fromClaim(@Nullable JsonObject body, boolean second) {
            if (second) return NEVER;
            long holderVote = num(body, "holderVoteMs");
            long takeoverMin = num(body, "takeoverMinMs");
            if (holderVote < 0 || takeoverMin < 0) return DEFAULTS;
            long tenure = Math.max(0L, num(body, "tenureMs"));
            return new Times(holderVote - tenure, takeoverMin - tenure);
        }

        /** The deadline {@code inMs} from {@code nowMs}, saturating instead of overflowing. */
        public static long deadline(long nowMs, long inMs) {
            return inMs >= Long.MAX_VALUE - nowMs ? Long.MAX_VALUE : nowMs + inMs;
        }
    }

    /** The stage at {@code nowMs}, given the deadlines for Vote and Open. */
    public static Stage at(long nowMs, long voteAtMs, long openAtMs) {
        if (nowMs >= openAtMs) return Stage.OPEN;
        if (nowMs >= voteAtMs) return Stage.VOTE;
        return Stage.SAFE;
    }

    /** A non-negative whole number field, or -1 when absent or not a number. */
    private static long num(@Nullable JsonObject body, String key) {
        if (body == null) return -1L;
        JsonElement e = body.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return -1L;
        long v = e.getAsLong();
        return v < 0 ? -1L : v;
    }
}
