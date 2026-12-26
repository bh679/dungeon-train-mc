package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class LiveFeedClientHonourTest {

    private static Honour parse(String honour) {
        JsonObject body = JsonParser.parseString("""
            {"ok":true,"live":true,"seq":1,"messages":[
              {"seq":1,"author":"Dungeon Train","content":"x","source":"info","honour":%s}]}""".formatted(honour)).getAsJsonObject();
        return LiveFeedClient.parseChat(new LiveFeedClient.Result(200, body, null)).lines().getFirst().honour();
    }

    @Test
    @DisplayName("a tribute's tag is read; junk leaves a plain line")
    void tags() {
        assertEquals(new Honour("Alice", "Steve", "Poppy", "block.minecraft.poppy", 1, 6),
            parse("{\"name\":\"Alice\",\"target\":\"Steve\",\"flower\":\"Poppy\",\"flowerKey\":\"block.minecraft.poppy\",\"verb\":1,\"phrase\":6}"));
        assertEquals(new Honour("Alice", "Steve", "Poppy", null, -1, -1),
            parse("{\"name\":\"Alice\",\"target\":\"Steve\",\"flower\":\"Poppy\",\"flowerKey\":\"chat.type.text\",\"verb\":1.5,\"phrase\":\"2\"}"));
        assertNull(parse("{\"name\":\"Alice\",\"target\":\" \",\"flower\":\"Poppy\"}"));
        assertNull(parse("\"Alice\""));
    }

    @Test
    @DisplayName("the room is named only with two streams up")
    void body() {
        JsonObject one = LiveFeedClient.chatHonourBody(new UUID(1, 2), "Alice", "Steve", 9, "Poppy", "block.minecraft.poppy", null, null);
        assertEquals(9, one.get("line").getAsLong());
        assertEquals("Steve", one.get("target").getAsString());
        assertFalse(one.has("room"));
        assertEquals("second", LiveFeedClient.chatHonourBody(new UUID(1, 2), "Alice", "Steve", 9, "Poppy", "k", "second", null).get("room").getAsString());
    }

    @Test
    @DisplayName("a flower and a death state the life for the one-life boards, and nothing without one")
    void life() {
        String id = "0123456789abcdef0123456789abcdef";
        LiveFeedClient.Life life = new LiveFeedClient.Life(id, false, "0.2885.0");
        for (JsonObject body : List.of(
            LiveFeedClient.chatHonourBody(new UUID(1, 2), "Alice", "Steve", 9, "Poppy", "k", null, life),
            LiveFeedClient.chatDiedBody(new UUID(1, 2), "Steve", "Steve drowned", null, null, life))) {
            assertEquals(id, body.get("lifeId").getAsString());
            assertFalse(body.get("freePlay").getAsBoolean());
            assertEquals("0.2885.0", body.get("version").getAsString());
        }
        for (LiveFeedClient.Life none : new LiveFeedClient.Life[] {null, new LiveFeedClient.Life("", false, "0.2885.0")}) {
            for (JsonObject body : List.of(
                LiveFeedClient.chatHonourBody(new UUID(1, 2), "Alice", "Steve", 9, "Poppy", "k", null, none),
                LiveFeedClient.chatDiedBody(new UUID(1, 2), "Steve", "Steve drowned", null, null, none))) {
                assertFalse(body.has("lifeId") || body.has("freePlay") || body.has("version"));
            }
        }
    }
}
