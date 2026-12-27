package games.brennan.dungeontrain.difficulty;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Brennan's table: which level a room's extra hostile is geared at. */
class ExtraHostileCurveTest {

    private static final int ROLLS = 4000;

    @ParameterizedTest(name = "room {0}: {1} or {2}")
    @CsvSource({"1,0,0", "2,0,0", "3,0,1", "4,1,1", "5,1,2", "6,1,2", "7,2,2", "8,2,2", "9,2,3", "10,2,3", "11,2,3",
        "12,3,3", "50,19,19", "100,46,46", "200,110,110", "300,184,184", "400,264,264", "500,350,350", "1000,700,700"})
    void levelsMatchTheTable(int room, int low, int high) {
        RandomSource rng = RandomSource.create(room);
        int[] seen = IntStream.range(0, ROLLS).map(i -> ExtraHostileCurve.spawnLevel(room, rng)).toArray();
        assertEquals(low, IntStream.of(seen).min().orElseThrow());
        assertEquals(high, IntStream.of(seen).max().orElseThrow());
        if (low != high) assertEquals(0.5, IntStream.of(seen).filter(s -> s == low).count() / (double) ROLLS, 0.04);
    }

    @Test
    @DisplayName("level 0 rooms get nothing")
    void levelZeroGetsNothing() {
        assertEquals(ExtraHostileCurve.NONE, ExtraHostileCurve.spawnLevel(0, RandomSource.create(1)));
    }

    @Test
    @DisplayName("the extra is always below its room, and never gets weaker further down the train")
    void alwaysBehindTheRoomAndClimbing() {
        RandomSource rng = RandomSource.create(2);
        int previous = 0;
        for (int room = 1; room <= 3000; room++) {
            int spawn = ExtraHostileCurve.spawnLevel(room, rng);
            assertTrue(spawn < room, "room " + room + " got " + spawn);
            if (room > 12) assertTrue(spawn >= previous, "room " + room + " dropped to " + spawn);
            previous = spawn;
        }
    }
}
