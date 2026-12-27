package games.brennan.dungeontrain.trainperks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimedPotAppleStateTest {

    private static final ResourceKey<Level> DIM =
        ResourceKey.create(Registries.DIMENSION, ResourceLocation.withDefaultNamespace("overworld"));

    private static FirstAppleState.Spot spot(int i) {
        return new FirstAppleState.Spot(DIM, new BlockPos(i, 64, 0));
    }

    @Test
    void lookedAtPotsAreCappedOldestFirst() {
        TimedPotAppleState state = TimedPotAppleState.load(new CompoundTag());
        UUID p = UUID.randomUUID();
        int total = TimedPotAppleState.SEEN_KEEP + 44;
        for (int i = 0; i < total; i++) state.markSeen(p, spot(i));
        var seen = state.entry(p).seen;
        assertEquals(TimedPotAppleState.SEEN_KEEP, seen.size());
        assertFalse(seen.contains(spot(0)), "the oldest went");
        assertTrue(seen.contains(spot(total - 1)), "the newest stays");
    }

    @Test
    void anOverfullSaveIsTrimmedOnLoad() {
        TimedPotAppleState state = TimedPotAppleState.load(new CompoundTag());
        UUID p = UUID.randomUUID();
        for (int i = 0; i < TimedPotAppleState.SEEN_KEEP + 10; i++) state.entry(p).seen.add(spot(i));
        CompoundTag saved = state.save(new CompoundTag(), null);
        TimedPotAppleState back = TimedPotAppleState.load(saved);
        assertEquals(TimedPotAppleState.SEEN_KEEP, back.entry(p).seen.size());
        assertTrue(back.entry(p).seen.contains(spot(TimedPotAppleState.SEEN_KEEP + 9)));
    }

    private static TimedPotAppleState ridden(UUID p, long ticks, int owed, int given) {
        TimedPotAppleState state = TimedPotAppleState.load(new CompoundTag());
        TimedPotAppleState.Entry e = state.entry(p);
        e.ticks = ticks;
        e.owed = owed;
        e.given = given;
        return state;
    }

    @Test
    void aNapTakesTheClockAndApplesOwedToTheNextWorld() {
        UUID p = UUID.randomUUID();
        TimedPotAppleState old = ridden(p, 22_800, 2, 3);
        old.markSeen(p, spot(1));
        TimedPotAppleState woken = TimedPotAppleState.load(new CompoundTag());
        woken.restore(p, old.exportFor(p));
        assertEquals(22_800, woken.entry(p).ticks);
        assertEquals(2, woken.entry(p).owed);
        assertEquals(3, woken.entry(p).given);
        assertTrue(woken.entry(p).seen.isEmpty(), "pots looked at in the old world stay there");
        assertTrue(woken.isDirty(), "or the woken world would never save it");
        // and it is still there after the woken world saves and loads
        TimedPotAppleState back = TimedPotAppleState.load(woken.save(new CompoundTag(), null));
        assertEquals(old.exportFor(p), back.exportFor(p));
    }

    @Test
    void theCarryReadsTheSavedFileTheSameWay() {
        UUID p = UUID.randomUUID();
        TimedPotAppleState old = ridden(p, 19 * 60 * 20, 1, 0);
        old.markSeen(p, spot(4));
        CompoundTag fromDisk = TimedPotAppleCarry.export(old.save(new CompoundTag(), null), p);
        assertEquals(old.exportFor(p), fromDisk);
        assertEquals(19 * 60 * 20, fromDisk.getLong("Ticks"));
        assertEquals(3, fromDisk.size(), "time, owed and given: no looked-at pots");
    }

    @Test
    void otherPlayersAndThisWorldsPotsAreLeftAlone() {
        UUID owner = UUID.randomUUID();
        UUID guest = UUID.randomUUID();
        TimedPotAppleState old = ridden(owner, 500, 1, 1);
        old.entry(guest).ticks = 900;
        TimedPotAppleState woken = ridden(guest, 40, 0, 0);
        woken.markSeen(owner, spot(7));
        woken.restore(owner, old.exportFor(owner));
        assertEquals(40, woken.entry(guest).ticks, "the guest's own clock here, not the old world's");
        assertTrue(woken.entry(owner).seen.contains(spot(7)));
        assertTrue(TimedPotAppleCarry.export(old.save(new CompoundTag(), null), UUID.randomUUID()).isEmpty());
    }

    @Test
    void nothingCarriedChangesNothing() {
        UUID p = UUID.randomUUID();
        assertTrue(TimedPotAppleState.load(new CompoundTag()).exportFor(p).isEmpty(), "never rode");
        assertTrue(ridden(p, 0, 0, 0).exportFor(p).isEmpty());
        TimedPotAppleState woken = ridden(p, 60, 1, 0);
        woken.restore(p, new CompoundTag()); // a nap saved before this was carried
        assertEquals(60, woken.entry(p).ticks);
        assertEquals(1, woken.entry(p).owed);
        assertFalse(woken.isDirty());
    }

    @Test
    void aCarriedValueOutOfRangeIsClamped() {
        UUID p = UUID.randomUUID();
        CompoundTag odd = new CompoundTag();
        odd.putLong("Ticks", -5);
        odd.putInt("Owed", 99);
        odd.putInt("Given", -1);
        TimedPotAppleState woken = TimedPotAppleState.load(new CompoundTag());
        woken.restore(p, odd);
        assertEquals(0, woken.entry(p).ticks);
        assertEquals(TimedPotApple.MAX_OWED, woken.entry(p).owed);
        assertEquals(0, woken.entry(p).given);
    }
}
