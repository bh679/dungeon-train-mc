package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.Tag;

import java.util.List;
import java.util.Optional;

/**
 * The room half of a {@link TributeVisitRecord}: the room's own fields, the revision it builds on, and its
 * blocks as a delta on that revision, or whole when there is no saved room to build on. Pure.
 */
final class TributeVisitRoom {

    private static final String BASE = "base";
    private static final String BLOB = "blob";
    private static final String DELTA = "delta";
    /** How long, high and wide the room is. Missing from older records. */
    private static final String BOX = "box";

    /** Counted up by the blocks themselves (the TV's clip position, a hopper's wait): nobody changed anything. */
    private static final List<String> TIMERS = List.of("VideoPlaybackTicks", "TransferCooldown");

    private TributeVisitRoom() {}

    /** @param base the room as loaded for the visit; @param now what its next save would be */
    static CompoundTag encode(TributeRoomBlob base, TributeRoomBlob now) {
        CompoundTag blob = now.encode();
        // When it was captured is not a change to the room.
        blob.putLong(TributeRoomBlob.TAG_SAVED_AT, 0L);
        CompoundTag still = withoutTimers(now.snapshot());
        CompoundTag out = new CompoundTag();
        if (base.isDefault()) {
            blob.put(TributeRoomBlob.TAG_SNAPSHOT, still);
        } else {
            out.put(DELTA, TributeRoomDelta.between(withoutTimers(base.snapshot()), still));
            blob.put(TributeRoomBlob.TAG_SNAPSHOT, new CompoundTag());
        }
        out.putInt(BASE, base.revision());
        out.put(BLOB, blob);
        out.put(BOX, box(now.snapshot()));
        return out;
    }

    private static IntArrayTag box(CompoundTag snapshot) {
        return new IntArrayTag(new int[]{snapshot.getInt("l"), snapshot.getInt("h"), snapshot.getInt("w")});
    }

    /** Whether {@code room} holds the whole room, there being no saved one to build on, and not a delta. */
    static boolean isWhole(CompoundTag room) {
        return !room.contains(DELTA, Tag.TAG_COMPOUND);
    }

    /** Whether {@code saved} is the size of the recorded {@code room}. An older record of a delta does not say, and counts as it. */
    static boolean sameBox(CompoundTag room, TributeRoomBlob saved) {
        Tag box = room.contains(BOX, Tag.TAG_INT_ARRAY) ? room.get(BOX)
            : isWhole(room) ? box(room.getCompound(BLOB).getCompound(TributeRoomBlob.TAG_SNAPSHOT)) : null;
        return box == null || box.equals(box(saved.snapshot()));
    }

    /**
     * The key a visit's room is saved under: the one it was loaded under, so a run that turns Free Play
     * (or a difficulty changed) mid-visit never lands this room on another key's file, which the visit
     * never read. {@code fallback} only when the loaded room names no key.
     */
    static String keyOf(TributeRoomBlob base, java.util.function.Supplier<String> fallback) {
        return TributeRoomKeys.isKey(base.difficulty()) ? base.difficulty() : fallback.get();
    }

    /** The key a recorded {@code room} saves under ({@link #keyOf}); {@code fallback} for a record that names none. */
    static String key(CompoundTag room, String fallback) {
        String key = room.getCompound(BLOB).getString(TributeRoomBlob.TAG_DIFFICULTY);
        return TributeRoomKeys.isKey(key) ? key : fallback;
    }

    private static CompoundTag withoutTimers(CompoundTag snapshot) {
        CompoundTag out = snapshot.copy();
        for (Tag cell : out.getList("cells", Tag.TAG_COMPOUND)) {
            // The live tag, not getCompound: that hands back a throwaway one when there is no block entity.
            if (((CompoundTag) cell).get("b") instanceof CompoundTag blockEntity) TIMERS.forEach(blockEntity::remove);
        }
        return out;
    }

    /**
     * Whether {@code saved} holds what the visit changed: its own save landed after all. A later save alone does
     * not say so, since something that never knew of the visit may have made it. When {@link #restored} is empty
     * and this is false, the room the record builds on is gone, and the record is all there is of the visit.
     */
    static boolean landed(CompoundTag room, Optional<TributeRoomBlob> saved) {
        return movedOn(room, saved) && TributeRoomDelta.holds(withoutTimers(saved.orElseThrow().snapshot()), changes(room));
    }

    /** Whether the room was saved again after the one {@code room} builds on. */
    static boolean movedOn(CompoundTag room, Optional<TributeRoomBlob> saved) {
        return saved.map(TributeRoomBlob::revision).orElse(0) > room.getInt(BASE);
    }

    /** What the visit changed: a room recorded whole sets every block it has. */
    private static CompoundTag changes(CompoundTag room) {
        return isWhole(room) ? TributeRoomDelta.setting(room.getCompound(BLOB).getCompound(TributeRoomBlob.TAG_SNAPSHOT))
            : room.getCompound(DELTA);
    }

    /**
     * The room to save, given the one {@code saved} now; empty when there is nothing to do: that one holds what
     * the visit changed ({@link #landed}), or the base it builds on is gone. On a room saved since without it
     * ({@link #movedOn}), what the visit changed is laid over that one: whoever saves it keeps that one first.
     */
    static Optional<TributeRoomBlob> restored(CompoundTag room, Optional<TributeRoomBlob> saved, long nowMs) {
        if (movedOn(room, saved)) {
            return landed(room, saved) ? Optional.empty() : laidOver(room, saved.orElseThrow(), nowMs);
        }
        int base = room.getInt(BASE);
        if (saved.map(TributeRoomBlob::revision).orElse(0) != base) return Optional.empty();
        CompoundTag blob = room.getCompound(BLOB).copy();
        if (room.contains(DELTA, Tag.TAG_COMPOUND)) {
            if (saved.isEmpty()) return Optional.empty();
            blob.put(TributeRoomBlob.TAG_SNAPSHOT, TributeRoomDelta.apply(saved.get().snapshot(), room.getCompound(DELTA)));
        }
        blob.putLong(TributeRoomBlob.TAG_SAVED_AT, nowMs);
        return Optional.ofNullable(TributeRoomBlob.decode(blob));
    }

    /** What the visit changed, laid over {@code newer}, with the later of the two last-death recaps. */
    private static Optional<TributeRoomBlob> laidOver(CompoundTag room, TributeRoomBlob newer, long nowMs) {
        TributeRoomBlob visit = TributeRoomBlob.decode(room.getCompound(BLOB));
        if (visit == null) return Optional.empty();
        TributeRoomBlob recap = visit.hasReport() && (!newer.hasReport() || visit.reportAtMs() >= newer.reportAtMs()) ? visit : newer;
        return Optional.of(new TributeRoomBlob(newer.owner(), newer.ownerName(), TributeRoomDelta.apply(newer.snapshot(), changes(room)),
            newer.revision() + 1, nowMs, key(room, newer.difficulty()), recap.report(), recap.reportMessage(), recap.reportAtMs()));
    }
}
