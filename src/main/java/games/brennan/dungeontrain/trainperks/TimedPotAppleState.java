package games.brennan.dungeontrain.trainperks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The world's side of {@link TimedPotApple}, kept in the overworld's data storage so it lasts one life and
 * survives a relog: per player, the train time towards the next apple, the apples owed, how many were given,
 * and the last {@link #SEEN_KEEP} pots they have looked at (older ones are far behind on the line by
 * then). A nap takes the time, the apples owed and the count to the world it wakes in
 * ({@link TimedPotAppleCarry}). Server thread only.
 */
public final class TimedPotAppleState extends SavedData {

    public static final String NAME = "dungeontrain_timed_pot_apple";
    static final String TAG_PLAYERS = "Players";
    static final String TAG_ID = "Id";
    static final String TAG_TICKS = "Ticks";
    static final String TAG_OWED = "Owed";
    static final String TAG_GIVEN = "Given";
    private static final String TAG_SEEN = "Seen";
    private static final String TAG_DIM = "Dim";
    private static final String TAG_POS = "Pos";
    /** Most looked-at pots kept per player; the oldest goes first. */
    static final int SEEN_KEEP = 256;

    /** One player's progress. */
    static final class Entry {
        long ticks;
        int owed;
        int given;
        final Set<FirstAppleState.Spot> seen = new LinkedHashSet<>();
    }

    private final Map<UUID, Entry> players = new HashMap<>();

    private TimedPotAppleState() {}

    public static TimedPotAppleState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(TimedPotAppleState::new, (tag, registries) -> load(tag)), NAME);
    }

    Entry entry(UUID player) {
        return players.computeIfAbsent(player, id -> new Entry());
    }

    /** Store {@code progress} for {@code player}; true when it owes one more apple than before. */
    boolean setProgress(UUID player, TimedPotApple.Progress progress) {
        Entry e = entry(player);
        boolean more = progress.owed() > e.owed;
        e.ticks = progress.ticks();
        e.owed = progress.owed();
        setDirty();
        return more;
    }

    void markSeen(UUID player, FirstAppleState.Spot spot) {
        Entry e = entry(player);
        if (!e.seen.add(spot)) return;
        trim(e.seen);
        setDirty();
    }

    /** Drops the oldest looked-at pots past {@link #SEEN_KEEP}. */
    static void trim(Set<FirstAppleState.Spot> seen) {
        var it = seen.iterator();
        for (int extra = seen.size() - SEEN_KEEP; extra > 0 && it.hasNext(); extra--) {
            it.next();
            it.remove();
        }
    }

    void delivered(UUID player) {
        Entry e = entry(player);
        e.owed = Math.max(0, e.owed - 1);
        e.given++;
        setDirty();
    }

    /** {@code player}'s clock and apples owed, for a nap to carry ({@link TimedPotAppleCarry}); empty when none. */
    public CompoundTag exportFor(UUID player) {
        Entry e = players.get(player);
        return e == null ? new CompoundTag() : TimedPotAppleCarry.of(e.ticks, e.owed, e.given);
    }

    /**
     * Puts a nap's {@link #exportFor} back as {@code owner}'s progress in this world. The pots they have
     * looked at here are kept; an empty {@code carried} changes nothing.
     */
    public void restore(UUID owner, CompoundTag carried) {
        if (carried == null || carried.isEmpty()) return;
        Entry e = entry(owner);
        e.ticks = TimedPotAppleCarry.ticks(carried);
        e.owed = TimedPotAppleCarry.owed(carried);
        e.given = TimedPotAppleCarry.given(carried);
        setDirty();
    }

    static TimedPotAppleState load(CompoundTag tag) {
        TimedPotAppleState data = new TimedPotAppleState();
        ListTag list = tag.getList(TAG_PLAYERS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag p = list.getCompound(i);
            if (!p.hasUUID(TAG_ID)) continue;
            Entry e = data.entry(p.getUUID(TAG_ID));
            e.ticks = TimedPotAppleCarry.ticks(p);
            e.owed = TimedPotAppleCarry.owed(p);
            e.given = TimedPotAppleCarry.given(p);
            ListTag seen = p.getList(TAG_SEEN, Tag.TAG_COMPOUND);
            for (int j = 0; j < seen.size(); j++) {
                CompoundTag s = seen.getCompound(j);
                ResourceLocation dim = ResourceLocation.tryParse(s.getString(TAG_DIM));
                if (dim == null || !s.contains(TAG_POS, Tag.TAG_LONG)) continue;
                e.seen.add(new FirstAppleState.Spot(ResourceKey.create(Registries.DIMENSION, dim), BlockPos.of(s.getLong(TAG_POS))));
            }
            trim(e.seen);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Entry> me : players.entrySet()) {
            Entry e = me.getValue();
            CompoundTag p = new CompoundTag();
            p.putUUID(TAG_ID, me.getKey());
            p.putLong(TAG_TICKS, e.ticks);
            p.putInt(TAG_OWED, e.owed);
            p.putInt(TAG_GIVEN, e.given);
            ListTag seen = new ListTag();
            for (FirstAppleState.Spot spot : e.seen) {
                CompoundTag s = new CompoundTag();
                s.putString(TAG_DIM, spot.dim().location().toString());
                s.putLong(TAG_POS, spot.pos().asLong());
                seen.add(s);
            }
            p.put(TAG_SEEN, seen);
            list.add(p);
        }
        tag.put(TAG_PLAYERS, list);
        return tag;
    }
}
