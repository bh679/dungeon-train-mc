package games.brennan.dungeontrain.track;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A stairs platform's mob spawns once per cell, however many times the cell is stamped: the
 * down-stairs repair re-stamps cells, and the mobs are persistent.
 */
final class StairsPlatformMobsTest {

    private static final long POS = BlockPos.asLong(100, 70, -12);
    private static final long OTHER = BlockPos.asLong(101, 70, -12);

    private static StairsPlatformMobs.Entry entry(boolean asAuthored) {
        return new StairsPlatformMobs.Entry("longerplatform", 10, 3, 2, 28, 5, 6, 96, 2, 1234L, asAuthored);
    }

    @Test
    @DisplayName("a re-stamped cell is queued once")
    void requeueIsIgnored() {
        StairsPlatformMobs data = new StairsPlatformMobs();
        assertTrue(data.offer(POS, entry(false)));
        assertFalse(data.offer(POS, entry(false)));
        assertEquals(1, data.queuedCount());
    }

    @Test
    @DisplayName("a spawned cell is never queued again by a later stamp")
    void spawnedCellIsNotRequeued() {
        StairsPlatformMobs data = new StairsPlatformMobs();
        data.offer(POS, entry(false));
        data.offer(OTHER, entry(false));
        List<Map.Entry<Long, StairsPlatformMobs.Entry>> taken = data.takeReady(p -> p == POS);
        assertEquals(1, taken.size());
        assertEquals(POS, taken.get(0).getKey());
        assertTrue(data.hasSpawned(POS));
        assertEquals(1, data.queuedCount(), "the cell that is not live yet stays queued");
        assertFalse(data.offer(POS, entry(false)));
    }

    @Test
    @DisplayName("a Track Test re-run spawns its cells again")
    void testSceneRespawns() {
        StairsPlatformMobs data = new StairsPlatformMobs();
        data.offer(POS, entry(true));
        data.takeReady(p -> true);
        assertTrue(data.offer(POS, entry(true)));
    }

    @Test
    @DisplayName("queue and spawned set survive a save/load")
    void saveLoadRoundTrip() {
        StairsPlatformMobs data = new StairsPlatformMobs();
        data.offer(POS, entry(false));
        data.offer(OTHER, entry(true));
        data.takeReady(p -> p == OTHER);
        CompoundTag tag = data.save(new CompoundTag(), null);

        StairsPlatformMobs loaded = StairsPlatformMobs.load(tag);
        assertEquals(1, loaded.queuedCount());
        assertTrue(loaded.hasSpawned(OTHER));
        assertFalse(loaded.offer(POS, entry(false)), "the queued cell came back");
        List<Map.Entry<Long, StairsPlatformMobs.Entry>> taken = loaded.takeReady(p -> true);
        assertEquals(entry(false), taken.get(0).getValue());
    }
}
