package games.brennan.dungeontrain.archivebot;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The bot moves on: a catalogued target is skipped for the cooldown, and only the last few are kept. */
class ArchiveBotMemoryTest {

    @Test
    void cooldownExpires() {
        ArchiveBotMemory memory = new ArchiveBotMemory();
        memory.remember(7L, 100L);
        assertTrue(memory.recent(7L));
        memory.tick(100L + ArchiveBotMemory.COOLDOWN_TICKS);
        assertFalse(memory.recent(7L));
    }

    @Test
    void oldestIsForgottenPastTheCap() {
        ArchiveBotMemory memory = new ArchiveBotMemory();
        for (long k = 0; k <= ArchiveBotMemory.SIZE; k++) memory.remember(k, 10L);
        assertFalse(memory.recent(0L));
        assertTrue(memory.recent(ArchiveBotMemory.SIZE));
    }
}
