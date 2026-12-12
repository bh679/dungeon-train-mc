package games.brennan.dungeontrain.mail;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One player's letters that have left the mailbox (shot out of its face, or dropped when it was mined)
 * but are not in their hands yet. They are not offered again while in transit; picking one up makes it
 * held. One that is never picked up (it despawned, or rode away in a culled carriage) goes back to unheld
 * after {@link #EXPIRY_MS}, a little longer than a dropped item lasts. Not thread-safe: server thread.
 */
public final class InTransit {

    /** A dropped item lives 5 minutes; give it one more. */
    public static final long EXPIRY_MS = 6L * 60_000L;

    private final Map<Integer, Long> since = new LinkedHashMap<>();

    public void add(int id, long now) {
        if (id > 0) since.put(id, now);
    }

    /** Picked up (or otherwise held): true when it was in transit. */
    public boolean remove(int id) {
        return since.remove(id) != null;
    }

    public boolean contains(int id, long now) {
        Long t = since.get(id);
        return t != null && now - t < EXPIRY_MS;
    }

    /** Drop the expired ones; returns them. */
    public List<Integer> expire(long now) {
        List<Integer> out = new ArrayList<>();
        since.entrySet().removeIf(e -> {
            if (now - e.getValue() < EXPIRY_MS) return false;
            out.add(e.getKey());
            return true;
        });
        return out;
    }

    public int size() {
        return since.size();
    }

    public boolean isEmpty() {
        return since.isEmpty();
    }
}
