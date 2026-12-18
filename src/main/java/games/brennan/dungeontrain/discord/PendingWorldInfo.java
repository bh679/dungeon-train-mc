package games.brennan.dungeontrain.discord;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Which joining players' world-info reports are waiting for their client's content mode, and which
 * have gone out. The join message is built before the client's sync lands, so a report sent there says
 * "kid" for everyone ({@link games.brennan.dungeontrain.event.ContentModeMirror}'s fail-safe). Holds
 * no game objects, so it is unit-tested. Server thread only.
 */
final class PendingWorldInfo {

    /** How long a report waits for a client that never says (an older Dungeon Train): 10 seconds. */
    static final int WAIT_TICKS = 200;

    private record Held(String name, int sinceTick) {}

    private final Map<UUID, Held> held = new HashMap<>();
    /** Players reported this session, by name, so a later mode change can report again. */
    private final Map<UUID, String> reported = new HashMap<>();

    /** A player joined. True to report now, false when the report waits for their mode. */
    boolean joined(UUID id, String name, boolean modeKnown, int tick) {
        if (!modeKnown) {
            held.put(id, new Held(name, tick));
            return false;
        }
        held.remove(id);
        reported.put(id, name);
        return true;
    }

    /** The client said its mode: the name to report under, or null when there is nothing new to say. */
    @Nullable
    String modeArrived(UUID id, boolean changed) {
        Held waiting = held.remove(id);
        if (waiting != null) {
            reported.put(id, waiting.name());
            return waiting.name();
        }
        return changed ? reported.get(id) : null;
    }

    /** Players whose wait is over, by name. They count as reported from here. */
    Map<UUID, String> expired(int tick) {
        if (held.isEmpty()) return Map.of();
        Map<UUID, String> out = new HashMap<>();
        for (Iterator<Map.Entry<UUID, Held>> it = held.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Held> e = it.next();
            if (tick - e.getValue().sinceTick() < WAIT_TICKS) continue;
            out.put(e.getKey(), e.getValue().name());
            it.remove();
        }
        reported.putAll(out);
        return out;
    }

    /** The player is leaving: the name to report under when their report never went out, else null. */
    @Nullable
    String left(UUID id) {
        reported.remove(id);
        Held waiting = held.remove(id);
        return waiting == null ? null : waiting.name();
    }

    void clear() {
        held.clear();
        reported.clear();
    }
}
