package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.backup.PlayerProgressSnapshot;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The combined advancement list request and its answer. */
class ProgressHeadClientTest {

    private static final UUID PLAYER = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
    private static final String A = "dungeontrain:dungeon_train/carts_100";
    private static final String B = "dungeontrain:dungeon_train/most_wanted";

    @Test
    @DisplayName("the request names the player without dashes")
    void bodyNamesPlayer() {
        JsonObject body = ProgressHeadClient.body(PLAYER);
        assertEquals("7b7774bd61fc44b59b8b3f38ce70a443", body.get("uuid").getAsString());
        assertTrue(body.has("modVersion"));
    }

    @Test
    @DisplayName("an answer gives each profile's finished and half-finished advancements, never perks")
    void answerIsRead() {
        Map<String, PlayerProgressSnapshot.Advancements> list = ProgressHeadClient.parse(
            "{\"ok\":true,\"sha\":\"0123456789abcdef\",\"progress\":{\"v\":1,\"advancements\":{\"normal\":{"
                + "\"granted\":[\"" + A + "\"],\"absorbed\":[],\"criteria\":{\"" + B + "\":[\"zombie\"]}}},"
                + "\"perks\":{\"normal\":{\"star_a\":3}}}}");
        assertEquals(Set.of("normal"), list.keySet());
        assertEquals(Set.of(ResourceLocation.parse(A)), list.get("normal").granted());
        assertEquals(Set.of("zombie"), list.get("normal").criteria().get(ResourceLocation.parse(B)));
        assertFalse(list.get("normal").tainted());
    }

    @Test
    @DisplayName("nothing held, a refusal, an older relay's shape and an oversized answer are all nothing")
    void junkIsNothing() {
        assertTrue(ProgressHeadClient.parse("{\"ok\":true,\"sha\":null,\"progress\":null}").isEmpty());
        assertTrue(ProgressHeadClient.parse("{\"ok\":true,\"sha\":\"0123456789abcdef\",\"same\":true}").isEmpty());
        assertTrue(ProgressHeadClient.parse("{\"ok\":false,\"progress\":{\"v\":1,\"advancements\":{\"normal\":{\"granted\":[\"" + A + "\"]}}}}").isEmpty());
        assertTrue(ProgressHeadClient.parse("{\"error\":\"rate_limited\"}").isEmpty());
        assertTrue(ProgressHeadClient.parse("[]").isEmpty());
        assertTrue(ProgressHeadClient.parse("{\"ok\":true,\"progress\":{\"v\":2,\"advancements\":{}}}").isEmpty());
        assertTrue(ProgressHeadClient.parse(null).isEmpty());
        assertTrue(ProgressHeadClient.parse(" ".repeat(ProgressHeadClient.MAX_ANSWER_CHARS + 1)).isEmpty());
    }
}
