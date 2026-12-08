package games.brennan.dungeontrain.narrative;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tiered delivery of the top-level welcome books ({@link StartingBookTiers}). */
final class StartingBookTiersTest {

    private static Path root() {
        return RepoPaths.resources().resolve("data/dungeontrain/narratives/starting_books");
    }

    private static RandomBookFile book(String name, double weight) {
        return new RandomBookFile(ResourceLocation.fromNamespaceAndPath("dungeontrain", name), name, "Brennan Hatton",
            0, weight, List.of("text"));
    }

    // The shipped layout: T1 questions, T2 answers, T3 eight books (two shown), T4 two low-weight books.
    private static final RandomBookFile QUESTIONS = book("questions", 1);
    private static final RandomBookFile ANSWERS = book("brennan_intro", 1);
    private static final RandomBookFile JOURNEY = book("journey", 1);
    private static final RandomBookFile LIGHTING = book("lighting", 1);
    private static final RandomBookFile GAME = book("meme_start", 0.5);
    private static final RandomBookFile DESCRIPTION = book("description", 0.1);
    private static final List<RandomBookFile> POOL =
        List.of(ANSWERS, DESCRIPTION, JOURNEY, LIGHTING, GAME, QUESTIONS);
    private static final Map<String, Integer> TIER = Map.of(
        "questions", 1, "brennan_intro", 2, "journey", 3, "lighting", 3, "meme_start", 4, "description", 4);
    private static final ToIntFunction<RandomBookFile> TIER_OF = b -> TIER.getOrDefault(b.basename(), 1);

    private static Set<String> picksOver(Set<String> read) {
        Set<String> out = new HashSet<>();
        for (long seed = 0; seed < 500; seed++) {
            out.add(StartingBookTiers.pick(POOL, TIER_OF, read, seed * 7919L).orElseThrow().basename());
        }
        return out;
    }

    @Test
    @DisplayName("nothing read: only tier 1 is delivered")
    void tierOneFirst() {
        assertEquals(Set.of("questions"), picksOver(Set.of()));
        assertEquals(1, StartingBookTiers.currentTier(POOL, TIER_OF, Set.of()).getAsInt());
    }

    @Test
    @DisplayName("tier 2 opens only once tier 1 is read")
    void tierTwoAfterTierOne() {
        assertEquals(Set.of("brennan_intro"), picksOver(Set.of("questions")));
    }

    @Test
    @DisplayName("tier 3 hands out its unread books only, and needs every one read before tier 4")
    void tierThreeUnreadOnly() {
        assertEquals(Set.of("journey", "lighting"), picksOver(Set.of("questions", "brennan_intro")));
        assertEquals(Set.of("lighting"), picksOver(Set.of("questions", "brennan_intro", "journey")));
    }

    @Test
    @DisplayName("tier 4 books are each delivered despite their low weights")
    void tierFourLowWeights() {
        Set<String> read = Set.of("questions", "brennan_intro", "journey", "lighting");
        assertEquals(Set.of("meme_start", "description"), picksOver(read));
        assertEquals(Set.of("description"), picksOver(Set.of("questions", "brennan_intro", "journey", "lighting", "meme_start")));
    }

    @Test
    @DisplayName("everything read: back to the weighted roll over the whole pool")
    void allReadRollsEverything() {
        Set<String> all = Set.of("questions", "brennan_intro", "journey", "lighting", "meme_start", "description");
        assertTrue(StartingBookTiers.currentTier(POOL, TIER_OF, all).isEmpty());
        Set<String> picks = picksOver(all);
        assertTrue(picks.containsAll(Set.of("questions", "brennan_intro", "journey", "lighting")), picks.toString());
    }

    @Test
    @DisplayName("an unread tier of zero-weight books does not block delivery")
    void zeroWeightTierFallsBack() {
        List<RandomBookFile> pool = List.of(book("dead", 0), book("live", 1));
        Map<String, Integer> tiers = Map.of("dead", 1, "live", 2);
        assertEquals("live", StartingBookTiers.pick(pool, b -> tiers.get(b.basename()), Set.of(), 42L)
            .orElseThrow().basename());
        assertTrue(StartingBookTiers.pick(List.of(), TIER_OF, Set.of(), 1L).isEmpty());
    }

    @Test
    @DisplayName("parseTier: missing → 1, below 1 clamps to 1")
    void parseTierDefaults() throws Exception {
        assertEquals(1, RandomBookCodec.parseTier(stream("{\"variants\":[\"x\"]}")));
        assertEquals(3, RandomBookCodec.parseTier(stream("{\"tier\":3}")));
        assertEquals(1, RandomBookCodec.parseTier(stream("{\"tier\":0}")));
    }

    @Test
    @DisplayName("every shipped top-level starting book declares its tier, matching the agreed order")
    void shippedTiers() throws IOException {
        Map<String, Integer> expected = Map.ofEntries(
            Map.entry("questions", 1),
            Map.entry("brennan_intro", 2),
            Map.entry("a_paper_algorithm", 3), Map.entry("blank_pages", 3), Map.entry("infinite_vs_repeat", 3),
            Map.entry("journey", 3), Map.entry("lighting", 3), Map.entry("looking_for_answers", 3),
            Map.entry("more_questions_next_time", 3), Map.entry("what_is_an_end", 3),
            Map.entry("meme_start", 4), Map.entry("description", 4));
        Set<String> seen = new HashSet<>();
        try (Stream<Path> files = Files.list(root())) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                String name = f.getFileName().toString().replace(".json", "");
                try (Reader r = Files.newBufferedReader(f)) {
                    JsonObject root = JsonParser.parseReader(r).getAsJsonObject();
                    assertTrue(root.has("tier"), name + " has no tier");
                    assertEquals(expected.get(name), root.get("tier").getAsInt(), name);
                }
                seen.add(name);
            }
        }
        assertEquals(expected.keySet(), seen);
        assertFalse(seen.isEmpty());
    }

    private static ByteArrayInputStream stream(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }
}
