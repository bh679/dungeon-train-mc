package games.brennan.dungeontrain.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every vault a bundled template can place is linked to one of the three bundled vault tables, so it
 * rolls the tuned loot and has a Best tier (which Luck repeats). A vault links either through its
 * variant entry's own {@code lootPrefab}, or through its cell's link in the template's
 * {@code containers/*.contents.json}. A local pool, or no link at all, fails here.
 */
final class TemplateVaultLinkTest {

    private static final Path DATA = RepoPaths.root().resolve("src/main/resources/data/dungeontrain");
    private static final Set<String> VAULT_TABLES = Set.of("trial_vault", "ominous_trial_vault", "green_trial_vault",
        "tribute_vault");
    /** Template folder → the prefix its container store file takes. */
    private static final Map<String, String> STORE_PREFIX = Map.of(
        "contents", "contents_",
        "portals/room", "track_portal_room_");

    @Test
    @DisplayName("every template vault links to a bundled vault loot table")
    void everyTemplateVaultIsLinked() throws IOException {
        List<String> bad = new ArrayList<>();
        int vaults = 0;
        for (Map.Entry<String, String> dir : STORE_PREFIX.entrySet()) {
            try (Stream<Path> files = Files.list(DATA.resolve(dir.getKey()))) {
                for (Path f : files.filter(p -> p.toString().endsWith(".variants.json")).sorted().toList()) {
                    String name = f.getFileName().toString().replace(".variants.json", "");
                    JsonObject links = storeLinks(dir.getValue() + name);
                    JsonObject variants = read(f).getAsJsonObject("variants");
                    if (variants == null) continue;
                    for (Map.Entry<String, JsonElement> cell : variants.entrySet()) {
                        for (JsonElement entry : states(cell.getValue())) {
                            if (!isVault(entry)) continue;
                            vaults++;
                            String table = linkOf(entry, links, cell.getKey());
                            if (table == null || !VAULT_TABLES.contains(table)) {
                                bad.add(dir.getKey() + "/" + name + " " + cell.getKey() + " -> " + table);
                            }
                        }
                    }
                }
            }
        }
        assertTrue(vaults > 100, "expected the template vaults to be found, found " + vaults);
        assertTrue(bad.isEmpty(), "template vaults not linked to a vault loot table: " + bad);
    }

    private static JsonArray states(JsonElement cell) {
        if (cell.isJsonArray()) return cell.getAsJsonArray();
        JsonArray s = cell.getAsJsonObject().getAsJsonArray("states");
        return s == null ? new JsonArray() : s;
    }

    private static boolean isVault(JsonElement entry) {
        String state = entry.isJsonPrimitive() ? entry.getAsString()
            : entry.getAsJsonObject().has("state") ? entry.getAsJsonObject().get("state").getAsString() : "";
        return state.equals("minecraft:vault") || state.startsWith("minecraft:vault[");
    }

    /** The table this vault variant rolls: its own {@code lootPrefab}, else its cell's link, else null. */
    private static String linkOf(JsonElement entry, JsonObject links, String cell) {
        if (entry.isJsonObject() && entry.getAsJsonObject().has("lootPrefab")) {
            return entry.getAsJsonObject().get("lootPrefab").getAsString();
        }
        return links != null && links.has(cell) ? links.get(cell).getAsString() : null;
    }

    private static JsonObject storeLinks(String storeName) throws IOException {
        Path store = DATA.resolve("containers/" + storeName + ".contents.json");
        return Files.exists(store) ? read(store).getAsJsonObject("links") : null;
    }

    private static JsonObject read(Path f) throws IOException {
        return JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
