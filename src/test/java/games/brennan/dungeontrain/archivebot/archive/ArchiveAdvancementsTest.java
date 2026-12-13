package games.brennan.dungeontrain.archivebot.archive;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveAdvancementsTest {

    private static final Path DIR = RepoPaths.root()
        .resolve("src/main/resources/data/dungeontrain/advancement/dungeon_train");

    private static String actionIdOf(Path json) throws IOException {
        JsonObject root = JsonParser.parseString(Files.readString(json)).getAsJsonObject();
        JsonObject criterion = root.getAsJsonObject("criteria").getAsJsonObject("action");
        assertEquals("dungeontrain:gameplay_action", criterion.get("trigger").getAsString(), json.toString());
        return criterion.getAsJsonObject("conditions").get("actionId").getAsString();
    }

    @Test
    @DisplayName("Every program on the menu has an advancement fired by its action id")
    void everyShownProgramHasAnAdvancement() throws IOException {
        for (ArchiveProgram p : ArchiveProgram.menu()) {
            Path json = DIR.resolve("archive_" + p.id() + ".json");
            assertTrue(Files.isRegularFile(json), "missing " + json);
            assertEquals(ArchiveAdvancements.actionId(p), actionIdOf(json));
        }
    }

    @Test
    @DisplayName("Every archive_ advancement belongs to a program on the menu")
    void everyArchiveAdvancementIsAProgram() throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.list(DIR)) {
            files = s.filter(f -> f.getFileName().toString().matches("archive_.*\\.json")).toList();
        }
        assertEquals(ArchiveProgram.menu().size(), files.size());
        for (Path f : files) {
            String id = f.getFileName().toString().replaceFirst("^archive_", "").replaceFirst("\\.json$", "");
            ArchiveProgram p = ArchiveProgram.byId(id).orElseThrow(() -> new AssertionError("no program " + id));
            assertTrue(p.shown(), id + " is held back");
            assertEquals(ArchiveAdvancements.actionId(p), actionIdOf(f));
        }
    }

    @Test
    @DisplayName("Each advancement follows the one before it, in unlock order")
    void chainFollowsUnlockOrder() throws IOException {
        String parent = "dungeontrain:dungeon_train/the_enchiridion";
        for (ArchiveProgram p : ArchiveProgram.menu()) {
            JsonObject root = JsonParser.parseString(Files.readString(DIR.resolve("archive_" + p.id() + ".json")))
                .getAsJsonObject();
            assertEquals(parent, root.get("parent").getAsString(), p.id());
            parent = "dungeontrain:dungeon_train/archive_" + p.id();
        }
    }
}
