package games.brennan.dungeontrain.mail;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InTransitTest {

    @Test
    void aLetterOutOfTheBoxIsNotOfferedWhileItTravels() {
        InTransit t = new InTransit();
        t.add(5, 1000);
        assertTrue(t.contains(5, 1000 + InTransit.EXPIRY_MS - 1));
    }

    @Test
    void pickingItUpTakesItOutOfTransit() {
        InTransit t = new InTransit();
        t.add(5, 0);
        assertTrue(t.remove(5), "picked up: was travelling, now held");
        assertFalse(t.remove(5));
        assertFalse(t.contains(5, 1));
    }

    @Test
    void oneNeverPickedUpComesBack() {
        InTransit t = new InTransit();
        t.add(5, 0);
        t.add(6, 60_000);
        assertFalse(t.contains(5, InTransit.EXPIRY_MS));
        assertEquals(List.of(5), t.expire(InTransit.EXPIRY_MS));
        assertEquals(1, t.size());
        assertTrue(t.contains(6, InTransit.EXPIRY_MS));
    }
}
