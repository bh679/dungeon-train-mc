package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.net.relay.EchoDropClaimClient.Answer;
import games.brennan.dungeontrain.net.relay.EchoDropClaimClient.Mending;
import org.junit.jupiter.api.Test;

import java.util.OptionalInt;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the relay's answer to an echo's drop says, and the body that asks. */
final class EchoDropClaimClientTest {

    private static final UUID CLAIM = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID BY = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private static final String BY_BARE = "069a79f444e94726a5befca90e38aaf5";
    private static final String KEY = "0123456789abcdef0123456789abcdef";
    private static final JsonObject SENT = EchoDropClaimClient.body(CLAIM, KEY, BY, true);

    private static Answer dev(String answer) {
        return EchoDropClaimClient.read(answer, SENT, true, 1000);
    }

    @Test
    void bodyNamesTheClaimTheEchoAndWhetherMendingIsAtStake() {
        assertEquals(CLAIM.toString(), SENT.get("claimId").getAsString());
        assertEquals(KEY, SENT.get("key").getAsString());
        assertEquals(BY_BARE, SENT.get("byUuid").getAsString());
        assertTrue(SENT.get("mending").getAsBoolean());
        assertFalse(EchoDropClaimClient.body(CLAIM, KEY, BY, false).get("mending").getAsBoolean());
    }

    @Test
    void readsTheYesAndTheNumber() {
        assertEquals(new Answer(Mending.FIRST, OptionalInt.of(1)), dev("{\"first\":true,\"serial\":1}"));
        assertEquals(new Answer(Mending.ALREADY_DROPPED, OptionalInt.of(12)), dev("{\"first\":false,\"serial\":12}"));
        assertEquals(new Answer(Mending.ALREADY_DROPPED, OptionalInt.empty()), dev("{\"first\":false}"));
        assertEquals(OptionalInt.empty(), dev("{\"first\":false,\"serial\":0}").serial());
        assertEquals(Answer.NONE, dev("{}"));
        assertEquals(Answer.NONE, dev("not json"));
        assertEquals(Answer.NONE, dev("[1]"));
    }

    @Test
    void aReleaseYesMustBeSignedOverThisVeryClaim() throws Exception {
        java.security.KeyPair k = SignedRelayDocTestSupport.keys();
        JsonObject doc = new JsonObject();
        doc.addProperty("claimId", CLAIM.toString());
        doc.addProperty("key", KEY);
        JsonObject yes = SignedRelayDocTestSupport.answer(k, EchoDropClaimClient.KIND, BY_BARE, 5000, doc);
        assertTrue(EchoDropClaimClient.signedFor(yes, SENT, 1000, k.getPublic()));
        assertFalse(EchoDropClaimClient.signedFor(yes, EchoDropClaimClient.body(UUID.randomUUID(), KEY, BY, true), 1000, k.getPublic()));
        assertFalse(EchoDropClaimClient.signedFor(yes, EchoDropClaimClient.body(CLAIM, KEY.replace('0', 'f'), BY, true), 1000, k.getPublic()));
        // An unsigned yes on a release build: no Mending, but the number is only shown and still counts.
        assertEquals(new Answer(Mending.UNANSWERED, OptionalInt.of(1)),
            EchoDropClaimClient.read("{\"first\":true,\"serial\":1}", SENT, false, 1000));
    }

    @Test
    void bothTriesFitInsideTheTenSecondHold() {
        long seconds = EchoDropClaimClient.TRIES * EchoDropClaimClient.TRY_TIMEOUT.toSeconds()
            + (EchoDropClaimClient.TRIES - 1) * EchoDropClaimClient.RETRY_DELAY_SECONDS;
        assertTrue(seconds < 10);
    }
}
