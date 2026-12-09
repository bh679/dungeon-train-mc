package games.brennan.dungeontrain.perks.effects.warlock;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetPlayerMobsListTest {

    private static CompoundTag snap(int n) {
        CompoundTag t = new CompoundTag();
        t.putInt("n", n);
        return t;
    }

    @Test
    void snapshotOnlyWhenNewOrDue() {
        List<MetPlayerMobs.Met> list = new ArrayList<>();
        UUID id = UUID.randomUUID();
        AtomicInteger taken = new AtomicInteger();
        MetPlayerMobs.upsert(list, id, "Ann", () -> snap(taken.incrementAndGet()), 1000, false);
        MetPlayerMobs.upsert(list, id, "Ann", () -> snap(taken.incrementAndGet()), 1040, false);
        assertEquals(1, taken.get(), "40 ticks later the snapshot is not due");
        MetPlayerMobs.upsert(list, id, "Ann", () -> snap(taken.incrementAndGet()), 1000 + MetPlayerMobs.SNAPSHOT_EVERY, false);
        assertEquals(2, taken.get());
        assertEquals(1, list.size());
    }

    @Test
    void newestFirstAndCapped() {
        List<MetPlayerMobs.Met> list = new ArrayList<>();
        UUID first = UUID.randomUUID();
        MetPlayerMobs.upsert(list, first, "First", () -> snap(0), 0, false);
        for (int i = 0; i < MetPlayerMobs.KEEP + 5; i++) {
            MetPlayerMobs.upsert(list, UUID.randomUUID(), "M" + i, () -> snap(1), i, false);
        }
        assertEquals(MetPlayerMobs.KEEP, list.size());
        assertTrue(list.stream().noneMatch(m -> m.id().equals(first)), "the oldest fell off");
        assertEquals("M" + (MetPlayerMobs.KEEP + 4), list.get(0).name());
    }

    @Test
    void resnapKeepsPlaceAndTakesTheNewSnapshot() {
        List<MetPlayerMobs.Met> list = new ArrayList<>();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        MetPlayerMobs.upsert(list, a, "A", () -> snap(1), 0, false);
        MetPlayerMobs.upsert(list, b, "B", () -> snap(1), 0, false);
        assertTrue(MetPlayerMobs.resnap(list, a, id -> id, snap(9), 50));
        assertEquals(b, list.get(0).id(), "order unchanged");
        assertEquals(9, list.get(1).snapshot().getInt("n"));
        assertEquals(50, list.get(1).snapAt());
        assertFalse(MetPlayerMobs.resnap(list, UUID.randomUUID(), id -> id, snap(9), 50));
    }

    @Test
    void resnapFindsAnEntryThroughItsRebuiltId() {
        List<MetPlayerMobs.Met> list = new ArrayList<>();
        UUID listed = UUID.randomUUID();
        UUID livesAs = UUID.randomUUID();
        MetPlayerMobs.upsert(list, listed, "A", () -> snap(1), 0, false);
        assertTrue(MetPlayerMobs.resnap(list, livesAs, id -> id.equals(listed) ? livesAs : id, snap(7), 10));
        assertEquals(7, list.get(0).snapshot().getInt("n"));
    }
}
