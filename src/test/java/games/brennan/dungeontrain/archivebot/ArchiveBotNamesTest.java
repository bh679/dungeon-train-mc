package games.brennan.dungeontrain.archivebot;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveBotNamesTest {

    private static final int ROLLS = 50_000;

    private static List<String> names(int count) {
        List<String> out = new ArrayList<>(count);
        for (int seed = 0; seed < count; seed++) {
            out.add(ArchiveBotNames.rollString(RandomSource.create(seed * 0x9E3779B97F4A7C15L)));
        }
        return out;
    }

    private static ArchiveBotNames.Kind groupOf(String name) {
        if (name.startsWith("Archiv")) return ArchiveBotNames.Kind.ARCHIVE;
        if (name.startsWith("Arch")) return ArchiveBotNames.Kind.ARCH;
        if (name.startsWith("Read")) return ArchiveBotNames.Kind.READ;
        if (name.startsWith("Scan")) return ArchiveBotNames.Kind.SCAN;
        if (name.startsWith("Cata")) return ArchiveBotNames.Kind.CATA;
        return ArchiveBotNames.Kind.MO;
    }

    @Test
    void sameSeedGivesSameName() {
        for (long seed = 0; seed < 200; seed++) {
            assertEquals(ArchiveBotNames.rollString(RandomSource.create(seed)),
                    ArchiveBotNames.rollString(RandomSource.create(seed)));
        }
        // No PlayerMob skins are loaded under unit tests, so roll() behaves like an empty pool.
        for (long seed = 0; seed < 200; seed++) {
            assertEquals(ArchiveBotNames.rollString(RandomSource.create(seed), r -> Optional.empty()),
                    ArchiveBotNames.roll(RandomSource.create(seed)).getString());
        }
    }

    @Test
    void rawPatternSharesMatchTheTable() {
        Map<ArchiveBotNames.Kind, Integer> counts = new EnumMap<>(ArchiveBotNames.Kind.class);
        RandomSource rng = RandomSource.create(42L);
        for (int i = 0; i < ROLLS; i++) {
            counts.merge(ArchiveBotNames.candidate(rng).kind(), 1, Integer::sum);
        }
        int total = ArchiveBotNames.PATTERNS.stream().mapToInt(ArchiveBotNames.KindWeight::weight).sum();
        for (ArchiveBotNames.KindWeight pattern : ArchiveBotNames.PATTERNS) {
            double expected = 100.0 * pattern.weight() / total;
            double actual = 100.0 * counts.getOrDefault(pattern.kind(), 0) / ROLLS;
            assertEquals(expected, actual, 1.5, pattern.kind() + " share");
        }
    }

    @Test
    void everyGroupAppearsAfterFilteringAndStaysNearItsShare() {
        Map<ArchiveBotNames.Kind, Integer> counts = new EnumMap<>(ArchiveBotNames.Kind.class);
        for (String name : names(ROLLS)) {
            counts.merge(groupOf(name), 1, Integer::sum);
        }
        int total = ArchiveBotNames.PATTERNS.stream().mapToInt(ArchiveBotNames.KindWeight::weight).sum();
        for (ArchiveBotNames.KindWeight pattern : ArchiveBotNames.PATTERNS) {
            double expected = 100.0 * pattern.weight() / total;
            double actual = 100.0 * counts.getOrDefault(pattern.kind(), 0) / ROLLS;
            assertEquals(expected, actual, 4.0, pattern.kind() + " share after re-rolls");
        }
    }

    @Test
    void neverBlockedOrTheMoCharacter() {
        for (String name : names(ROLLS)) {
            String upper = name.toUpperCase(Locale.ROOT);
            assertFalse(ArchiveBotNames.BLOCK_EXACT.contains(upper), name);
            assertFalse(upper.startsWith("B") && upper.endsWith("MO"), name);
            String low = name.toLowerCase(Locale.ROOT);
            for (String bad : ArchiveBotNames.BLOCK_SUBSTRINGS) {
                assertFalse(low.contains(bad), name + " contains " + bad);
            }
            assertFalse(low.startsWith("archivev"), name);
        }
    }

    @Test
    void moNamesAreCapitalsWithoutDash() {
        int mo = 0;
        for (String name : names(ROLLS)) {
            if (groupOf(name) == ArchiveBotNames.Kind.MO) {
                mo++;
                assertEquals(name.toUpperCase(Locale.ROOT), name);
                assertFalse(name.contains("-"), name);
                assertTrue(name.endsWith("MO"), name);
            }
        }
        assertTrue(mo > 0);
    }

    @Test
    void namesFitTheNameplate() {
        for (String name : names(ROLLS)) {
            assertTrue(name.length() >= 3 && name.length() <= 20, name);
            assertTrue(name.chars().allMatch(Character::isLetter), name);
        }
    }

    @Test
    void noLiveEyeTermAppearsInAnyName() throws IOException {
        List<String> terms = new ArrayList<>();
        try (InputStream in = ArchiveBotNamesTest.class
                .getResourceAsStream("/assets/dungeontrain/moderation/live_words.json")) {
            assertNotNull(in, "baked live_words.json");
            JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (String bucket : List.of("hard", "word")) {
                for (JsonElement term : json.getAsJsonArray(bucket)) {
                    String t = term.getAsString().toLowerCase(Locale.ROOT).trim();
                    if (t.length() >= 3) terms.add(t);
                }
            }
        }
        assertFalse(terms.isEmpty());
        assertFalse(ArchiveBotNames.LIVE_WORD_TERMS.isEmpty(), "generator loaded the baked Live Eye terms");
        for (String name : names(ROLLS)) {
            String low = name.toLowerCase(Locale.ROOT);
            for (String term : terms) {
                assertFalse(low.contains(term), name + " contains Live Eye term");
            }
        }
    }

    @Test
    void aboutOneInFiftyBorrowsAPlayerMobName() {
        int borrowed = 0;
        for (int seed = 0; seed < ROLLS; seed++) {
            String name = ArchiveBotNames.rollString(RandomSource.create(seed), r -> Optional.of("Steve Borrowed"));
            if (name.equals("Steve Borrowed")) borrowed++;
        }
        assertEquals(2.0, 100.0 * borrowed / ROLLS, 0.4, "borrowed share %");
    }

    @Test
    void unusableBorrowedNamesFallThroughToTheGenerator() {
        for (String bad : List.of("", "   ", "A name far too long for the nameplate", "Cassidy")) {
            for (int seed = 0; seed < 2_000; seed++) {
                String name = ArchiveBotNames.rollString(RandomSource.create(seed), r -> Optional.of(bad));
                assertFalse(name.isBlank());
                assertFalse(name.equals(bad.trim()) && !bad.isBlank(), "used unusable pool name " + bad);
            }
        }
        for (int seed = 0; seed < 2_000; seed++) {
            assertFalse(ArchiveBotNames.rollString(RandomSource.create(seed), r -> Optional.empty()).isBlank());
        }
    }

    /** Writes a sample for Gate 2 review; never fails. */
    @Test
    void writesReviewSample() throws IOException {
        // Spread the seeds (as real UUID-derived seeds are); neighbouring small seeds share first rolls.
        List<String> sample = new ArrayList<>();
        for (long i = 1; i <= 60; i++) {
            sample.add(ArchiveBotNames.rollString(RandomSource.create(i * 0x9E3779B97F4A7C15L)));
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < sample.size(); i++) {
            text.append(String.format("%-14s", sample.get(i))).append(i % 6 == 5 ? "\n" : "  ");
        }
        Path out = Path.of("build", "archive-bot-names-sample.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, text.toString());
    }
}
