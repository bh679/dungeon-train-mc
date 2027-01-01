package games.brennan.dungeontrain.client.live;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Who died in the Live chat room this client is in, for {@link LiveHonourChat}: every death line the relay sent in
 * the last {@link #WINDOW_MS}, until this player planted a flower for it. Kept by the line's seq, so it means
 * nothing once the room changes ({@link #clear}). Client thread only; pure but for the state.
 */
final class LiveRecentDeaths {

    static final long WINDOW_MS = 5 * 60 * 1000;
    /** When a death stops taking flowers here: just inside the relay's 8 minutes ({@code live-chat-death.js}, RESPECTS_MS). */
    static final long CLOSES_MS = 7 * 60 * 1000 + 30 * 1000;
    /** Most names offered at once: more would fill the chat. */
    static final int MAX_LISTED = 8;
    private static final int MAX_KEPT = 64;

    /** {@code name} died as line {@code seq}, read here at {@code atMs}. */
    record Entry(long seq, String name, long atMs) {

        /** How much longer at {@code now} a flower may be planted for this death; 0 or less once it has closed. */
        long openForMs(long now) {
            return atMs + CLOSES_MS - now;
        }
    }

    private final Map<Long, Entry> bySeq = new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Entry> eldest) {
            return size() > MAX_KEPT;
        }
    };

    void add(long seq, String name, long now) {
        bySeq.put(seq, new Entry(seq, name, now));
    }

    /** Honoured here, or its line deleted by a moderator: not offered again. */
    void remove(long seq) {
        bySeq.remove(seq);
    }

    void clear() {
        bySeq.clear();
    }

    /** The deaths still recent at {@code now}, newest first: one per name, never {@code me}. */
    List<Entry> recent(String me, long now) {
        List<Entry> newestFirst = new ArrayList<>(bySeq.values()).reversed();
        Set<String> names = new HashSet<>(Set.of(me.toLowerCase(Locale.ROOT)));
        return newestFirst.stream()
            .filter(e -> now - e.atMs() <= WINDOW_MS)
            .filter(e -> names.add(e.name().toLowerCase(Locale.ROOT)))
            .limit(MAX_LISTED)
            .toList();
    }
}
