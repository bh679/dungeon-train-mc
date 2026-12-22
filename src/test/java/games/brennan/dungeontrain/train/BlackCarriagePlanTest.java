package games.brennan.dungeontrain.train;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlackCarriagePlanTest {

    private static final long[] SEEDS = {0L, 1L, -42L, 123456789L, Long.MIN_VALUE, 0x5EEDL};
    private static final int RANGE = 5000;

    /** Group ordinals holding a black carriage, walking carriages from -RANGE to RANGE groups. */
    private static List<Long> blackGroups(long seed, int groupSize, LongPredicate portal) {
        List<Long> out = new ArrayList<>();
        for (long g = -RANGE; g <= RANGE; g++) {
            int count = 0;
            for (int s = 0; s < groupSize; s++) {
                if (BlackCarriagePlan.isBlack(seed, (int) (g * groupSize + s), groupSize, portal)) count++;
            }
            assertTrue(count <= 1, "more than one black carriage in group " + g);
            if (count == 1) out.add(g);
        }
        return out;
    }

    private static void assertGaps(List<Long> groups) {
        for (int i = 1; i < groups.size(); i++) {
            long gap = groups.get(i) - groups.get(i - 1);
            assertTrue(gap >= 2 && gap <= 10, "gap " + gap + " at group " + groups.get(i));
        }
    }

    @Test
    @DisplayName("every gap between black groups is 2 to 10 groups")
    void gapsInBounds() {
        for (long seed : SEEDS) {
            for (int groupSize : new int[]{1, 3, 5}) {
                List<Long> groups = blackGroups(seed, groupSize, g -> false);
                assertGaps(groups);
                // One per window of 6 groups.
                assertEquals((2 * RANGE + 1) / BlackCarriagePlan.WINDOW, groups.size(), 2);
            }
        }
    }

    @Test
    @DisplayName("portal groups never hold a black carriage and the bounds still hold")
    void portalGroupsSkipped() {
        LongPredicate portal = g -> Math.floorMod(g, 7L) == 0L; // denser than any shipped rate
        for (long seed : SEEDS) {
            List<Long> groups = blackGroups(seed, 3, portal);
            for (long g : groups) assertTrue(!portal.test(g), "black in portal group " + g);
            assertGaps(groups);
        }
    }

    @Test
    @DisplayName("pure: the same index gives the same answer")
    void pure() {
        for (int i = -300; i < 300; i++) {
            assertEquals(BlackCarriagePlan.isBlack(99L, i, 3), BlackCarriagePlan.isBlack(99L, i, 3));
        }
    }

    @Test
    @DisplayName("bounds constants match Brennan's rule")
    void constants() {
        assertEquals(2, BlackCarriagePlan.MIN_GAP);
        assertEquals(10, BlackCarriagePlan.MAX_GAP);
    }
}
