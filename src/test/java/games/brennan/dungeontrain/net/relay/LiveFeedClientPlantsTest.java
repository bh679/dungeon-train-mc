package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatLine;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Left;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.PlantNotices;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LiveFeedClientPlantsTest {

    private static PlantNotices notices(String body) {
        return LiveFeedClient.parsePlantNotices(new LiveFeedClient.Result(200, JsonParser.parseString(body).getAsJsonObject(), null));
    }

    @Test
    @DisplayName("only a relay that says so answers; bad notices are skipped")
    void notices() {
        assertEquals(PlantNotices.NONE, notices("{\"plants\":[{\"seq\":1,\"uuid\":\"a\",\"author\":\"Tia\",\"content\":\"x\"}]}"));
        assertEquals(PlantNotices.NONE, LiveFeedClient.parsePlantNotices(new LiveFeedClient.Result(0, null, null)));
        PlantNotices page = notices("{\"plantReplies\":true,\"plants\":[{\"seq\":4,\"uuid\":\"a\",\"author\":\"Tia\",\"content\":\"x\"},{\"seq\":5},7]}");
        assertTrue(page.answered());
        assertEquals(1, page.plants().size());
        ChatLine line = page.plants().getFirst();
        assertEquals("Tia a x", line.author() + " " + line.uuid() + " " + line.content());
    }

    private static Left left(String json) {
        return LiveFeedClient.parseLeft(JsonParser.parseString("{\"left\":" + json + "}").getAsJsonObject());
    }

    @Test
    @DisplayName("who left something is cleaned, and nothing without a name or a number")
    void left() {
        assertEquals(new Left(List.of("Tia"), 2, "Steve"), left("{\"names\":[\"\u00a7cTia\",\"\"],\"more\":2,\"target\":\"Steve\"}"));
        for (String bad : List.of("7", "{}", "{\"names\":[],\"more\":0,\"target\":\"Steve\"}", "{\"names\":[\"Tia\"],\"more\":0}")) assertNull(left(bad), bad);
    }

    @Test
    @DisplayName("a held back message says so, the streamer's report names who waits")
    void bodies() {
        JsonObject held = LiveFeedClient.chatSendPlantBody(new UUID(1, 2), "Tia", "x", null, true);
        assertEquals("1 true", held.get("plants").getAsInt() + " " + held.get("plantOnly").getAsBoolean());
        assertFalse(LiveFeedClient.chatSendPlantBody(new UUID(1, 2), "Tia", "hi x", null, false).has("plantOnly"));
        assertEquals("{\"token\":\"t\",\"waiting\":[\"a\",\"b\"],\"snowmanMs\":5}", LiveFeedClient.chatPlantsBody("t", List.of("a", "b"), 5).toString());
    }
}
