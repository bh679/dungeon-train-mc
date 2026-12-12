package games.brennan.dungeontrain.builder.relay;

import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A proof the relay refused is dropped; a newer one that already replaced it is kept. */
class RelayOwnerProofForgetTest {

    private static final String RELAY = "https://relay.test/cap";

    @Test
    void aRefusedProofIsForgotten() {
        UUID uuid = UUID.randomUUID();
        RelayOwnerProof.cacheForTest(RELAY, uuid, new SharedCarriageClient.OwnerProof("Ash", "00000000aa"));
        RelayOwnerProof.forgetRefused(RELAY, uuid, "00000000aa");
        assertNull(RelayOwnerProof.cachedForTest(RELAY, uuid));
    }

    @Test
    void aLateRefusalOfAnOldProofKeepsTheNewOne() {
        UUID uuid = UUID.randomUUID();
        SharedCarriageClient.OwnerProof fresh = new SharedCarriageClient.OwnerProof("Ash", "00000000bb");
        RelayOwnerProof.cacheForTest(RELAY, uuid, fresh);
        RelayOwnerProof.forgetRefused(RELAY, uuid, "00000000aa");
        assertEquals(fresh, RelayOwnerProof.cachedForTest(RELAY, uuid));
    }

    @Test
    void anotherRelayOrPlayerIsUntouched() {
        UUID uuid = UUID.randomUUID();
        SharedCarriageClient.OwnerProof proof = new SharedCarriageClient.OwnerProof("Ash", "00000000cc");
        RelayOwnerProof.cacheForTest(RELAY, uuid, proof);
        RelayOwnerProof.forgetRefused("https://other.test/cap", uuid, "00000000cc");
        RelayOwnerProof.forgetRefused(RELAY, UUID.randomUUID(), "00000000cc");
        assertEquals(proof, RelayOwnerProof.cachedForTest(RELAY, uuid));
    }
}
