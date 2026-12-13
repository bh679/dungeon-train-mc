package games.brennan.dungeontrain.discord;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Gives a bug-question survey answer and the logs it sends the same {@link BugReportId}. The two arrive
 * separately: Discord Presence records the answer, then the client collects its logs and sends them a few
 * seconds later ({@code BugLogReporter}). Whichever side comes first mints the id; the other takes it if
 * it arrives within {@link #WINDOW_MS} and its own side hasn't been used yet. Anything else (an expired
 * pairing, a second answer, logs with no answer) gets a fresh id.
 *
 * <p>Server thread only in practice; synchronized so tests and stray callers stay safe.</p>
 */
public final class BugReportIdPairing {

    /** How long one side waits for the other. Log collection takes seconds; this leaves plenty of room. */
    static final long WINDOW_MS = 5 * 60 * 1000L;

    private record Pending(String id, long createdMs, boolean surveyTaken, boolean logsTaken) {}

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private BugReportIdPairing() {}

    /** The id for a survey answer to the bug question that will send logs. */
    public static String forSurveyAnswer(UUID player) {
        return take(player, true, System.currentTimeMillis(), BugReportId::generate);
    }

    /** The id for a survey-path log upload. */
    public static String forLogs(UUID player) {
        return take(player, false, System.currentTimeMillis(), BugReportId::generate);
    }

    static synchronized String take(UUID player, boolean survey, long now, Supplier<String> mint) {
        Pending p = PENDING.get(player);
        boolean usable = p != null && now - p.createdMs() <= WINDOW_MS && now >= p.createdMs()
                && !(survey ? p.surveyTaken() : p.logsTaken());
        if (usable) {
            PENDING.remove(player); // both sides now have it
            return p.id();
        }
        String id = mint.get();
        PENDING.put(player, new Pending(id, now, survey, !survey));
        return id;
    }

    /** Test hook. */
    static synchronized void clear() {
        PENDING.clear();
    }

    /** Test hook: the id waiting for {@code player}'s other side, or null. */
    @Nullable
    static synchronized String pending(UUID player) {
        Pending p = PENDING.get(player);
        return p == null ? null : p.id();
    }
}
