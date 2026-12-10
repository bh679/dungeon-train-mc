package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fail-closed parsing of the relay's claim answer, and the body it sends. */
class HackedEchoClaimClientTest {

    @Test
    void onlyABooleanTrueIsAYes() {
        assertTrue(HackedEchoClaimClient.isFirst("{\"first\":true}"));
        assertFalse(HackedEchoClaimClient.isFirst("{\"first\":false,\"reason\":\"released\"}"));
        assertFalse(HackedEchoClaimClient.isFirst("{\"first\":\"true\"}"));
        assertFalse(HackedEchoClaimClient.isFirst("{\"first\":1}"));
        assertFalse(HackedEchoClaimClient.isFirst("{}"));
        assertFalse(HackedEchoClaimClient.isFirst("[true]"));
        assertFalse(HackedEchoClaimClient.isFirst(null));
    }

    @Test
    void retriesFitInsideTheThirtySecondDeadline() {
        long total = 0;
        for (long d : HackedEchoClaimClient.RETRY_DELAYS_SECONDS) total += d + 5; // + each try's timeout
        assertTrue(total + 5 <= 30, "all tries finish before HackedDropClaims destroys the item");
    }

    @Test
    void bodyCarriesClaimIdKeyBareUuidAndRecord() {
        UUID claim = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID by = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
        JsonObject b = HackedEchoClaimClient.body(claim, "0123abcd0123abcd", by, 42);
        assertEquals(claim.toString(), b.get("claimId").getAsString());
        assertEquals("0123abcd0123abcd", b.get("key").getAsString());
        assertEquals("069a79f444e94726a5befca90e38aaf5", b.get("byUuid").getAsString());
        assertEquals(42, b.get("recordId").getAsInt());
    }

    @Test
    void aReleaseYesMustBeSignedOverThisVeryClaim() throws Exception {
        java.security.KeyPair k = SignedRelayDocTestSupport.keys();
        UUID claim = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID by = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
        JsonObject sent = HackedEchoClaimClient.body(claim, "0123ABCD0123abcd", by, 42);
        JsonObject doc = new JsonObject();
        doc.addProperty("claimId", claim.toString());
        doc.addProperty("key", "0123abcd0123abcd");
        doc.addProperty("recordId", 42);
        JsonObject yes = SignedRelayDocTestSupport.answer(k, HackedEchoClaimClient.KIND, "069a79f444e94726a5befca90e38aaf5", 5000, doc);
        assertTrue(HackedEchoClaimClient.signedFor(yes, sent, 1000, k.getPublic()));

        JsonObject otherClaim = HackedEchoClaimClient.body(UUID.randomUUID(), "0123abcd0123abcd", by, 42);
        assertFalse(HackedEchoClaimClient.signedFor(yes, otherClaim, 1000, k.getPublic()), "a yes to another claim");
        JsonObject otherKey = HackedEchoClaimClient.body(claim, "ffffffffffffffff", by, 42);
        assertFalse(HackedEchoClaimClient.signedFor(yes, otherKey, 1000, k.getPublic()), "a yes for another item");
        JsonObject wrongKind = SignedRelayDocTestSupport.answer(k, "restore-claim", "069a79f444e94726a5befca90e38aaf5", 5000, doc);
        assertFalse(HackedEchoClaimClient.signedFor(wrongKind, sent, 1000, k.getPublic()), "another kind of document");

        // Release: a plain yes (an old relay, or anyone else's) is a no. Dev: the plain yes still works.
        assertFalse(HackedEchoClaimClient.accepts("{\"first\":true}", sent, false, 1000));
        assertTrue(HackedEchoClaimClient.accepts("{\"first\":true}", sent, true, 1000));
        assertFalse(HackedEchoClaimClient.accepts("{\"first\":false}", sent, true, 1000));
        assertFalse(HackedEchoClaimClient.accepts(yes.toString(), sent, false, 1000), "test key is not the relay's key");
        assertFalse(HackedEchoClaimClient.accepts("not json", sent, false, 1000));
    }
}
