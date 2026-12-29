package games.brennan.dungeontrain.archivebot.archive;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Programs a player unlocked by handing a bot a book while the archive was closed. Handing a book in no
 * longer opens the screen, so the unlock is celebrated the next time they open it, once.
 */
final class ArchiveCelebrations {

    private final Map<UUID, String> pending = new ConcurrentHashMap<>();

    /** Remember {@code programId} for {@code player}'s next open (the newest unlock wins). */
    void remember(UUID player, String programId) {
        if (programId == null || programId.isEmpty()) return;
        pending.put(player, programId);
    }

    /** Drop {@code player}'s remembered unlock: an advancement reset uninstalled it. */
    void forget(UUID player) {
        pending.remove(player);
    }

    /** What to celebrate on this open: {@code justUnlocked} if set, else a remembered unlock (then forgotten). */
    String take(UUID player, String justUnlocked) {
        String remembered = pending.remove(player);
        if (justUnlocked != null && !justUnlocked.isEmpty()) return justUnlocked;
        return remembered == null ? "" : remembered;
    }
}
