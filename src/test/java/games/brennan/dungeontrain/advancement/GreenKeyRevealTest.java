package games.brennan.dungeontrain.advancement;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import games.brennan.dungeontrain.editor.VaultLoot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The Dungeon Chest's green key spot waits for the first green key. */
class GreenKeyRevealTest {

    private static JsonObject marker() throws IOException {
        return JsonParser.parseString(Files.readString(RepoPaths.resources().resolve(
            "data/dungeontrain/advancement/" + GreenKeyReveal.MARKER.getPath() + ".json"))).getAsJsonObject();
    }

    @Test
    @DisplayName("the marker has no display, so it is never shown, announced or counted")
    void markerIsInvisible() throws IOException {
        assertFalse(marker().has("display"));
    }

    @Test
    @DisplayName("holding a green key earns the marker")
    void greenKeyOpensIt() throws IOException {
        String item = marker().getAsJsonObject("criteria").getAsJsonObject("held").getAsJsonObject("conditions")
            .getAsJsonArray("items").get(0).getAsJsonObject().get("items").getAsString();
        assertEquals(VaultLoot.GREEN_KEY, item);
    }

    @Test
    @DisplayName("the hidden spot is the green key's slot")
    void hiddenSlotIsTheGreenKeys() {
        assertEquals(VaultLoot.GREEN_KEY, DungeonChestSlots.KEY_IDS.get(
            DungeonChestMenu.GREEN_KEY_SLOT - DungeonChestSlots.FIRST_KEY_SLOT));
    }
}
