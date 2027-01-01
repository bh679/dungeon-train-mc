package games.brennan.dungeontrain.difficulty;

import games.brennan.dungeontrain.difficulty.BuilderBlocks.Kind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tests for {@link BuilderBlocks}: how often a builder gets each kind of block at a level. */
final class BuilderBlocksTest {

    private static final int ROLLS = 10_000;

    @Test
    @DisplayName("obsidian climbs from none at 500 to all of them at 1500")
    void obsidian() {
        assertEquals(0.0, BuilderBlocks.obsidianShare(200));
        assertEquals(0.0, BuilderBlocks.obsidianShare(500));
        assertEquals(0.001, BuilderBlocks.obsidianShare(501), 1e-9);
        assertEquals(0.5, BuilderBlocks.obsidianShare(1000), 1e-9);
        assertEquals(1.0, BuilderBlocks.obsidianShare(1500));
        assertEquals(1.0, BuilderBlocks.obsidianShare(9000));
    }

    @Test
    @DisplayName("planks and cobble are equally likely, in what obsidian leaves")
    void planksAndCobble() {
        assertShares(200, 0.5, 0.5, 0.0);
        assertShares(700, 0.4, 0.4, 0.2);
        assertShares(1000, 0.25, 0.25, 0.5);
        assertShares(1500, 0.0, 0.0, 1.0);
    }

    private static void assertShares(int level, double planks, double cobble, double obsidian) {
        Map<Kind, Integer> counts = new EnumMap<>(Kind.class);
        for (int i = 0; i < ROLLS; i++) counts.merge(BuilderBlocks.kindFor(level, (i + 0.5) / ROLLS), 1, Integer::sum);
        double off = 2.0 / ROLLS;
        assertEquals(planks, counts.getOrDefault(Kind.PLANKS, 0) / (double) ROLLS, off, "planks at " + level);
        assertEquals(cobble, counts.getOrDefault(Kind.COBBLE, 0) / (double) ROLLS, off, "cobble at " + level);
        assertEquals(obsidian, counts.getOrDefault(Kind.OBSIDIAN, 0) / (double) ROLLS, off, "obsidian at " + level);
    }
}
