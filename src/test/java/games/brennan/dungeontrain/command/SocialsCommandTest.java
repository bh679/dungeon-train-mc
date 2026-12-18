package games.brennan.dungeontrain.command;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SocialsCommandTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    @Test
    @DisplayName("once a minute for the server, once per five minutes per player")
    void throttles() {
        SocialsCommand.Throttle t = new SocialsCommand.Throttle();
        assertEquals(0, t.waitMs(A, false, 0));
        assertEquals(SocialsCommand.SERVER_MS, t.waitMs(B, false, 0));
        assertEquals(0, t.waitMs(B, false, SocialsCommand.SERVER_MS));
        long left = t.waitMs(A, false, SocialsCommand.SERVER_MS * 2 + 1);
        assertEquals(SocialsCommand.PLAYER_MS - SocialsCommand.SERVER_MS * 2 - 1, left);
        assertEquals(0, t.waitMs(A, false, SocialsCommand.PLAYER_MS));
    }

    @Test
    @DisplayName("an operator is never throttled and starts no timer")
    void operatorExempt() {
        SocialsCommand.Throttle t = new SocialsCommand.Throttle();
        assertEquals(0, t.waitMs(A, true, 0));
        assertEquals(0, t.waitMs(A, true, 1));
        assertEquals(0, t.waitMs(B, false, 2));
    }

    @Test
    @DisplayName("waits read as minutes and seconds")
    void waitText() {
        assertEquals("1s", SocialsCommand.waitText(1));
        assertEquals("40s", SocialsCommand.waitText(40_000));
        assertEquals("1m 40s", SocialsCommand.waitText(100_000));
        assertTrue(SocialsCommand.waitText(0).endsWith("s"));
    }
}
