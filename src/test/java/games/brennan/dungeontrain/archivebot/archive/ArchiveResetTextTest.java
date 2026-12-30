package games.brennan.dungeontrain.archivebot.archive;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the Reset perks pages tell the player. Pressing Reset only books it: the perks are reset when the
 * player dies ({@link ArchiveResetEvents#applyBooked}), so every page has to say "when you die".
 */
class ArchiveResetTextTest {

    private static final String K = "gui.dungeontrain.archive.reset.";
    private static final String CONFIRM = K + "confirm.body";
    private static final List<String> NO_NUMBER = List.of(K + "done", K + "done.body", K + "booked");

    private static Path langDir() {
        return RepoPaths.root().resolve("src/main/resources/assets/dungeontrain/lang");
    }

    private static JsonObject read(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static int count(String text, String part) {
        return (text.length() - text.replace(part, "").length()) / part.length();
    }

    @Test
    void everyPageSaysTheResetHappensAtDeath() throws IOException {
        JsonObject en = read(langDir().resolve("en_us.json"));
        for (String key : List.of(CONFIRM, K + "done.body", K + "booked")) {
            String text = en.get(key).getAsString();
            assertTrue(text.contains("when you die"), key + ": " + text);
        }
        assertEquals("Reset booked", en.get(K + "done").getAsString());
        assertFalse(en.get(K + "done.body").getAsString().contains("again"));
    }

    @Test
    void everyLanguageHasThePagesAndKeepsThePointsNumberOnce() throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.list(langDir())) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(files.size() > 1, "no translations found");
        for (Path file : files) {
            JsonObject lang = read(file);
            String confirm = lang.get(CONFIRM).getAsString();
            assertEquals(1, count(confirm, "%s"), file.getFileName() + " " + CONFIRM);
            assertEquals(1, count(confirm, "%"), file.getFileName() + " " + CONFIRM);
            for (String key : NO_NUMBER) {
                assertTrue(lang.has(key), file.getFileName() + " is missing " + key);
                String text = lang.get(key).getAsString();
                assertFalse(text.isBlank(), file.getFileName() + " " + key);
                assertEquals(0, count(text, "%"), file.getFileName() + " " + key);
            }
        }
    }

    @Test
    void everyPageOfASingleReversalSaysItHappensAtDeath() throws IOException {
        JsonObject en = read(langDir().resolve("en_us.json"));
        String r = "gui.dungeontrain.archive.reverse.";
        for (String key : List.of(r + "booked", r + "change", r + "confirm.body", r + "done.body")) {
            assertTrue(en.get(key).getAsString().contains("when you die") || en.get(key).getAsString().contains("When you die"), key);
        }
    }

    @Test
    void everyLanguageHasTheReversalPagesWithTheirNumbers() throws IOException {
        JsonObject en = read(langDir().resolve("en_us.json"));
        List<String> keys = en.keySet().stream().filter(k -> k.startsWith("gui.dungeontrain.archive.reverse.")).toList();
        assertFalse(keys.isEmpty());
        try (Stream<Path> s = Files.list(langDir())) {
            for (Path file : s.filter(p -> p.getFileName().toString().endsWith(".json")).toList()) {
                JsonObject lang = read(file);
                for (String key : keys) {
                    assertTrue(lang.has(key), file.getFileName() + " is missing " + key);
                    assertEquals(count(en.get(key).getAsString(), "%s"), count(lang.get(key).getAsString(), "%s"),
                        file.getFileName() + " " + key);
                }
            }
        }
    }
}
