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
            files = s.filter(f -> f.getFileName().toString().matches("archive_.*\\.json"))
                .filter(f -> !f.getFileName().toString().startsWith("archive_printed")).toList();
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
    @DisplayName("Each advancement follows the one its program needs first")
    void chainFollowsUnlockOrder() throws IOException {
        for (ArchiveProgram p : ArchiveProgram.menu()) {
            List<ArchiveProgram> needs = p.prerequisites();
            String parent = needs.isEmpty() ? "dungeontrain:dungeon_train/the_enchiridion"
                : "dungeontrain:dungeon_train/archive_" + needs.get(0).id();
            JsonObject root = JsonParser.parseString(Files.readString(DIR.resolve("archive_" + p.id() + ".json")))
                .getAsJsonObject();
            assertEquals(parent, root.get("parent").getAsString(), p.id());
        }
    }

    private static String printFile(int threshold) {
        return threshold == 1 ? "archive_printed" : "archive_printed_" + threshold;
    }

    @Test
    @DisplayName("Each print threshold has an advancement fired by its action id, chained after My Reads")
    void printAdvancementsMatchThresholds() throws IOException {
        String parent = "dungeontrain:dungeon_train/archive_my_reads";
        for (int t : ArchiveAdvancements.PRINT_THRESHOLDS) {
            Path json = DIR.resolve(printFile(t) + ".json");
            assertTrue(Files.isRegularFile(json), "missing " + json);
            assertEquals(ArchiveAdvancements.printActionId(t), actionIdOf(json));
            JsonObject root = JsonParser.parseString(Files.readString(json)).getAsJsonObject();
            assertEquals(parent, root.get("parent").getAsString(), json.toString());
            parent = "dungeontrain:dungeon_train/" + printFile(t);
        }
        try (Stream<Path> s = Files.list(DIR)) {
            assertEquals(ArchiveAdvancements.PRINT_THRESHOLDS.size(),
                s.filter(f -> f.getFileName().toString().startsWith("archive_printed")).count());
        }
    }

    @Test
    @DisplayName("Prints reach each threshold at exactly its count")
    void reachedThresholds() {
        assertEquals(List.of(), ArchiveAdvancements.reachedThresholds(0));
        assertEquals(List.of(1), ArchiveAdvancements.reachedThresholds(1));
        assertEquals(List.of(1), ArchiveAdvancements.reachedThresholds(4));
        assertEquals(List.of(1, 5), ArchiveAdvancements.reachedThresholds(5));
        assertEquals(List.of(1, 5), ArchiveAdvancements.reachedThresholds(19));
        assertEquals(List.of(1, 5, 20), ArchiveAdvancements.reachedThresholds(20));
        assertEquals(List.of(1, 5, 20), ArchiveAdvancements.reachedThresholds(500));
    }
}
