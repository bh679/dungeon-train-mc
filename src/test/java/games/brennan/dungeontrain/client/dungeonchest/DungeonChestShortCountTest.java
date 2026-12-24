package games.brennan.dungeontrain.client.dungeonchest;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Dungeon Chest's short counts: whole-number maths that writes what {@code String.format} would. */
class DungeonChestShortCountTest {

    private static String formatted(long count, double unit, String suffix) {
        return String.format(Locale.ROOT, "%.1f" + suffix, count / unit).replace(".0" + suffix, suffix);
    }

    @Test
    void readsShort() {
        assertEquals("999", DungeonChestScreen.shortCount(999));
        assertEquals("1k", DungeonChestScreen.shortCount(1_000));
        assertEquals("1.7k", DungeonChestScreen.shortCount(1_728));
        assertEquals("10k", DungeonChestScreen.shortCount(9_999));
        assertEquals("12k", DungeonChestScreen.shortCount(12_900));
        assertEquals("1.2M", DungeonChestScreen.shortCount(1_200_000));
        assertEquals("12M", DungeonChestScreen.shortCount(12_900_000));
    }

    @Test
    void everyThousandMatchesTheFormatter() {
        for (long n = 1_000; n < 10_000; n++) assertEquals(formatted(n, 1_000.0, "k"), DungeonChestScreen.shortCount(n));
    }

    @Test
    void everyMillionRoundingEdgeMatchesTheFormatter() {
        for (long edge = 1_050_000; edge < 10_000_000; edge += 100_000) {
            for (long n = edge - 2; n <= edge + 2; n++) {
                assertEquals(formatted(n, 1_000_000.0, "M"), DungeonChestScreen.shortCount(n));
            }
        }
    }
}
