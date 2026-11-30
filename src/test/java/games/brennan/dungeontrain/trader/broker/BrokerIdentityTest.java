package games.brennan.dungeontrain.trader.broker;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link BrokerIdentity}: each broker is a different person, the same one per carriage cell. */
final class BrokerIdentityTest {

    @Test
    @DisplayName("same seed, carriage and cell roll the same broker")
    void deterministic() {
        assertEquals(BrokerIdentity.roll(7L, 120, 33L), BrokerIdentity.roll(7L, 120, 33L));
        UUID id = UUID.randomUUID();
        assertEquals(BrokerIdentity.fromUuid(id), BrokerIdentity.fromUuid(id));
    }

    @Test
    @DisplayName("neighbouring carriages and cells roll different brokers")
    void different() {
        assertNotEquals(BrokerIdentity.roll(7L, 120, 33L), BrokerIdentity.roll(7L, 121, 33L));
        assertNotEquals(BrokerIdentity.roll(7L, 120, 33L), BrokerIdentity.roll(7L, 120, 34L));
        assertNotEquals(BrokerIdentity.roll(7L, 120, 33L).browseSeed(), BrokerIdentity.roll(8L, 120, 33L).browseSeed());
    }

    @Test
    @DisplayName("every name, coat and parrot colour turns up")
    void fullCoverage() {
        Set<Integer> names = new HashSet<>();
        Set<Integer> coats = new HashSet<>();
        Set<Integer> parrots = new HashSet<>();
        for (int i = 0; i < 5_000; i++) {
            BrokerIdentity b = BrokerIdentity.roll(3L, i, 0L);
            names.add(b.nameIndex());
            coats.add(b.coat());
            parrots.add(b.parrot());
        }
        assertEquals(BrokerIdentity.NAMES.size(), names.size());
        assertEquals(BrokerIdentity.Coat.values().length, coats.size());
        assertEquals(BrokerIdentity.PARROT_COLOURS, parrots.size());
    }

    @Test
    @DisplayName("names are unique and free of long dashes")
    void names() {
        assertEquals(BrokerIdentity.NAMES.size(), new HashSet<>(BrokerIdentity.NAMES).size());
        for (String n : BrokerIdentity.NAMES) {
            assertTrue(n.indexOf('—') < 0 && n.indexOf('–') < 0, n);
        }
    }

    @Test
    @DisplayName("out-of-range saved indices wrap instead of throwing")
    void wraps() {
        BrokerIdentity b = new BrokerIdentity(-1, 99, 7, 0L);
        assertEquals(BrokerIdentity.NAMES.size() - 1, b.nameIndex());
        assertTrue(b.coat() < BrokerIdentity.Coat.values().length);
        assertEquals(2, b.parrot());
    }
}
