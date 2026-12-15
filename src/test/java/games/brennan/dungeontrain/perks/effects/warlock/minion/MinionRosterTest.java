package games.brennan.dungeontrain.perks.effects.warlock.minion;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinionRosterTest {

    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2), C = new UUID(0, 3), D = new UUID(0, 4);

    private static CompoundTag mob(String name) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        return tag;
    }

    private static MinionRoster abc() {
        return new MinionRoster(List.of()).with(A, mob("a")).with(B, mob("b")).with(C, mob("c"));
    }

    private static List<UUID> ids(MinionRoster r) {
        return r.entries().stream().map(MinionRoster.Entry::id).toList();
    }

    @Test
    void theOldestGoFirstPastTheLimit() {
        assertEquals(List.of(A), abc().over(2).stream().map(MinionRoster.Entry::id).toList());
        assertEquals(List.of(B, C), ids(abc().keeping(2)));
        assertEquals(List.of(B, C, D), ids(abc().with(D, mob("d")).keeping(3)));
    }

    @Test
    void underTheLimitNothingGoesAndAtZeroAllDo() {
        assertTrue(abc().over(3).isEmpty());
        assertTrue(abc().over(100).isEmpty());
        assertEquals(abc(), abc().keeping(3));
        assertEquals(3, abc().over(0).size());
        assertTrue(abc().keeping(-1).isEmpty());
    }

    @Test
    void savedAndReadBackTheSame() {
        CompoundTag data = new CompoundTag();
        data.putInt("other", 7);
        abc().write(data);
        assertEquals(abc(), MinionRoster.read(data));
        new MinionRoster(List.of()).write(data);
        assertFalse(data.contains(MinionRoster.KEY));
        assertEquals(7, data.getInt("other"));
        assertTrue(MinionRoster.read(data).isEmpty());
    }

    @Test
    void aRebuiltMinionKeepsItsAgeAndItsOldCopyIsNoLongerListed() {
        MinionRoster rebuilt = abc().replacing(A, D, mob("a"));
        assertEquals(List.of(D, B, C), ids(rebuilt));
        assertFalse(rebuilt.has(A));
        assertTrue(rebuilt.has(D));
        assertEquals(List.of(D), rebuilt.over(2).stream().map(MinionRoster.Entry::id).toList());
    }

    @Test
    void changingOneLeavesTheOriginalAlone() {
        MinionRoster before = abc();
        before.without(B);
        before.with(D, mob("d"));
        assertEquals(List.of(A, B, C), ids(before));
        assertEquals(List.of(A, C), ids(before.without(B)));
        assertEquals(before, before.without(D));
    }
}
