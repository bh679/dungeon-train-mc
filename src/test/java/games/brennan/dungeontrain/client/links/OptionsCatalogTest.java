package games.brennan.dungeontrain.client.links;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.client.ClientOptionsTab;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins {@code options_catalog.json}, the settings list the relay copies for {@code /options}, to the Options
 * screen and its English names. Adding or renaming a setting? Run this test once with
 * {@code DT_UPDATE_OPTIONS_CATALOG=1} in the environment and commit the file it writes.
 */
class OptionsCatalogTest {

    @Test
    @DisplayName("the settings list matches the Options screen")
    void upToDate() throws IOException {
        Path assets = RepoPaths.resources().resolve("assets/dungeontrain");
        JsonObject lang = JsonParser.parseString(Files.readString(assets.resolve("lang/en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject expected = build(lang);
        Path file = assets.resolve("options_catalog.json");
        if ("1".equals(System.getenv("DT_UPDATE_OPTIONS_CATALOG"))) {
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(expected) + "\n",
                StandardCharsets.UTF_8);
        }
        assertEquals(expected, JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)),
            "options_catalog.json is out of date: re-run this test with DT_UPDATE_OPTIONS_CATALOG=1");
    }

    private static JsonObject build(JsonObject lang) {
        JsonArray tabs = new JsonArray();
        for (ClientOptionsTab tab : ClientOptionsTab.values()) {
            if (tab == ClientOptionsTab.SEARCH) continue; // no settings of its own to link to
            JsonArray settings = new JsonArray();
            for (ClientOptionsTab.Row row : SettingsPath.settings(tab)) {
                settings.add(named(SettingsPath.slug(row), lang.get(row.captionKey()).getAsString().replaceAll("…$", "")));
            }
            JsonObject t = named(SettingsPath.slug(tab), lang.get(tab.titleKey()).getAsString());
            t.add("settings", settings);
            tabs.add(t);
        }
        JsonObject mod = named("dungeontrain", "Dungeon Train");
        mod.add("tabs", tabs);
        JsonArray mods = new JsonArray();
        mods.add(mod);
        JsonObject root = new JsonObject();
        root.add("mods", mods);
        return root;
    }

    private static JsonObject named(String id, String name) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("name", name);
        return o;
    }
}
