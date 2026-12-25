package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.SweepWindow.Box;
import games.brennan.dungeontrain.event.SweepWindow.Columns;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Coverage for {@link SweepWindow}: which footprint columns the train's block sweep reads. */
class SweepWindowTest {

    private static final double STEP = 0.1;

    private static Box box(double minX, double minZ) {
        return new Box(minX, 64, minZ, minX + 37, 71, minZ + 5);
    }

    private static Box boxAtY(double minX, double minY) {
        return new Box(minX, minY, 0, minX + 37, minY + 7, 5);
    }

    @Test
    @DisplayName("a carriage never seen before is read whole")
    void firstSightIsFull() {
        Box now = box(100.3, 0);
        assertEquals(SweepWindow.full(now), SweepWindow.pick(null, now, false));
    }

    @Test
    @DisplayName("a due carriage is read whole even after a plain step")
    void dueIsFull() {
        Box now = box(100.4, 0);
        assertEquals(SweepWindow.full(now), SweepWindow.pick(box(100.3, 0), now, true));
    }

    @Test
    @DisplayName("a parked carriage reads nothing between full passes")
    void stillIsEmpty() {
        assertTrue(SweepWindow.pick(box(100.3, 0), box(100.3, 0), false).isEmpty());
        assertEquals(0, SweepWindow.pick(box(100.3, 0), box(100.3, 0), false).count());
    }

    @Test
    @DisplayName("a forward step reads only the leading columns, across the full width")
    void forwardStepIsLeadingEdge() {
        Box before = box(100.3, 0);
        Box now = box(100.4, 0);
        Columns c = SweepWindow.pick(before, now, false);
        Columns all = SweepWindow.full(now);
        assertEquals(all.maxX(), c.maxX());
        assertEquals(all.minZ(), c.minZ());
        assertEquals(all.maxZ(), c.maxZ());
        assertTrue(c.maxX() - c.minX() <= 1, "at most two columns for a tenth-of-a-block step");
    }

    @Test
    @DisplayName("a backward step reads the trailing columns")
    void backwardStepIsTrailingEdge() {
        Box now = box(100.2, 0);
        Columns c = SweepWindow.pick(box(100.3, 0), now, false);
        assertEquals(SweepWindow.full(now).minX(), c.minX());
        assertTrue(c.maxX() - c.minX() <= 1);
    }

    @Test
    @DisplayName("a step along Z reads the leading Z columns")
    void zStepIsLeadingEdge() {
        Box now = box(100, 0.4);
        Columns c = SweepWindow.pick(box(100, 0.3), now, false);
        Columns all = SweepWindow.full(now);
        assertEquals(all.minX(), c.minX());
        assertEquals(all.maxX(), c.maxX());
        assertEquals(all.maxZ(), c.maxZ());
        assertTrue(c.maxZ() - c.minZ() <= 1);
    }

    @Test
    @DisplayName("a jump, a vertical move, a diagonal move or a resized box is read whole")
    void oddMovesAreFull() {
        Box before = box(100.3, 0);
        Box jumped = box(103.0, 0);
        assertEquals(SweepWindow.full(jumped), SweepWindow.pick(before, jumped, false));

        Box raised = boxAtY(100.4, 65);
        assertEquals(SweepWindow.full(raised), SweepWindow.pick(boxAtY(100.3, 64), raised, false));

        Box diagonal = box(100.4, 0.1);
        assertEquals(SweepWindow.full(diagonal), SweepWindow.pick(before, diagonal, false));

        Box grown = new Box(100.3, 64, 0, 138.3, 71, 5);
        assertEquals(SweepWindow.full(grown), SweepWindow.pick(before, grown, false));
    }

    @Test
    @DisplayName("over a long ride, every cell centre the box moves onto is in that tick's edge")
    void edgeNeverMissesAnEnteringColumn() {
        double minX = 100.07;
        Box before = box(minX, 0);
        for (int tick = 0; tick < 2000; tick++) {
            // Uneven steps, up to the jump limit, to cover lag catch-up ticks as well as the normal tenth.
            double step = tick % 97 == 0 ? 1.9 : tick % 13 == 0 ? 0.37 : STEP;
            minX += step;
            Box now = box(minX, 0);
            Columns c = SweepWindow.pick(before, now, false);
            for (int x = (int) Math.floor(now.minX()) - 1; x <= (int) Math.floor(now.maxX()) + 1; x++) {
                double centre = x + 0.5;
                boolean inNow = centre >= now.minX() && centre <= now.maxX();
                boolean inBefore = centre >= before.minX() && centre <= before.maxX();
                if (inNow && !inBefore) {
                    assertTrue(x >= c.minX() && x <= c.maxX(), "column " + x + " entered at tick " + tick + " but was not read");
                }
            }
            before = now;
        }
    }

    @Test
    @DisplayName("each carriage is due once per period, and carriages are spread across ticks")
    void fullPassIsStaggered() {
        for (long ship = -7; ship < 20; ship++) {
            int due = 0;
            for (long t = 1000; t < 1000 + SweepWindow.FULL_PERIOD_TICKS; t++) {
                if (SweepWindow.fullDue(t, ship)) due++;
            }
            assertEquals(1, due);
        }
        Set<Long> dueTicks = new HashSet<>();
        for (long ship = 0; ship < SweepWindow.FULL_PERIOD_TICKS; ship++) {
            for (long t = 0; t < SweepWindow.FULL_PERIOD_TICKS; t++) {
                if (SweepWindow.fullDue(t, ship)) dueTicks.add(t);
            }
        }
        assertEquals(SweepWindow.FULL_PERIOD_TICKS, dueTicks.size());
    }
}
