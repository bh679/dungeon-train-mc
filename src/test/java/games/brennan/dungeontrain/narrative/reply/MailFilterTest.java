package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.narrative.SharedBookPool;
import games.brennan.dungeontrain.narrative.SharedBookPool.PoolBook;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailFilterTest {

    private static PoolBook book(boolean kidSafe, boolean political) {
        return new PoolBook(7, "Re:\"x\"", "a", List.of("p"), "en", 0, kidSafe, political,
            SharedBookPool.STATUS_UNKNOWN, false, 0, 0);
    }

    @Test
    void kidModeGetsOnlyKidSafeLetters() {
        assertTrue(MailFilter.allowed(book(true, false), true, false));
        assertFalse(MailFilter.allowed(book(false, false), true, false));
    }

    @Test
    void politicalFilterKeepsPoliticalLettersOut() {
        assertFalse(MailFilter.allowed(book(true, true), false, true));
        assertFalse(MailFilter.allowed(book(true, true), true, true));
        assertTrue(MailFilter.allowed(book(true, true), false, false));
    }

    @Test
    void adultWithNoFilterGetsEverything() {
        assertTrue(MailFilter.allowed(book(false, true), false, false));
        assertFalse(MailFilter.allowed(null, false, false));
    }
}
