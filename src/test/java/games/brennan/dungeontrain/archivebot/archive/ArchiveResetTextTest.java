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
 * What the Reset perks pages tell the player. A reset on a carriage keeps every perk locked until death and
 * loses that life's Cosmic Apple points ({@link ArchiveResetEvents#reset}), so the text has to say so.
 */
class ArchiveResetTextTest {

    private static final String CONFIRM = "gui.dungeontrain.archive.reset.confirm.body";
    private static final String DONE = "gui.dungeontrain.archive.reset.done.body";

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
    void confirmSaysPerksStayLockedUntilDeathAndApplePointsAreLost() throws IOException {
        String confirm = read(langDir().resolve("en_us.json")).get(CONFIRM).getAsString();
        assertTrue(confirm.contains("until you die"), confirm);
        assertTrue(confirm.contains("Cosmic Apples"), confirm);
        assertTrue(confirm.contains("lost"), confirm);
    }

    @Test
    void doneDoesNotPromiseSpendingNow() throws IOException {
        String done = read(langDir().resolve("en_us.json")).get(DONE).getAsString();
        assertTrue(done.contains("when you die"), done);
        assertFalse(done.contains("again"), done);
    }

    @Test
    void everyLanguageKeepsThePointsNumberOnce() throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.list(langDir())) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(files.size() > 1, "no translations found");
        for (Path file : files) {
            JsonObject lang = read(file);
            for (String key : List.of(CONFIRM, DONE)) {
                assertTrue(lang.has(key), file.getFileName() + " is missing " + key);
                String text = lang.get(key).getAsString();
                assertEquals(1, count(text, "%s"), file.getFileName() + " " + key);
                assertEquals(1, count(text, "%"), file.getFileName() + " " + key);
            }
        }
    }
}
