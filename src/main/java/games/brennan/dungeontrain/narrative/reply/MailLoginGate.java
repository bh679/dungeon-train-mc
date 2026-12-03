package games.brennan.dungeontrain.narrative.reply;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Holds a player's mail back at login until the server knows which letters they already have. The client
 * sends its held ids once per login ({@code MailHeldSyncPacket}, even when empty); until it arrives, or
 * {@link #FALLBACK_MS} pass (a client that never sends), the player has no mail and no mail is fetched.
 *
 * <p>Each login gets a new generation, so a fetch started in one session can be told apart from the next
 * one (a quick relog) and dropped.</p>
 */
public final class MailLoginGate {

    static final long FALLBACK_MS = 30_000L;

    private record Entry(long loginAt, long generation, boolean synced) {}

    private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();
    private long nextGeneration = 1;

    /** A login: closed until the sync. Returns its generation. */
    public synchronized long login(UUID player, long now) {
        long gen = nextGeneration++;
        entries.put(player, new Entry(now, gen, false));
        return gen;
    }

    /** The client's held ids arrived. True only for the first sync of this login (later ones are ignored). */
    public synchronized boolean acceptSync(UUID player, long now) {
        Entry e = entries.get(player);
        if (e == null) {
            entries.put(player, new Entry(now, nextGeneration++, true));
            return true;
        }
        if (e.synced()) return false;
        entries.put(player, new Entry(e.loginAt(), e.generation(), true));
        return true;
    }

    /** May this player's mail be fetched and offered now? */
    public boolean open(UUID player, long now) {
        Entry e = entries.get(player);
        return e != null && (e.synced() || now - e.loginAt() >= FALLBACK_MS);
    }

    public boolean synced(UUID player) {
        Entry e = entries.get(player);
        return e != null && e.synced();
    }

    /** The current login's generation; 0 when the player is not logged in. */
    public long generation(UUID player) {
        Entry e = entries.get(player);
        return e == null ? 0L : e.generation();
    }

    public void logout(UUID player) {
        entries.remove(player);
    }

    public void clear() {
        entries.clear();
    }
}
