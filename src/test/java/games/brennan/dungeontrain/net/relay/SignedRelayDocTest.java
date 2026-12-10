package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Nothing outside a good signature, the right kind, the right player and an unexpired stamp is read. */
final class SignedRelayDocTest {

    private static final String UUID32 = "069a79f444e94726a5befca90e38aaf5";

    @Test
    void readsOnlyAGoodSignedDocOfTheRightKindAndPlayer() throws Exception {
        KeyPair k = SignedRelayDocTestSupport.keys();
        JsonObject doc = new JsonObject();
        doc.addProperty("id", "r_1");
        JsonObject a = SignedRelayDocTestSupport.answer(k, "restore-claim", UUID32, 2000, doc);
        assertEquals("r_1", SignedRelayDoc.read(a, "restore-claim", UUID32, 1000, k.getPublic()).orElseThrow().get("id").getAsString());
        assertFalse(SignedRelayDoc.read(a, "hacked-claim", UUID32, 1000, k.getPublic()).isPresent(), "kind");
        assertFalse(SignedRelayDoc.read(a, "restore-claim", "0".repeat(32), 1000, k.getPublic()).isPresent(), "player");
        assertFalse(SignedRelayDoc.read(a, "restore-claim", UUID32, 2001, k.getPublic()).isPresent(), "expired");
        assertFalse(SignedRelayDoc.read(a, "restore-claim", UUID32, 1000, SignedRelayDocTestSupport.keys().getPublic()).isPresent(), "other key");
        JsonObject tampered = a.deepCopy();
        tampered.addProperty("signed", a.get("signed").getAsString().replace("r_1", "r_2"));
        assertFalse(SignedRelayDoc.read(tampered, "restore-claim", UUID32, 1000, k.getPublic()).isPresent(), "tampered");
        JsonObject bare = new JsonObject();
        bare.addProperty("first", true);
        assertFalse(SignedRelayDoc.read(bare, "restore-claim", UUID32, 1000, k.getPublic()).isPresent(), "unsigned");
        assertFalse(SignedRelayDoc.read(null, "restore-claim", UUID32, 1000, k.getPublic()).isPresent());
    }

    @Test
    void theRealRelayKeyRejectsATestSignature() throws Exception {
        KeyPair k = SignedRelayDocTestSupport.keys();
        JsonObject a = SignedRelayDocTestSupport.answer(k, "restore-claim", UUID32, Long.MAX_VALUE, new JsonObject());
        assertFalse(SignedRelayDoc.read(a, "restore-claim", UUID32, 0, RestoreSignature.relayKey()).isPresent());
        assertTrue(SignedRelayDoc.hasString(a, "signed", a.get("signed").getAsString()));
    }
}
