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
}
