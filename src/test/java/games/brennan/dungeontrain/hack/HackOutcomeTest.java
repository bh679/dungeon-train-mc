package games.brennan.dungeontrain.hack;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HackOutcomeTest {

    @Test
    void parsesOutcomesAndSkipsBadOnes() {
        List<HackOutcome> out = HackOutcome.parse("{\"outcomes\":["
            + "{\"id\":3,\"incidentId\":9,\"decision\":\"keep\",\"fingerprint\":\"ab\"},"
            + "{\"id\":4,\"incidentId\":9,\"decision\":\"remove\",\"fingerprint\":null},"
            + "{\"decision\":\"keep\"},"
            + "\"junk\"]}");
        assertEquals(2, out.size());
        assertTrue(out.get(0).keep());
        assertEquals("ab", out.get(0).fingerprint());
        assertFalse(out.get(1).keep());
        assertEquals("", out.get(1).fingerprint());
    }

    @Test
    void emptyOrOddBodiesGiveNothing() {
        assertTrue(HackOutcome.parse(null).isEmpty());
        assertTrue(HackOutcome.parse("").isEmpty());
        assertTrue(HackOutcome.parse("[]").isEmpty());
        assertTrue(HackOutcome.parse("{\"ok\":true}").isEmpty());
    }

    @Test
    void isReplyOnlyForAnOutcomesObject() {
        assertTrue(HackOutcome.isReply("{\"outcomes\":[]}"));
        assertFalse(HackOutcome.isReply("{\"error\":\"not_found\"}"));
        assertFalse(HackOutcome.isReply("<html>Moved</html>"));
        assertFalse(HackOutcome.isReply(""));
        assertFalse(HackOutcome.isReply(null));
    }

    @Test
    void readsTheReplyMessageAndTheReplyDecision() {
        List<HackOutcome> out = HackOutcome.parse("{\"outcomes\":["
            + "{\"id\":5,\"incidentId\":9,\"decision\":\"reply\",\"fingerprint\":\"\",\"message\":\"Thanks!\"},"
            + "{\"id\":6,\"incidentId\":9,\"decision\":\"dismiss\",\"message\":null},"
            + "{\"id\":7,\"incidentId\":9,\"decision\":\"keep\"}]}");
        assertEquals(3, out.size());
        assertTrue(out.get(0).isReplyOnly());
        assertEquals("Thanks!", out.get(0).message());
        assertFalse(out.get(1).isReplyOnly());
        assertEquals("", out.get(1).message());
        assertEquals("", out.get(2).message());
    }
}
