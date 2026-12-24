package games.brennan.dungeontrain.trainperks;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.UUID;

/**
 * One player's share of {@link TimedPotAppleState} that belongs to their life and not to the world: the
 * train time towards the next apple, the apples owed and how many were given. A nap, which moves the life
 * to a new world, brings it along. The pots they have looked at stay behind: those are places in the old
 * world, and the new one puts different carriages in the same places.
 *
 * <p>Works on the tag {@link TimedPotAppleState} saves, with no Minecraft world, so the running game and a
 * crashed save read from disk ({@code nap.CrashNapBuilder}) share it. Inputs are never changed.</p>
 */
public final class TimedPotAppleCarry {

    private TimedPotAppleCarry() {}

    /** {@code player}'s progress in {@code saved}; empty when they have none. */
    public static CompoundTag export(CompoundTag saved, UUID player) {
        if (saved == null) return new CompoundTag();
        ListTag list = saved.getList(TimedPotAppleState.TAG_PLAYERS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag p = list.getCompound(i);
            if (p.hasUUID(TimedPotAppleState.TAG_ID) && p.getUUID(TimedPotAppleState.TAG_ID).equals(player)) {
                return of(ticks(p), owed(p), given(p));
            }
        }
        return new CompoundTag();
    }

    /** The carried form of this progress; empty when there is nothing to carry. */
    static CompoundTag of(long ticks, int owed, int given) {
        CompoundTag out = new CompoundTag();
        if (ticks <= 0 && owed <= 0 && given <= 0) return out;
        out.putLong(TimedPotAppleState.TAG_TICKS, Math.max(0, ticks));
        out.putInt(TimedPotAppleState.TAG_OWED, Math.max(0, Math.min(TimedPotApple.MAX_OWED, owed)));
        out.putInt(TimedPotAppleState.TAG_GIVEN, Math.max(0, given));
        return out;
    }

    static long ticks(CompoundTag tag) {
        return Math.max(0, tag.getLong(TimedPotAppleState.TAG_TICKS));
    }

    static int owed(CompoundTag tag) {
        return Math.max(0, Math.min(TimedPotApple.MAX_OWED, tag.getInt(TimedPotAppleState.TAG_OWED)));
    }

    static int given(CompoundTag tag) {
        return Math.max(0, tag.getInt(TimedPotAppleState.TAG_GIVEN));
    }
}
