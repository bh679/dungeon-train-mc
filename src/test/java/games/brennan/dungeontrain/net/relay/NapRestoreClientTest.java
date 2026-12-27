package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NapRestoreClient}'s wire contract with the relay's nap-restores.js. */
final class NapRestoreClientTest {

    private static final UUID PLAYER = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
    private static final String BARE = "7b7774bd61fc44b59b8b3f38ce70a443";
    private static final UUID NAP = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");
    private static final long NOW = 1_765_600_000_000L;
    private static final String SHA = "ab".repeat(32);

    private static JsonObject doc() {
        JsonObject d = new JsonObject();
        d.addProperty("id", "nr_0a1b2c3d4e5f");
        d.addProperty("napId", NAP.toString().replace("-", ""));
        d.addProperty("slot", "survival-hard");
        d.addProperty("freePlay", true);
        d.addProperty("sha256", SHA);
        return d;
    }

    private static String pending(KeyPair keys, String kind, String uuid, long exp, byte[] blob) throws Exception {
        JsonObject a = SignedRelayDocTestSupport.answer(keys, kind, uuid, exp, doc());
        a.remove("first");
        a.addProperty("blob", Base64.getEncoder().encodeToString(blob));
        return a.toString();
    }

    @Test
    @DisplayName("a signed pending answer reads as an offer with the file beside it")
    void parsesSignedOffer() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        byte[] blob = {0x1f, (byte) 0x8b, 1, 2, 3};
        NapRestoreClient.Offer o = NapRestoreClient.parse(pending(keys, "nap-restore", BARE, NOW + 60_000, blob),
            PLAYER, NOW, keys.getPublic());
        assertEquals("nr_0a1b2c3d4e5f", o.id());
        assertEquals(NAP, o.napId());
        assertEquals("survival-hard", o.slot());
        assertTrue(o.freePlay());
        assertEquals(SHA, o.sha256());
        assertArrayEquals(blob, o.file());
    }

    @Test
    @DisplayName("ignored: none waiting, a wrong key, kind, player, or an expired document")
    void ignoresWhatIsNotItsOwn() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        KeyPair other = SignedRelayDocTestSupport.keys();
        byte[] blob = {1};
        assertNull(NapRestoreClient.parse("{\"ok\":true,\"restore\":null}", PLAYER, NOW, keys.getPublic()));
        assertNull(NapRestoreClient.parse(pending(other, "nap-restore", BARE, NOW + 60_000, blob), PLAYER, NOW, keys.getPublic()));
        assertNull(NapRestoreClient.parse(pending(keys, "restore-claim", BARE, NOW + 60_000, blob), PLAYER, NOW, keys.getPublic()));
        assertNull(NapRestoreClient.parse(pending(keys, "nap-restore", "0".repeat(32), NOW + 60_000, blob), PLAYER, NOW, keys.getPublic()));
        assertNull(NapRestoreClient.parse(pending(keys, "nap-restore", BARE, NOW - 1, blob), PLAYER, NOW, keys.getPublic()));
    }

    @Test
    @DisplayName("a claim counts only as a signed yes to this very id and nonce")
    void claimAccepted() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        JsonObject sent = new JsonObject();
        sent.addProperty("uuid", BARE);
        sent.addProperty("id", "nr_0a1b2c3d4e5f");
        sent.addProperty("nonce", "a".repeat(32));
        JsonObject yesDoc = new JsonObject();
        yesDoc.addProperty("id", "nr_0a1b2c3d4e5f");
        yesDoc.addProperty("nonce", "a".repeat(32));
        String yes = SignedRelayDocTestSupport.answer(keys, "nap-restore-claim", BARE, NOW + 60_000, yesDoc).toString();
        assertTrue(NapRestoreClient.CLAIM.accepted(yes, sent, NOW, keys.getPublic()));

        JsonObject otherNonce = sent.deepCopy();
        otherNonce.addProperty("nonce", "b".repeat(32));
        assertFalse(NapRestoreClient.CLAIM.accepted(yes, otherNonce, NOW, keys.getPublic()));
        String inventoryKind = SignedRelayDocTestSupport.answer(keys, "restore-claim", BARE, NOW + 60_000, yesDoc).toString();
        assertFalse(NapRestoreClient.CLAIM.accepted(inventoryKind, sent, NOW, keys.getPublic()));
        assertFalse(NapRestoreClient.CLAIM.accepted("{\"ok\":true,\"first\":false,\"reason\":\"claimed\"}", sent, NOW, keys.getPublic()));
    }

    @Test
    @DisplayName("the ack names the outcome and reason the relay records")
    void ackBody() {
        JsonObject a = JsonParser.parseString(NapRestoreClient.ackBody(PLAYER, "nr_1", false, "slot_taken")).getAsJsonObject();
        assertEquals(BARE, a.get("uuid").getAsString());
        assertEquals("refused", a.get("state").getAsString());
        assertEquals("slot_taken", a.get("reason").getAsString());
        JsonObject b = JsonParser.parseString(NapRestoreClient.ackBody(PLAYER, "nr_1", true, null)).getAsJsonObject();
        assertEquals("applied", b.get("state").getAsString());
        assertFalse(b.has("reason"));
    }
}
