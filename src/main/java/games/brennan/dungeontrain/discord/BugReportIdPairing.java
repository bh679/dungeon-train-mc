package games.brennan.dungeontrain.discord;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Gives a bug-question survey answer and the logs it sends the same {@link BugReportId}. Discord Presence
 * records the answer first; the client then collects its logs and sends them a few seconds later
 * ({@code BugLogReporter}). So the answer leaves its id waiting, and the next log upload from that player
 * within {@link #WINDOW_MS} takes it. A log upload with no answer waiting (the lag prompt's own upload, a
 * late one) gets a fresh id and leaves nothing behind, so it can never hand its id to a later answer.
 *
 * <p>Server thread only in practice; synchronized so tests and stray callers stay safe.</p>
 */
public final class BugReportIdPairing {

    /** How long an answer's id waits for its logs. Collection takes seconds; this leaves room for a slow disk. */
    static final long WINDOW_MS = 2 * 60 * 1000L;

    private record Pending(String id, long createdMs) {}

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private BugReportIdPairing() {}

    /** The id for a survey answer to the bug question that will send logs; left waiting for them. */
    public static String forSurveyAnswer(UUID player) {
        return answer(player, System.currentTimeMillis(), BugReportId::generate);
    }

    /** The id for a log upload: its answer's, if one is waiting, else a fresh one. */
    public static String forLogs(UUID player) {
        return logs(player, System.currentTimeMillis(), BugReportId::generate);
    }

    static synchronized String answer(UUID player, long now, Supplier<String> mint) {
        String id = mint.get();
        PENDING.put(player, new Pending(id, now)); // a newer answer replaces an unclaimed older one
        return id;
    }

    static synchronized String logs(UUID player, long now, Supplier<String> mint) {
        Pending p = PENDING.remove(player);
        if (p != null && now >= p.createdMs() && now - p.createdMs() <= WINDOW_MS) {
            return p.id();
        }
        return mint.get();
    }

    /** Test hook. */
    static synchronized void clear() {
        PENDING.clear();
    }

    /** Test hook: the id waiting for {@code player}'s logs, or null. */
    @Nullable
    static synchronized String pending(UUID player) {
        Pending p = PENDING.get(player);
        return p == null ? null : p.id();
    }
}
