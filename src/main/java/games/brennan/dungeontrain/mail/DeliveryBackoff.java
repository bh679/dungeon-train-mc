package games.brennan.dungeontrain.mail;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * After a mailbox could not be placed for a player (no room in the groups near them), don't look again
 * every second: wait until they are on another carriage group, or {@link #WAIT_MS} pass.
 */
public final class DeliveryBackoff {

    static final long WAIT_MS = 60_000L;

    private record Entry(Object group, long until) {}

    private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();

    /** Should this player's delivery be skipped now, standing in {@code group}? */
    public boolean skip(UUID player, Object group, long now) {
        Entry e = entries.get(player);
        if (e == null) return false;
        if (!Objects.equals(e.group(), group) || now >= e.until()) {
            entries.remove(player);
            return false;
        }
        return true;
    }

    public void failed(UUID player, Object group, long now) {
        entries.put(player, new Entry(group, now + WAIT_MS));
    }

    public void clear(UUID player) {
        entries.remove(player);
    }

    public void clearAll() {
        entries.clear();
    }
}
