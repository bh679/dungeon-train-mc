package games.brennan.dungeontrain.block.dungeonchest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.event.TributeRoomGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonChestAdvancementsTest {

    private static final Path DIR = RepoPaths.root()
        .resolve("src/main/resources/data/dungeontrain/advancement/dungeon_train");

    private static JsonObject read(String name) throws IOException {
        Path json = DIR.resolve(name + ".json");
        assertTrue(Files.isRegularFile(json), "missing " + json);
        return JsonParser.parseString(Files.readString(json)).getAsJsonObject();
    }

    private static String actionIdOf(JsonObject root) {
        JsonObject criterion = root.getAsJsonObject("criteria").getAsJsonObject("action");
        assertEquals("dungeontrain:gameplay_action", criterion.get("trigger").getAsString());
        return criterion.getAsJsonObject("conditions").get("actionId").getAsString();
    }

    @Test
    @DisplayName("Only sets past the first earn an advancement, up to the last set")
    void earnedFollowsOwnedSets() {
        assertEquals(List.of(), DungeonChestAdvancements.earned(1));
        assertEquals(List.of("dungeon_chest_set_2", "dungeon_chest_set_3"), DungeonChestAdvancements.earned(3));
        assertEquals(List.of("dungeon_chest_set_2", "dungeon_chest_set_3", "dungeon_chest_set_4", "dungeon_chest_set_5"),
            DungeonChestAdvancements.earned(DungeonChestSets.MAX));
        assertEquals(DungeonChestAdvancements.earned(DungeonChestSets.MAX), DungeonChestAdvancements.earned(99));
    }

    @Test
    @DisplayName("Each set's advancement is fired by its action id and chained in the Tribute tab")
    void setAdvancementsMatchActionIdsAndChain() throws IOException {
        String parent = "dungeontrain:dungeon_train/tab_tribute";
        for (int set = 2; set <= DungeonChestSets.MAX; set++) {
            JsonObject root = read("dungeon_chest_set_" + set);
            assertEquals(DungeonChestAdvancements.actionId(set), actionIdOf(root));
            assertEquals(parent, root.get("parent").getAsString(), "set " + set);
            parent = "dungeontrain:dungeon_train/dungeon_chest_set_" + set;
        }
    }

    @Test
    @DisplayName("The Tribute tab's head is a root earned by placing a block in your tribute room")
    void tributeTabHead() throws IOException {
        JsonObject root = read("tab_tribute");
        assertTrue(!root.has("parent"), "tab head has no parent");
        assertEquals(TributeRoomGuard.PLACE_ACTION, actionIdOf(root));
    }
}
