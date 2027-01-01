package games.brennan.dungeontrain.train;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The world's host goes to the relay as one player: never one player's uuid with another's name. */
class SharedCarriagePoolHostTest {

    @Test
    void aNewHostWithoutConsentDoesNotKeepTheLastOnesName() {
        SharedCarriagePool.setHost("a".repeat(32), "Alice");
        SharedCarriagePool.setHost("b".repeat(32), "");
        assertEquals(new SharedCarriagePool.Host("b".repeat(32), ""), SharedCarriagePool.host());
    }

    @Test
    void nobodyHereChangesNothingNotEvenTheName() {
        SharedCarriagePool.setHost("a".repeat(32), "Alice");
        SharedCarriagePool.setHost("", "Bob");
        assertEquals(new SharedCarriagePool.Host("a".repeat(32), "Alice"), SharedCarriagePool.host());
    }
}
