package games.brennan.dungeontrain.perfhelp;

import javax.annotation.Nullable;
import java.util.List;

/**
 * One step of what became of performance advice: it was shown, the player changed something, or the
 * before/after numbers are in. Made on the client ({@code client.perf.help}), posted by the server
 * ({@code discord.PerformanceHelpReport}).
 *
 * @param eventId this event, 16 hex characters: the relay stores a resent one once
 * @param watchId the advice it belongs to, 16 hex characters
 * @param tips    what was suggested ({@link Kind#ADVICE})
 * @param clicked the buttons pressed since the last event ({@link Kind#CHANGE})
 * @param changes settings that moved: since the last event, or since the advice for a follow-up
 * @param before  how the game ran up to the advice; null when there was too little play to say
 * @param after   how it ran since the last change ({@link Kind#FOLLOW_UP})
 */
public record PerfHelpEvent(Kind kind, String eventId, String watchId, PerfSource source, List<PerfTip> tips,
                            List<PerfTip> clicked, List<PerfChange> changes,
                            @Nullable PerfMeasure before, @Nullable PerfMeasure after) {

    public enum Kind {
        ADVICE, CHANGE, FOLLOW_UP;

        /** The relay's name for it. */
        public String id() {
            return this == FOLLOW_UP ? "followup" : name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** More than there are settings or tips. */
    public static final int MAX_LIST = 24;

    public PerfHelpEvent {
        tips = tips.stream().limit(MAX_LIST).toList();
        clicked = clicked.stream().limit(MAX_LIST).toList();
        changes = changes.stream().limit(MAX_LIST).toList();
    }

    public static boolean isId(@Nullable String id) {
        return id != null && id.matches("[0-9a-f]{16}");
    }
}
