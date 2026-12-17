package games.brennan.dungeontrain.advancement;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The totem advancements' gate: which advancements wait, and which items open it. */
class TotemRevealTest {

    private static JsonObject data(String path) throws IOException {
        return JsonParser.parseString(Files.readString(
            RepoPaths.resources().resolve("data/dungeontrain/" + path))).getAsJsonObject();
    }

    @Test
    @DisplayName("the first advancement of each totem chain waits for the first totem")
    void bothChainHeadsWait() {
        assertEquals(Set.of("dungeontrain:dungeon_train/not_quite_undying", "dungeontrain:dungeon_train/party_of_one"),
            Set.copyOf(TotemReveal.gatedIds(TabGateways.layout())));
    }

    @Test
    @DisplayName("every Dungeon Totem DT hands out opens the gate")
    void everyTotemCounts() throws IOException {
        Set<String> opens = new HashSet<>();
        for (JsonElement id : data("advancement/reveal/dungeon_totem.json").getAsJsonObject("criteria")
                .getAsJsonObject("held").getAsJsonObject("conditions").getAsJsonArray("items")
                .get(0).getAsJsonObject().getAsJsonArray("items")) {
            opens.add(id.getAsString());
        }
        assertEquals(data("loot/random_totem.json").getAsJsonObject("weights").keySet(), opens);
    }

    @Test
    @DisplayName("the marker has no display, so it is never shown, announced or counted")
    void markerIsInvisible() throws IOException {
        assertFalse(data("advancement/" + TotemReveal.MARKER.getPath() + ".json").has("display"));
    }
}
