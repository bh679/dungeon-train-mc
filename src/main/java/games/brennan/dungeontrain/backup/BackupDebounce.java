package games.brennan.dungeontrain.backup;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * When to take an Ender Chest change backup. Pure (times passed in); one instance, server thread only.
 *
 * <p>Each change (re)starts a {@link #QUIET_MS} countdown, so a burst of edits makes one backup once the
 * player stops. A backup is never taken within {@link #COOLDOWN_MS} of the last one: changes in that
 * window are still noted, and the backup waits until both the countdown and the cooldown are over.</p>
 */
public final class BackupDebounce {

    public static final long QUIET_MS = 30_000L;
    public static final long COOLDOWN_MS = 120_000L;

    private final Map<UUID, Long> lastChange = new HashMap<>();
    private final Map<UUID, Long> lastBackup = new HashMap<>();

    /** The player's Ender Chest changed at {@code now}: (re)start their countdown. */
    public void changed(UUID player, long now) {
        lastChange.put(player, now);
    }

    /** When a pending backup for {@code player} is due, or -1 if none is pending. */
    public long dueAt(UUID player) {
        Long change = lastChange.get(player);
        if (change == null) return -1;
        long due = change + QUIET_MS;
        Long backup = lastBackup.get(player);
        return backup == null ? due : Math.max(due, backup + COOLDOWN_MS);
    }

    /** Players whose backup is due at {@code now}. Does not clear them: call {@link #ran} for each one taken. */
    public List<UUID> due(long now) {
        List<UUID> out = new ArrayList<>();
        for (UUID u : lastChange.keySet()) {
            if (now >= dueAt(u)) out.add(u);
        }
        return out;
    }

    /** A backup of {@code player} was taken at {@code now}: nothing pending, cooldown starts. */
    public void ran(UUID player, long now) {
        lastChange.remove(player);
        lastBackup.put(player, now);
    }

    /** Drop a pending change without backing up (player left: the logout backup covers it). */
    public void forget(UUID player) {
        lastChange.remove(player);
        lastBackup.remove(player);
    }

    public boolean pending(UUID player) {
        return lastChange.containsKey(player);
    }
}
