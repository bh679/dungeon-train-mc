package games.brennan.dungeontrain.train;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParkedContainersTest {

    private static final BlockPos A = new BlockPos(1, 2, 3);
    private static final BlockPos B = new BlockPos(4, 5, 6);

    private static Function<BlockPos, StorageContents.Snapshot> live(Map<BlockPos, Long> sigs) {
        return pos -> sigs.containsKey(pos) ? new StorageContents.Snapshot(0, sigs.get(pos), 0) : null;
    }

    @Test
    void releasesAChangedCellOnTheRelay() {
        ParkedContainers parked = new ParkedContainers();
        parked.park(A, 10L);
        List<BlockPos> sent = new ArrayList<>();
        assertEquals(1, parked.release(true, false, live(Map.of(A, 11L)), sent::add));
        assertEquals(List.of(A), sent);
        assertTrue(parked.isEmpty());
    }

    @Test
    void firstBaselineWins() {
        ParkedContainers parked = new ParkedContainers();
        parked.park(A, 10L);
        parked.park(A, 11L); // reopened after a first take
        List<BlockPos> sent = new ArrayList<>();
        // Put back exactly as it was before the first take: nothing to send.
        assertEquals(0, parked.release(true, false, live(Map.of(A, 10L)), sent::add));
        assertTrue(sent.isEmpty());
        assertTrue(parked.isEmpty());
    }

    @Test
    void unreadableCellIsDropped() {
        ParkedContainers parked = new ParkedContainers();
        parked.park(A, 10L);
        List<BlockPos> sent = new ArrayList<>();
        assertEquals(0, parked.release(true, false, live(Map.of()), sent::add));
        assertTrue(parked.isEmpty());
    }

    @Test
    void freshBuildHoldsUntilBlockEdited() {
        ParkedContainers parked = new ParkedContainers();
        parked.park(A, 10L);
        parked.park(B, 20L);
        List<BlockPos> sent = new ArrayList<>();
        assertEquals(0, parked.release(false, false, live(Map.of(A, 11L, B, 21L)), sent::add));
        assertFalse(parked.isEmpty());
        assertEquals(2, parked.release(false, true, live(Map.of(A, 11L, B, 21L)), sent::add));
        assertEquals(2, sent.size());
    }

    @Test
    void unparkForgetsTheCell() {
        ParkedContainers parked = new ParkedContainers();
        parked.park(A, 10L);
        parked.unpark(A);
        assertTrue(parked.isEmpty());
    }
}
