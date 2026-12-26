package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NapFollowClient}'s wire contract with the relay's nap-follow.js. */
final class NapFollowClientTest {

    private static final UUID PLAYER = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
    private static final String BARE = "7b7774bd61fc44b59b8b3f38ce70a443";
    private static final UUID NAP = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");
    private static final String TAG = "a".repeat(32);
    private static final long NOW = 1_765_600_000_000L;

    private static JsonObject offerDoc(boolean auto, boolean fromOther) {
        JsonObject d = new JsonObject();
        d.addProperty("id", "nr_0a1b2c3d4e5f");
        d.addProperty("napId", NAP.toString().replace("-", ""));
        d.addProperty("slot", "survival-hard");
        d.addProperty("freePlay", false);
        d.addProperty("sha256", "ab".repeat(32));
        if (auto) d.addProperty("auto", true);
        d.addProperty("fromOther", fromOther);
        return d;
    }

    private static JsonObject offer(KeyPair keys, JsonObject doc) throws Exception {
        JsonObject a = SignedRelayDocTestSupport.answer(keys, "nap-restore", BARE, NOW + 60_000, doc);
        a.addProperty("blob", Base64.getEncoder().encodeToString(new byte[] {0x1f, (byte) 0x8b, 1}));
        return a;
    }

    private static JsonObject moved(KeyPair keys, String kind, String uuid, String tag, UUID... naps) throws Exception {
        JsonObject d = new JsonObject();
        d.addProperty("tag", tag);
        JsonArray ids = new JsonArray();
        for (UUID n : naps) ids.add(n.toString().replace("-", ""));
        d.add("napIds", ids);
        return SignedRelayDocTestSupport.answer(keys, kind, uuid, NOW + 60_000, d);
    }

    private static String answer(JsonObject offer, JsonObject moved) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        if (offer != null) o.add("offer", offer);
        if (moved != null) o.add("moved", moved);
        return o.toString();
    }

    @Test
    @DisplayName("the request names this computer and the naps waiting on it, at most sixteen")
    void body() {
        List<NapFollowClient.Waiting> waiting = new ArrayList<>();
        for (int i = 0; i < 20; i++) waiting.add(new NapFollowClient.Waiting("survival-hard", UUID.randomUUID()));
        JsonObject o = JsonParser.parseString(NapFollowClient.body(PLAYER, TAG, waiting)).getAsJsonObject();
        assertEquals(1, o.get("v").getAsInt());
        assertEquals(BARE, o.get("uuid").getAsString());
        assertEquals(TAG, o.get("tag").getAsString());
        assertEquals(NapFollowClient.MAX_WAITING, o.getAsJsonArray("waiting").size());
        JsonObject first = o.getAsJsonArray("waiting").get(0).getAsJsonObject();
        assertEquals("survival-hard", first.get("slot").getAsString());
        assertEquals(waiting.get(0).napId().toString(), first.get("napId").getAsString());
        assertEquals(4, o.size(), "the proof is added as it is sent, nothing else");
    }

    @Test
    @DisplayName("a signed offer and a signed moved list are both read")
    void parsesBoth() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        UUID gone = UUID.randomUUID();
        NapFollowClient.Result r = NapFollowClient.parse(
            answer(offer(keys, offerDoc(true, true)), moved(keys, "nap-moved", BARE, TAG, gone)), PLAYER, TAG, NOW, keys.getPublic());
        assertEquals(NAP, r.offer().napId());
        assertTrue(r.offer().auto());
        assertTrue(r.offer().fromOther());
        assertEquals(Set.of(gone), r.moved());
        assertFalse(r.isEmpty());
    }

    @Test
    @DisplayName("a lost file coming back is not from another computer")
    void ownFileComingBack() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        NapFollowClient.Result r = NapFollowClient.parse(answer(offer(keys, offerDoc(true, false)), null), PLAYER, TAG, NOW, keys.getPublic());
        assertFalse(r.offer().fromOther());
        assertTrue(r.moved().isEmpty());
    }

    @Test
    @DisplayName("nothing to do: an empty answer, an older relay's answer, or junk")
    void nothing() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        assertTrue(NapFollowClient.parse("{\"ok\":true}", PLAYER, TAG, NOW, keys.getPublic()).isEmpty());
        assertTrue(NapFollowClient.parse("{\"error\":\"not_found\"}", PLAYER, TAG, NOW, keys.getPublic()).isEmpty());
        assertTrue(NapFollowClient.parse("not json", PLAYER, TAG, NOW, keys.getPublic()).isEmpty());
    }

    @Test
    @DisplayName("an admin's restore never rides this path, so it can't replace a waiting run")
    void ignoresOfferNotMarkedAuto() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        assertNull(NapFollowClient.parse(answer(offer(keys, offerDoc(false, true)), null), PLAYER, TAG, NOW, keys.getPublic()).offer());
    }

    @Test
    @DisplayName("a moved list voids nothing unless signed for this player and this very computer")
    void movedListMustBeForThisComputer() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        KeyPair other = SignedRelayDocTestSupport.keys();
        UUID gone = UUID.randomUUID();
        assertTrue(NapFollowClient.parse(answer(null, moved(other, "nap-moved", BARE, TAG, gone)), PLAYER, TAG, NOW, keys.getPublic()).isEmpty(), "wrong key");
        assertTrue(NapFollowClient.parse(answer(null, moved(keys, "nap-restore", BARE, TAG, gone)), PLAYER, TAG, NOW, keys.getPublic()).isEmpty(), "wrong kind");
        assertTrue(NapFollowClient.parse(answer(null, moved(keys, "nap-moved", "0".repeat(32), TAG, gone)), PLAYER, TAG, NOW, keys.getPublic()).isEmpty(), "another player");
        assertTrue(NapFollowClient.parse(answer(null, moved(keys, "nap-moved", BARE, "b".repeat(32), gone)), PLAYER, TAG, NOW, keys.getPublic()).isEmpty(), "another computer");
        assertTrue(NapFollowClient.parse(answer(null, moved(keys, "nap-moved", BARE, TAG, gone)), PLAYER, TAG, NOW + 120_000, keys.getPublic()).isEmpty(), "expired");
    }

    @Test
    @DisplayName("claims and answers carry this computer's tag when there is one")
    void claimAndAckCarryTheTag() {
        JsonObject claim = NapRestoreClient.claimBody(PLAYER, "nr_1", "c".repeat(32), TAG);
        assertEquals(TAG, claim.get("tag").getAsString());
        assertFalse(NapRestoreClient.claimBody(PLAYER, "nr_1", "c".repeat(32), null).has("tag"));
        JsonObject ack = JsonParser.parseString(NapRestoreClient.ackBody(PLAYER, "nr_1", true, null, TAG)).getAsJsonObject();
        assertEquals(TAG, ack.get("tag").getAsString());
        assertFalse(JsonParser.parseString(NapRestoreClient.ackBody(PLAYER, "nr_1", true, null)).getAsJsonObject().has("tag"));
    }
}
