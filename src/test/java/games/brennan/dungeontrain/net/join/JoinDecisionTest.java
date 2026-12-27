package games.brennan.dungeontrain.net.join;

import games.brennan.dungeontrain.config.ContentMode;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.config.ContentMode.ADULT;
import static games.brennan.dungeontrain.config.ContentMode.KID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JoinDecisionTest {

    private static ServerProfile server(boolean internet, ContentMode mode) {
        return new ServerProfile("3f0c2b1e-0000-4000-8000-000000000001", internet, mode);
    }

    @Test
    void theOtherModeIsAlwaysBlockedInBothDirections() {
        for (boolean internet : new boolean[] {true, false}) {
            for (boolean stored : new boolean[] {true, false}) {
                for (boolean before : new boolean[] {true, false}) {
                    assertEquals(JoinDecision.BLOCK_MODE,
                            JoinDecision.decide(server(internet, ADULT), KID, stored, before));
                    assertEquals(JoinDecision.BLOCK_MODE,
                            JoinDecision.decide(server(internet, KID), ADULT, stored, before));
                }
            }
        }
    }

    @Test
    void aServerUsingTheInternetAsksAPlayerWhoseOwnIsOffOnce() {
        assertEquals(JoinDecision.ASK_INTERNET, JoinDecision.decide(server(true, ADULT), ADULT, false, false));
        assertEquals(JoinDecision.JOIN, JoinDecision.decide(server(true, ADULT), ADULT, false, true),
                "accepted on an earlier join");
        assertEquals(JoinDecision.JOIN, JoinDecision.decide(server(true, ADULT), ADULT, true, false),
                "their own setting is already on");
        assertEquals(JoinDecision.ASK_INTERNET, JoinDecision.decide(server(true, KID), KID, false, false));
    }

    @Test
    void aServerNotUsingTheInternetAsksNobody() {
        assertEquals(JoinDecision.JOIN, JoinDecision.decide(server(false, ADULT), ADULT, false, false));
        assertEquals(JoinDecision.JOIN, JoinDecision.decide(server(false, ADULT), ADULT, true, false));
        assertEquals(JoinDecision.JOIN, JoinDecision.decide(server(false, KID), KID, false, false));
    }

    @Test
    void theServerChecksTheAnswerItself() {
        assertTrue(JoinDecision.serverAccepts(server(true, ADULT), ADULT, true));
        assertFalse(JoinDecision.serverAccepts(server(true, ADULT), ADULT, false), "internet not accepted");
        assertTrue(JoinDecision.serverAccepts(server(false, ADULT), ADULT, false), "nothing to accept");
        assertFalse(JoinDecision.serverAccepts(server(true, ADULT), KID, true));
        assertFalse(JoinDecision.serverAccepts(server(false, KID), ADULT, true));
        assertFalse(JoinDecision.serverAccepts(server(false, ADULT), null, true), "an unreadable mode");
    }

    @Test
    void aServerIdIsCleanedForUseAsAFileKey() {
        assertEquals("abc-123", new ServerProfile("abc-123", true, ADULT).serverId());
        assertEquals("etcpasswd", new ServerProfile("../etc/passwd\n", true, ADULT).serverId());
        assertEquals("", new ServerProfile(null, true, ADULT).serverId());
        assertEquals(ServerProfile.MAX_ID_LENGTH, new ServerProfile("a".repeat(500), true, ADULT).serverId().length());
        assertEquals(ADULT, new ServerProfile("x", true, null).mode());
    }
}
