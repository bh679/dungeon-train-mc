package games.brennan.dungeontrain.narrative;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds every translated leaderboard heading to the room page one keeps for it.
 *
 * <p>The heading wraps on the reader's client and the page has a fixed number of lines, so a heading
 * one line too long pushes the last score off the page while its name still shows. Nothing fails when
 * that happens; it only looks wrong, and only in that language. A failure here means: shorten that
 * translation (then restamp its provenance).</p>
 */
class LeaderboardHeadingFitTest {

    private static final int LANGUAGES = 22;

    /** A version as long as the ones in circulation, for the wordings that name one. */
    private static final String VERSION = "0.2937";

    /** Letters the headings use that the game draws wider than {@link BookColumnLayout} assumes. */
    private static final Map<Integer, String> WIDER_GLYPHS = Map.of(
        7, "дщыђ«»đ",
        8, "юШơờớởỡợưừứửữự",
        9, "—",
        10, "Œœ");

    @Test
    @DisplayName("every current board's heading leaves room for every rank on page one, in every language")
    void currentHeadingsFit() throws IOException {
        List<String> tooLong = new ArrayList<>();
        for (Map.Entry<String, JsonObject> locale : locales().entrySet()) {
            for (LeaderboardCategory category : LeaderboardCategory.values()) {
                check(tooLong, locale.getKey(), category, heading(locale.getValue(), category),
                    LeaderboardBookFactory.FIRST_PAGE_ROWS);
            }
        }
        assertTrue(tooLong.isEmpty(), String.join("\n", tooLong));
    }

    @Test
    @DisplayName("every retired board's heading leaves room too, however its era is worded")
    void retiredHeadingsFit() throws IOException {
        List<String> tooLong = new ArrayList<>();
        for (Map.Entry<String, JsonObject> locale : locales().entrySet()) {
            JsonObject lang = locale.getValue();
            List<String> eras = List.of(
                fill(text(lang, LeaderboardBookFactory.ERA_VERSION_RANGE_KEY), VERSION, VERSION),
                fill(text(lang, LeaderboardBookFactory.ERA_VERSION_BEFORE_KEY), VERSION),
                fill(text(lang, LeaderboardBookFactory.ERA_VERSION_ONWARD_KEY), VERSION),
                fill(text(lang, LeaderboardBookFactory.ERA_YEAR_KEY), "2026"));
            for (LeaderboardCategory category : LeaderboardPool.eraCategories()) {
                for (String era : eras) {
                    check(tooLong, locale.getKey(), category,
                        fill(text(lang, LeaderboardBookFactory.ERA_KEY), heading(lang, category), era),
                        LeaderboardBookFactory.RETIRED_FIRST_PAGE_ROWS);
                }
            }
        }
        assertTrue(tooLong.isEmpty(), String.join("\n", tooLong));
    }

    @Test
    @DisplayName("the wrap breaks at spaces, and mid-text where a language has none")
    void wrapsLikeTheGame() {
        assertEquals(1, lines("a".repeat(19)));
        assertEquals(2, lines("a".repeat(20)));
        assertEquals(2, lines("a".repeat(15) + " " + "a".repeat(15)));
        assertEquals(2, lines("列".repeat(13)));
    }

    private static void check(List<String> tooLong, String locale, LeaderboardCategory category,
                              String heading, int ranks) {
        int used = lines(heading) + 1 + ranks * LeaderboardBookFactory.LINES_PER_ENTRY;
        if (used > LeaderboardBookFactory.VISIBLE_LINES) {
            tooLong.add(locale + " " + category + ": page one needs " + used + " lines, "
                + LeaderboardBookFactory.VISIBLE_LINES + " show: " + heading);
        }
    }

    private static String heading(JsonObject lang, LeaderboardCategory category) {
        String subject = text(lang, category.headerKey());
        return category.scopeKey() == null ? subject : fill(text(lang, category.scopeKey()), subject);
    }

    private static String text(JsonObject lang, String key) {
        assertTrue(lang.has(key), "missing " + key);
        return lang.get(key).getAsString();
    }

    private static String fill(String format, Object... args) {
        return String.format(Locale.ROOT, format, args);
    }

    /** Lines {@code text} takes on a book page, broken the way the game's own splitter does. */
    private static int lines(String text) {
        int lines = 1;
        int start = 0;
        int lastSpace = -1;
        int px = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') lastSpace = i;
            px += width(c);
            if (px <= BookColumnLayout.PAGE_WIDTH_PX || i == start) continue;
            start = lastSpace >= start ? lastSpace + 1 : i;
            lines++;
            i = start - 1;
            lastSpace = -1;
            px = 0;
        }
        return lines;
    }

    private static int width(char c) {
        return WIDER_GLYPHS.entrySet().stream()
            .filter(e -> e.getValue().indexOf(c) >= 0)
            .map(Map.Entry::getKey)
            .findFirst()
            .orElseGet(() -> BookColumnLayout.charWidth(c));
    }

    private static Map<String, JsonObject> locales() throws IOException {
        Map<String, JsonObject> out = new TreeMap<>();
        try (Stream<Path> files = Files.list(RepoPaths.langFile("en_us").getParent())) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                out.put(file.getFileName().toString().replace(".json", ""),
                    JsonParser.parseString(Files.readString(file)).getAsJsonObject());
            }
        }
        assertEquals(LANGUAGES, out.size(), "languages checked");
        return out;
    }
}
