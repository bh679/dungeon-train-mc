package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketPlayerDataTest {

    private static MarketPlayerData.Escrow escrow(String idem) {
        return new MarketPlayerData.Escrow(idem, "proven:x", "list", List.of(), 3, "{}", 1L);
    }

    @Test
    void changesReturnNewValuesAndLeaveTheOldOneAlone() {
        MarketPlayerData a = MarketPlayerData.EMPTY;
        MarketPlayerData b = a.withEscrow(escrow("k1"));
        assertTrue(a.isEmpty());
        assertEquals(1, b.escrows().size());
        assertTrue(b.withoutEscrow("k1").escrows().isEmpty());
    }

    @Test
    void sameKeyReplacesRatherThanDuplicates() {
        MarketPlayerData d = MarketPlayerData.EMPTY.withEscrow(escrow("k1")).withEscrow(escrow("k1"));
        assertEquals(1, d.escrows().size());
    }

    @Test
    void deliveredTokensAreRememberedOnceAndNeverEvicted() {
        MarketPlayerData d = MarketPlayerData.EMPTY.withDelivered("a", "t").withDelivered("a", "t");
        assertEquals(1, d.delivered().size());
        for (int i = 0; i < MarketPlayerData.MAX_DELIVERED + 10; i++) d = d.withDelivered(i % 2 == 0 ? "a" : "b", "t" + i);
        assertTrue(d.hasDelivered("t0"), "an unconfirmed token is never dropped to make room");
        assertEquals(0, d.deliveryRoom(), "a full record claims nothing more");
        assertEquals(MarketPlayerData.MAX_DELIVERED + 11, d.delivered().size());
        List<String> confirmed = java.util.stream.IntStream.range(0, 20).mapToObj(i -> "t" + i).toList();
        assertEquals(9, d.withoutDelivered(confirmed).deliveryRoom(), "room comes back as the relay confirms");
        assertTrue(d.deliveredFor("a").stream().allMatch(t -> t.equals("t") || Integer.parseInt(t.substring(1)) % 2 == 0),
            "acks go only as the account a lot was delivered under");
    }

    @Test
    void aStampMakesTheRecordWorthSavingAndKeepsEverythingElse() {
        MarketPlayerData d = MarketPlayerData.EMPTY.withEscrow(escrow("k1")).withStamp("w".repeat(32), 4);
        assertEquals(4, d.seq());
        assertEquals(1, d.escrows().size());
        assertFalse(MarketPlayerData.EMPTY.withStamp("w", 1).isEmpty());
        assertEquals(4, d.withoutEscrow("k1").withDelivered("a", "t").seq(), "changes keep the stamp");
    }

    @Test
    void anEscrowBindsToTheAccountItIsSentAs() {
        MarketPlayerData.Escrow e = new MarketPlayerData.Escrow("k", "", "list", List.of(), 0, "{}", 1L);
        assertEquals("proven:x", e.withAccount("proven:x").account());
    }
}
