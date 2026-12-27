package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.train.ExtraHostileSpawner.Occupants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which rooms may get an extra hostile, and how often. */
class ExtraHostileSpawnerTest {

    private static boolean rolls(long seed, int carriage) {
        return ExtraHostileSpawner.rollsExtra(ExtraHostileSpawner.rollFor(seed, carriage));
    }

    @Test
    @DisplayName("a hostile, a villager or a block that makes hostiles each rule the room out")
    void occupiedRoomsAreRuledOut() {
        assertTrue(new Occupants(false, false, false).allowsExtra());
        assertFalse(new Occupants(true, false, false).allowsExtra());
        assertFalse(new Occupants(false, true, false).allowsExtra());
        assertFalse(new Occupants(false, false, true).allowsExtra());
    }

    @Test
    @DisplayName("one room in four, in any world, ahead of or behind the start")
    void oneRoomInFour() {
        for (long seed : new long[] {0L, 1L, -7L, 123_456_789_012_345L}) {
            long hits = IntStream.range(-10_000, 10_000).filter(c -> rolls(seed, c)).count();
            assertEquals(0.25, hits / 20_000.0, 0.015, "seed " + seed);
        }
    }

    @Test
    @DisplayName("neighbouring rooms roll independently")
    void neighboursAreIndependent() {
        long both = IntStream.range(0, 40_000).filter(c -> rolls(42L, c) && rolls(42L, c + 1)).count();
        assertEquals(0.0625, both / 40_000.0, 0.008);
    }

    @Test
    @DisplayName("the same room answers the same way every time")
    void repeatable() {
        for (int c = 0; c < 500; c++) assertEquals(rolls(9L, c), rolls(9L, c));
    }
}
