package games.brennan.dungeontrain.train.memorial;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which way a rider is going, and when a memorial is behind them for good. */
final class MemorialCourseTest {

    private static final UUID TRAIN = new UUID(0, 1);

    private static MemorialCourse walk(MemorialCourse from, int to) {
        MemorialCourse c = from;
        int step = Integer.signum(to - from.carriage());
        while (c.carriage() != to) c = c.seen(TRAIN, c.carriage() + step);
        return c;
    }

    @Test
    @DisplayName("nobody is going anywhere until they leave their first carriage")
    void standingStill() {
        MemorialCourse c = MemorialCourse.start(TRAIN, 4).seen(TRAIN, 4);
        assertFalse(c.ahead(5));
        assertFalse(c.ahead(3));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, -1})
    @DisplayName("turning round is noticed after three carriages back, however far they had come")
    void turningRound(int dir) {
        MemorialCourse out = walk(MemorialCourse.start(TRAIN, 0), 100 * dir);
        assertTrue(out.ahead(101 * dir));
        MemorialCourse twoBack = walk(out, 98 * dir);
        assertTrue(twoBack.ahead(101 * dir), "two carriages back is not turning round");
        MemorialCourse back = walk(twoBack, 97 * dir);
        assertFalse(back.ahead(101 * dir));
        assertTrue(back.ahead(90 * dir));
        assertEquals(-dir, back.dir());
    }

    @Test
    @DisplayName("a teleport or another train starts afresh")
    void startsAfresh() {
        MemorialCourse c = walk(MemorialCourse.start(TRAIN, 0), 10);
        assertEquals(0, c.seen(TRAIN, 60).dir());
        assertEquals(0, c.seen(new UUID(0, 2), 11).dir());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, -1})
    @DisplayName("left behind at 50 carriages past the closest they came")
    void fiftyCarriages(int dir) {
        int room = 30 * dir;
        int closest = MemorialCourse.start(TRAIN, 20 * dir).distanceTo(room);
        assertEquals(10, closest);
        assertFalse(MemorialCourse.leftBehind(closest, MemorialCourse.start(TRAIN, -29 * dir).distanceTo(room)));
        assertTrue(MemorialCourse.leftBehind(closest, MemorialCourse.start(TRAIN, -30 * dir).distanceTo(room)));
    }
}
