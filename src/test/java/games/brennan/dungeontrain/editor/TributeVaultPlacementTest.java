package games.brennan.dungeontrain.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a tribute vault is placed and when its cell stamps a plain trial vault instead. */
final class TributeVaultPlacementTest {

    private static final Path DATA = RepoPaths.root().resolve("src/main/resources/data/dungeontrain");

    @Test
    @DisplayName("a room built around a tribute vault keeps it with nothing stored")
    void ownCellKeepsItWhenEmpty() {
        assertTrue(ContainerContentsPlacement.placesTribute(true, true, () -> false));
    }

    @Test
    @DisplayName("a tribute vault that is one option among several needs something stored")
    void optionNeedsTribute() {
        assertFalse(ContainerContentsPlacement.placesTribute(true, false, () -> false));
        assertTrue(ContainerContentsPlacement.placesTribute(true, false, () -> true));
    }

    @Test
    @DisplayName("no tribute vault with perks off")
    void neverWithPerksOff() {
        assertFalse(ContainerContentsPlacement.placesTribute(false, true, () -> true));
        assertFalse(ContainerContentsPlacement.placesTribute(false, false, () -> true));
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource(delimiter = ';', value = {"tribute;3,0,2", "table;3,0,4"})
    @DisplayName("the tribute rooms link their vault through the cell, not the variant entry")
    void tributeRoomsLinkTheCell(String room, String cell) throws IOException {
        JsonObject links = read(DATA.resolve("containers/contents_" + room + ".contents.json")).getAsJsonObject("links");
        assertEquals(VaultLoot.TRIBUTE_PREFAB, links.get(cell).getAsString());
        JsonElement authored = read(DATA.resolve("contents/" + room + ".variants.json"))
            .getAsJsonObject("variants").get(cell);
        JsonArray states = authored.isJsonArray() ? authored.getAsJsonArray()
            : authored.getAsJsonObject().getAsJsonArray("states");
        int vaults = 0;
        for (JsonElement entry : states) {
            if (!entry.isJsonObject()) continue;
            JsonObject option = entry.getAsJsonObject();
            if (!option.get("state").getAsString().startsWith("minecraft:vault")) continue;
            vaults++;
            assertFalse(option.has("lootPrefab"), room + " " + cell + ": the entry's own link would win over the cell's");
        }
        assertEquals(1, vaults);
    }

    private static JsonObject read(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
