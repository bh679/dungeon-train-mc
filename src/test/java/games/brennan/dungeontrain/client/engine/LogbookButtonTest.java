package games.brennan.dungeontrain.client.engine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The count on the book, as a stack of items shows it. */
class LogbookButtonTest {

    @Test
    void countsLikeAStack() {
        assertEquals("", LogbookButton.countLabel(0));
        assertEquals("6", LogbookButton.countLabel(6));
        assertEquals("99", LogbookButton.countLabel(99));
        assertEquals("99+", LogbookButton.countLabel(100));
    }
}
