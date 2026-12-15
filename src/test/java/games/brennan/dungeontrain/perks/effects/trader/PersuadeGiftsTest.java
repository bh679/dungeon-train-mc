package games.brennan.dungeontrain.perks.effects.trader;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The gift tags against the group list; a tag that doesn't load would only show in game. */
final class PersuadeGiftsTest {

    private static final Path TAGS = Path.of(System.getProperty("dungeontrain.test.repoDir", "."))
        .resolve("src/main/resources/data/dungeontrain/tags");

    private static Set<String> files(String kind) throws IOException {
        try (Stream<Path> s = Files.list(TAGS.resolve(kind).resolve("persuade"))) {
            return s.map(p -> p.getFileName().toString().replace(".json", "")).collect(Collectors.toCollection(TreeSet::new));
        }
    }

    private static Set<String> values(String kind, String group) throws IOException {
        Set<String> out = new TreeSet<>();
        String json = Files.readString(TAGS.resolve(kind).resolve("persuade/" + group + ".json"), StandardCharsets.UTF_8);
        for (JsonElement e : JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("values")) {
            String id = e.isJsonObject() ? e.getAsJsonObject().get("id").getAsString() : e.getAsString();
            assertTrue(out.add(id), group + " lists " + id + " twice");
            boolean shipped = id.replace("#", "").startsWith("minecraft:") || id.startsWith("#c:");
            assertTrue(shipped || isOptional(e), id + " is another mod's: it needs \"required\": false");
        }
        return out;
    }

    private static boolean isOptional(JsonElement e) {
        return e instanceof JsonObject o && o.has("required") && !o.get("required").getAsBoolean();
    }

    @Test
    @DisplayName("every group has its mobs and its gifts, and no tag is left unused")
    void tagsMatchGroups() throws IOException {
        Set<String> groups = new TreeSet<>(PersuadeGifts.GROUP_NAMES);
        assertEquals(groups, files("entity_type"));
        assertEquals(groups, files("item"));
        for (String g : groups) {
            assertFalse(values("entity_type", g).isEmpty(), g);
            assertFalse(values("item", g).isEmpty(), g);
        }
    }

    @Test
    @DisplayName("zombies, the crimson walker included, take all meat: raw, cooked and rotten")
    void zombiesTakeMeat() throws IOException {
        assertTrue(values("item", "zombies").containsAll(Set.of("#minecraft:meat", "#c:foods/raw_meat", "#c:foods/cooked_meat")));
        assertTrue(values("entity_type", "zombies").contains("luminous_monsters:crimson_walker"));
    }

    @Test
    void bossesAndPlayerMobsAreLeftOut() throws IOException {
        for (String g : PersuadeGifts.GROUP_NAMES) {
            for (String id : values("entity_type", g)) {
                assertFalse(Set.of("minecraft:wither", "minecraft:ender_dragon", "playermob:player_mob").contains(id), g);
            }
        }
    }
}
