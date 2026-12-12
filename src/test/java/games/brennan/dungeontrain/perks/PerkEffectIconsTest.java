package games.brennan.dungeontrain.perks;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerkEffectIconsTest {

    @Test
    @DisplayName("every perk in tree.json has its own effect icon, and nothing else does")
    void everyPerkHasAnIcon() throws Exception {
        Set<String> tree = new TreeSet<>();
        try (var in = PerkEffectIconsTest.class.getResourceAsStream("/data/dungeontrain/perks/tree.json")) {
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            root.getAsJsonArray("perks").forEach(p -> {
                String id = p.getAsJsonObject().get("id").getAsString();
                if (!PerkTree.ROOT.equals(id)) tree.add(id);
            });
        }
        assertEquals(tree, new TreeSet<>(PerkEffectIcons.all().keySet()),
            "add an existing item icon for each new perk in PerkEffectIcons");
    }

    @Test
    @DisplayName("icons are item ids; effect paths are unique registry paths")
    void wellFormed() {
        Set<String> paths = new HashSet<>();
        PerkEffectIcons.all().forEach((perk, item) -> {
            assertTrue(item.matches("(minecraft|dungeontrain):[a-z0-9_]+"), perk + " -> " + item);
            String path = PerkEffectIcons.effectPath(perk);
            assertTrue(path.matches("[a-z0-9_]+"), path);
            assertTrue(paths.add(path), "duplicate effect path " + path);
        });
    }
}
