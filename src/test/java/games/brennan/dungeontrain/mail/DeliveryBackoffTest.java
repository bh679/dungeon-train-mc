package games.brennan.dungeontrain.mail;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeliveryBackoffTest {

    private final UUID p = UUID.randomUUID();
    private final UUID groupA = UUID.randomUUID();
    private final UUID groupB = UUID.randomUUID();

    @Test
    void noRoomWaitsAMinuteInTheSameGroup() {
        DeliveryBackoff b = new DeliveryBackoff();
        assertFalse(b.skip(p, groupA, 0));
        b.failed(p, groupA, 0);
        assertTrue(b.skip(p, groupA, 1000));
        assertTrue(b.skip(p, groupA, DeliveryBackoff.WAIT_MS - 1));
        assertFalse(b.skip(p, groupA, DeliveryBackoff.WAIT_MS), "a minute on, look again");
    }

    @Test
    void anotherGroupLooksAtOnce() {
        DeliveryBackoff b = new DeliveryBackoff();
        b.failed(p, groupA, 0);
        assertFalse(b.skip(p, groupB, 10));
        assertFalse(b.skip(p, groupA, 20), "and the wait is gone");
    }

    @Test
    void clearedOnSuccessOrLogout() {
        DeliveryBackoff b = new DeliveryBackoff();
        b.failed(p, groupA, 0);
        b.clear(p);
        assertFalse(b.skip(p, groupA, 1));
    }
}
