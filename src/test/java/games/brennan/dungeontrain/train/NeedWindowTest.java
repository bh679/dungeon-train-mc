package games.brennan.dungeontrain.train;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class NeedWindowTest {

    @Test
    void overlappingAndTouchingSpansJoin() {
        assertEquals(List.of(new NeedWindow(0, 50)),
            NeedWindow.merge(List.of(new NeedWindow(20, 50), new NeedWindow(0, 30)), 0));
        assertEquals(List.of(new NeedWindow(0, 20)),
            NeedWindow.merge(List.of(new NeedWindow(0, 10), new NeedWindow(11, 20)), 0));
    }

    @Test
    void spansFurtherApartThanTheBridgeStaySeparate() {
        // 6 carriages lie between 10 and 17: a bridge of 6 joins them, 5 does not.
        List<NeedWindow> two = List.of(new NeedWindow(0, 10), new NeedWindow(17, 30));
        assertEquals(List.of(new NeedWindow(0, 30)), NeedWindow.merge(two, 6));
        assertEquals(two, NeedWindow.merge(two, 5));
    }

    @Test
    void aSpanInsideAnotherDoesNotShrinkIt() {
        assertEquals(List.of(new NeedWindow(0, 40)),
            NeedWindow.merge(List.of(new NeedWindow(0, 40), new NeedWindow(10, 20)), 0));
    }

    @Test
    void emptySpansAreDroppedAndTheInputIsLeftAlone() {
        List<NeedWindow> in = List.of(new NeedWindow(5, 4), new NeedWindow(100, 141), new NeedWindow(-20, 21));
        assertEquals(List.of(new NeedWindow(-20, 21), new NeedWindow(100, 141)), NeedWindow.merge(in, 6));
        assertEquals(new NeedWindow(5, 4), in.get(0));
        assertEquals(List.of(), NeedWindow.merge(List.of(), 6));
    }

    @Test
    void extremeValuesDoNotOverflow() {
        List<NeedWindow> far = List.of(new NeedWindow(Integer.MIN_VALUE, Integer.MIN_VALUE + 5),
            new NeedWindow(Integer.MAX_VALUE - 5, Integer.MAX_VALUE));
        assertEquals(far, NeedWindow.merge(far, 6));
    }

    @Test
    void overlapIsInclusiveAtBothEnds() {
        NeedWindow s = new NeedWindow(10, 20);
        assertTrue(s.overlaps(8, 10));
        assertTrue(s.overlaps(20, 22));
        assertFalse(s.overlaps(7, 9));
        assertFalse(s.overlaps(21, 23));
        assertFalse(new NeedWindow(5, 4).overlaps(0, 10));
        assertTrue(NeedWindow.anyOverlaps(List.of(new NeedWindow(0, 3), s), 19, 21));
        assertFalse(NeedWindow.anyOverlaps(List.of(new NeedWindow(0, 3), s), 5, 8));
        assertFalse(NeedWindow.anyOverlaps(List.of(), 5, 8));
    }
}
