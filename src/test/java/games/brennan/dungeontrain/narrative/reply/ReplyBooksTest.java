package games.brennan.dungeontrain.narrative.reply;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyBooksTest {

    @Test
    void onlyTheReplyShapeCountsAsAReplyRelay() {
        assertTrue(ReplyBooks.hasBooksArray("{\"books\":[]}"));
        assertFalse(ReplyBooks.hasBooksArray("{\"error\":\"not_found\"}"));
        assertFalse(ReplyBooks.hasBooksArray("<html>proxy page</html>"));
        assertFalse(ReplyBooks.hasBooksArray("{\"books\":{}}"));
    }

    @Test
    void parsesRepliesAndSkipsOrdinaryBooks() {
        String body = "{\"books\":["
                + "{\"id\":7,\"title\":\"Re:\\\"X 2\\\"\",\"author\":\"Dev\",\"pages\":[\"Alex,\\nhi\"],\"ts\":5,"
                + "\"replyTo\":2,\"rootId\":1,\"rootTitle\":\"X\"},"
                + "{\"id\":8,\"title\":\"Plain\",\"author\":\"Z\",\"pages\":[\"p\"]}]}";
        var out = ReplyBooks.parseResponse(body);
        assertEquals(1, out.size());
        assertEquals(7, out.get(0).id());
        assertEquals(2, out.get(0).replyTo());
        assertEquals(1, out.get(0).rootId());
        assertEquals("X", out.get(0).rootTitle());
        assertEquals(5L, out.get(0).ts());
    }
}
