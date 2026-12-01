package games.brennan.dungeontrain.narrative.reply;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyUnlockTest {

    @Test
    void lockedForAPlayerWhoHasNeverWrittenABook() {
        assertFalse(ReplyUnlock.unlocked(0L, 0, false));
    }

    @Test
    void aBookFromAnEarlierLifeUnlocks() {
        assertTrue(ReplyUnlock.unlocked(1L, 0, false));
    }

    @Test
    void aBookThisLifeUnlocksWithoutDying() {
        assertTrue(ReplyUnlock.unlocked(0L, 1, false));
    }

    @Test
    void aSigningAdvancementUnlocksAfterARelog() {
        assertTrue(ReplyUnlock.unlocked(0L, 0, true));
    }
}
