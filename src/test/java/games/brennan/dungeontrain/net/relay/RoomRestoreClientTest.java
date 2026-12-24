package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link RoomRestoreClient}'s wire contract with the relay's room-restores.js. */
final class RoomRestoreClientTest {

    private static final UUID PLAYER = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
    private static final String BARE = "7b7774bd61fc44b59b8b3f38ce70a443";
    private static final String PLACE = "0f8fad5b-d9cb-469f-a165-70867728950e";
    private static final RoomRestoreClient.Asker WHO = new RoomRestoreClient.Asker(PLAYER, "hard", PLACE, false);
    private static final long NOW = 1_797_000_000_000L;
    private static final String SHA = "ab".repeat(32), HASH = "cd".repeat(32);
    private static final byte[] ROOM = {0x1f, (byte) 0x8b, 1, 2}, PNG = {7, 8};

    private static JsonObject answer(KeyPair keys, String kind, String uuid, long exp, String key) throws Exception {
        return answer(keys, kind, uuid, exp, key, new JsonObject());
    }

    private static JsonObject answer(KeyPair keys, String kind, String uuid, long exp, String key, JsonObject d) throws Exception {
        d.addProperty("id", "rr_1");
        d.addProperty("key", key);
        d.addProperty("sha256", SHA);
        JsonObject shas = new JsonObject();
        shas.addProperty(HASH, SHA);
        d.add("pictures", shas);
        JsonObject a = SignedRelayDocTestSupport.answer(keys, kind, uuid, exp, d);
        a.addProperty("blob", Base64.getEncoder().encodeToString(ROOM));
        JsonObject pictures = new JsonObject();
        pictures.addProperty(HASH, Base64.getEncoder().encodeToString(PNG));
        a.add("pictures", pictures);
        return a;
    }

    @Test
    @DisplayName("a signed answer reads as an offer with its files beside it")
    void parsesSignedOffer() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        RoomRestoreClient.Offer o = RoomRestoreClient.parse(answer(keys, "room-restore", BARE, NOW + 1, "hard").toString(), WHO, NOW, keys.getPublic());
        assertEquals("rr_1", o.id());
        assertEquals(SHA, o.sha256());
        assertArrayEquals(ROOM, o.room());
        assertArrayEquals(PNG, o.pictures().get(HASH));
        assertEquals(SHA, o.pictureShas().get(HASH));
        assertNull(o.base(), "a lost room, not an edit");
    }

    @Test
    @DisplayName("an edit names the save it was made from; one without it, or a mode this game doesn't know, is no offer")
    void parsesEdit() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        assertEquals(new RoomRestoreClient.Base(27, 1_798_038_503_888L), offer(keys, "edit", true).base());
        assertNull(offer(keys, "edit", false));
        assertNull(offer(keys, "other", true));
    }

    private static RoomRestoreClient.Offer offer(KeyPair keys, String mode, boolean base) throws Exception {
        JsonObject d = new JsonObject();
        d.addProperty("mode", mode);
        if (base) {
            d.addProperty("baseRev", 27);
            d.addProperty("baseAt", 1_798_038_503_888L);
        }
        return RoomRestoreClient.parse(answer(keys, "room-restore", BARE, NOW + 1, "hard", d).toString(), WHO, NOW, keys.getPublic());
    }

    @Test
    @DisplayName("ignored: none waiting, a wrong key, kind, player or difficulty, an old one, a missing picture")
    void ignoresWhatIsNotItsOwn() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        assertNull(RoomRestoreClient.parse("{\"ok\":true,\"restore\":null}", WHO, NOW, keys.getPublic()));
        assertNull(RoomRestoreClient.parse("<html>", WHO, NOW, keys.getPublic()));
        for (JsonObject bad : new JsonObject[] {
            answer(SignedRelayDocTestSupport.keys(), "room-restore", BARE, NOW + 1, "hard"),
            answer(keys, "nap-restore", BARE, NOW + 1, "hard"),
            answer(keys, "room-restore", "0".repeat(32), NOW + 1, "hard"),
            answer(keys, "room-restore", BARE, NOW + 1, "easy"),
            answer(keys, "room-restore", BARE, NOW - 1, "hard")}) {
            assertNull(RoomRestoreClient.parse(bad.toString(), WHO, NOW, keys.getPublic()));
        }
        JsonObject noPicture = answer(keys, "room-restore", BARE, NOW + 1, "hard");
        noPicture.remove("pictures");
        assertNull(RoomRestoreClient.parse(noPicture.toString(), WHO, NOW, keys.getPublic()));
    }

    @Test
    @DisplayName("a claim counts only as a signed yes to this very id and nonce")
    void claimAccepted() throws Exception {
        KeyPair keys = SignedRelayDocTestSupport.keys();
        JsonObject sent = RoomRestoreClient.claimBody(WHO, "rr_1", "a".repeat(32));
        assertEquals(PLACE.replace("-", ""), sent.get("place").getAsString());
        assertEquals("hard", sent.get("key").getAsString());
        assertFalse(sent.get("hosted").getAsBoolean());
        assertTrue(sent.get("edits").getAsBoolean(), "this game knows edits");
        JsonObject yes = new JsonObject();
        yes.addProperty("id", "rr_1");
        yes.addProperty("nonce", "a".repeat(32));
        String signed = SignedRelayDocTestSupport.answer(keys, "room-restore-claim", BARE, NOW + 1, yes).toString();
        assertTrue(RoomRestoreClient.CLAIM.accepted(signed, sent, NOW, keys.getPublic()));
        assertFalse(RoomRestoreClient.CLAIM.accepted(signed, RoomRestoreClient.claimBody(WHO, "rr_1", "b".repeat(32)), NOW, keys.getPublic()));
        String nap = SignedRelayDocTestSupport.answer(keys, "nap-restore-claim", BARE, NOW + 1, yes).toString();
        assertFalse(RoomRestoreClient.CLAIM.accepted(nap, sent, NOW, keys.getPublic()));
        assertFalse(RoomRestoreClient.CLAIM.accepted("{\"ok\":true,\"first\":false}", sent, NOW, keys.getPublic()));
    }

    @Test
    @DisplayName("the answer names the outcome, the reason and what was left out")
    void ackBody() {
        JsonObject a = JsonParser.parseString(RoomRestoreClient.ackBody(PLAYER, "rr_1", null, 14)).getAsJsonObject();
        assertEquals("applied", a.get("state").getAsString());
        assertEquals(14, a.get("leftOut").getAsInt());
        assertFalse(a.has("reason"));
        JsonObject b = JsonParser.parseString(RoomRestoreClient.ackBody(PLAYER, "rr_1", "wrong_size", 0)).getAsJsonObject();
        assertEquals("refused", b.get("state").getAsString());
        assertEquals("wrong_size", b.get("reason").getAsString());
        assertFalse(b.has("leftOut"));
        assertTrue(RelayOutbox.PROOF_PATHS.contains(RoomRestoreClient.ACK_PATH));
        assertTrue(RelayOutbox.HELD_ON_403_PATHS.contains(RoomRestoreClient.ACK_PATH));
    }

    @Test
    @DisplayName("the question says which folder and difficulty; no answer is told apart from none waiting")
    void fetches() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        CompletableFuture<String> uri = new CompletableFuture<>();
        server.createContext("/", ex -> {
            uri.complete(ex.getRequestURI().toString());
            byte[] body = "{\"ok\":true,\"restore\":null}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        assertEquals(new RoomRestoreClient.Reply(true, null), ask(base));
        assertEquals("/room-restore/pending?uuid=" + BARE + "&key=hard&place=" + PLACE.replace("-", "") + "&hosted=0&edits=1", uri.get(10, TimeUnit.SECONDS));
        server.stop(0);
        assertFalse(ask(base).answered());
    }

    private static RoomRestoreClient.Reply ask(String base) throws Exception {
        CompletableFuture<RoomRestoreClient.Reply> reply = new CompletableFuture<>();
        RoomRestoreClient.fetch(WHO, base, null, reply::complete);
        return reply.get(20, TimeUnit.SECONDS);
    }
}
