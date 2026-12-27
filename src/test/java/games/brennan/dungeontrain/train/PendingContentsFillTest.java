package games.brennan.dungeontrain.train;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which new groups count as near a player, and so are filled on the tick they are built. */
class PendingContentsFillTest {

    private static final double REACH = PendingContentsFill.NEAR_BLOCKS;

    @Test
    void aPlayerBesideTheGroupIsNear() {
        assertTrue(PendingContentsFill.anyWithin(List.of(new double[] {110, 3}), 100, 137, 0, REACH));
    }

    @Test
    void distanceIsMeasuredFromTheNearerEnd() {
        assertTrue(PendingContentsFill.anyWithin(List.of(new double[] {137 + 63, 0}), 100, 137, 0, REACH));
        assertFalse(PendingContentsFill.anyWithin(List.of(new double[] {137 + 65, 0}), 100, 137, 0, REACH));
        assertTrue(PendingContentsFill.anyWithin(List.of(new double[] {100 - 63, 0}), 100, 137, 0, REACH));
        assertFalse(PendingContentsFill.anyWithin(List.of(new double[] {100 - 65, 0}), 100, 137, 0, REACH));
    }

    @Test
    void sidewaysDistanceCounts() {
        assertTrue(PendingContentsFill.anyWithin(List.of(new double[] {120, 60}), 100, 137, 0, REACH));
        assertFalse(PendingContentsFill.anyWithin(List.of(new double[] {120, 70}), 100, 137, 0, REACH));
    }

    @Test
    void onePlayerNearIsEnough() {
        assertTrue(PendingContentsFill.anyWithin(
            List.of(new double[] {900, 0}, new double[] {130, -10}), 100, 137, 0, REACH));
    }

    @Test
    void nobodyMeansNobodyNear() {
        assertFalse(PendingContentsFill.anyWithin(List.of(), 100, 137, 0, REACH));
    }
}
