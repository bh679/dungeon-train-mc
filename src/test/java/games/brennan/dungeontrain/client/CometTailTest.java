package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The tail of a comet that hit the train: the same point in its fade, five times as long still to go. */
final class CometTailTest {

    @Test
    void theRestOfTheFadeTakesFiveTimesAsLong() {
        int age = 20, lifetime = 60;
        assertEquals(5 * (lifetime - age), CometTail.stretched(lifetime) - CometTail.stretched(age));
    }

    @Test
    void theLookDoesNotJumpAtTheHit() {
        int age = 20, lifetime = 60;
        assertEquals((double) age / lifetime,
            (double) CometTail.stretched(age) / CometTail.stretched(lifetime), 1.0E-9);
    }
}
