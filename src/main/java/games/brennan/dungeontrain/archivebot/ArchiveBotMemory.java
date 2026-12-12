package games.brennan.dungeontrain.archivebot;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What an Archive Bot catalogued lately, so it moves on: the last {@link #SIZE} targets, each held
 * for {@link #COOLDOWN_TICKS}. Not saved; a reloaded bot simply starts its rounds again.
 */
final class ArchiveBotMemory {

    static final int SIZE = 16;
    static final long COOLDOWN_TICKS = 30L * 20L;

    private final Map<Long, Long> seen = new LinkedHashMap<>(SIZE, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Long> eldest) {
            return size() > SIZE;
        }
    };
    private long now;

    /** Remember {@code key} as catalogued at {@code gameTime}. */
    void remember(long key, long gameTime) {
        now = gameTime;
        seen.remove(key);
        seen.put(key, gameTime);
    }

    /** Advance the clock the cooldowns are judged against. */
    void tick(long gameTime) {
        now = gameTime;
    }

    /** Whether {@code key} was catalogued within the cooldown. */
    boolean recent(long key) {
        Long at = seen.get(key);
        return at != null && now - at < COOLDOWN_TICKS;
    }
}
