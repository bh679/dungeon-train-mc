package games.brennan.dungeontrain.narrative.reply;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailLoginGateTest {

    private final UUID p = UUID.randomUUID();

    @Test
    void closedAtLoginUntilTheHeldIdsArrive() {
        MailLoginGate g = new MailLoginGate();
        g.login(p, 1000);
        assertFalse(g.open(p, 1001), "no mail before the client's held ids");
        assertTrue(g.acceptSync(p, 1500));
        assertTrue(g.open(p, 1501));
    }

    @Test
    void onlyTheFirstSyncOfALoginCounts() {
        MailLoginGate g = new MailLoginGate();
        g.login(p, 0);
        assertTrue(g.acceptSync(p, 1));
        assertFalse(g.acceptSync(p, 2), "a second sync is ignored");
        g.login(p, 10);
        assertTrue(g.acceptSync(p, 11), "a new login takes a new one");
    }

    @Test
    void opensByItselfWhenNoSyncComes() {
        MailLoginGate g = new MailLoginGate();
        g.login(p, 0);
        assertFalse(g.open(p, MailLoginGate.FALLBACK_MS - 1));
        assertTrue(g.open(p, MailLoginGate.FALLBACK_MS));
    }

    @Test
    void eachLoginHasItsOwnGenerationAndLogoutCloses() {
        MailLoginGate g = new MailLoginGate();
        long first = g.login(p, 0);
        long second = g.login(p, 5);
        assertNotEquals(first, second, "a fetch from the first session can be told apart");
        assertEquals(second, g.generation(p));
        g.logout(p);
        assertEquals(0L, g.generation(p));
        assertFalse(g.open(p, 1_000_000));
    }
}
