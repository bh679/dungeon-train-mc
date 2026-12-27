package games.brennan.dungeontrain.difficulty;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.difficulty.ExtraHostilePool.Family;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The extra hostile's mob list and weights. */
class ExtraHostilePoolTest {

    private static final List<String> KINDS =
        ExtraHostilePool.FAMILIES.stream().flatMap(f -> f.kinds().stream()).toList();

    @Test
    @DisplayName("80 zombies, 13 skeletons, 5 spiders, 2 creepers in every 100")
    void weights() {
        Map<String, Long> hits = IntStream.range(0, 100).mapToObj(ExtraHostilePool::familyAt)
            .collect(Collectors.groupingBy(Family::name, Collectors.counting()));
        assertEquals(Map.of("zombies", 80L, "skeletons", 13L, "spiders", 5L, "creepers", 2L), hits);
        assertThrows(IllegalArgumentException.class, () -> ExtraHostilePool.familyAt(100));
    }

    @Test
    @DisplayName("spawn level 0 is always a slime, and a slime is never picked above it")
    void slimesOnlyAtLevelZero() {
        RandomSource rng = RandomSource.create(3);
        assertEquals(ExtraHostilePool.SLIME, ExtraHostilePool.pick(0, rng));
        assertFalse(KINDS.contains(ExtraHostilePool.SLIME));
        assertTrue(IntStream.range(0, 20_000).mapToObj(i -> ExtraHostilePool.pick(1, rng))
            .collect(Collectors.toSet()).containsAll(KINDS), "every kind can come up at level 1");
    }

    @Test
    @DisplayName("37 different mobs, each a known hostile")
    void kindsAreKnownHostiles() throws IOException {
        assertEquals(37, KINDS.size());
        assertEquals(KINDS.size(), new HashSet<>(KINDS).size());
        JsonObject categories = JsonParser.parseString(Files.readString(
            projectRoot().resolve("scripts/advancements/mob-photos/categories.json"))).getAsJsonObject()
            .getAsJsonObject("categories");
        for (String id : KINDS) {
            assertTrue(categories.has(id), id + " is not a known mob");
            assertEquals("hostile", categories.get(id).getAsString(), id);
        }
    }

    /** Tests may run from a folder below the project root. */
    private static Path projectRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isDirectory(dir.resolve("src/main/resources"))) dir = dir.getParent();
        if (dir == null) throw new IllegalStateException("project root not found");
        return dir;
    }
}
