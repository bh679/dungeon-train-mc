package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.player.DungeonChestStore;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Everything a crash in the tribute room could pull apart, as it stood at one moment: what the player
 * carries, their Ender Chest, their Dungeon Chest, their Tribute Chest and the room. Each of those reaches disk on its own
 * schedule, so after a crash they can disagree, and an item is lost or doubled. Putting all four back
 * from one record cannot do either.
 *
 * <p>Immutable. The room is stored as what differs from the saved room ({@link TributeRoomDelta}), or
 * whole when it was never saved. {@link #chestBefore} is what the Ender Chest file held before this
 * record: a crash between the two writes leaves it there, and any other contents mean the chest was used
 * somewhere else since ({@link #knowsChest}).</p>
 */
public record TributeVisitRecord(CompoundTag tag) {

    static final int VERSION = 1;

    /** What tells two records of the same state apart, and so does not make a new one worth writing. */
    private static final List<String> NOT_CONTENT = List.of("id", "chestBefore", "target", "dungeonBefore");

    /** Where and how the visit began, for a visit stood again in the same world. */
    public record Visit(String world, String levelId, String deathDim, double x, double y, double z, int gameMode) {}

    public static TributeVisitRecord of(UUID player, String key, String slot, Visit visit, CompoundTag carried,
                                        ListTag kit, ListTag chest, ListTag chestBefore, ListTag tributeChest,
                                        CompoundTag room) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("v", VERSION);
        tag.putString("id", UUID.randomUUID().toString());
        tag.putUUID("player", player);
        tag.putString("key", key);
        tag.putString("slot", slot);
        CompoundTag at = new CompoundTag();
        at.putString("world", visit.world());
        at.putString("level", visit.levelId());
        at.putString("dim", visit.deathDim());
        at.putDouble("x", visit.x());
        at.putDouble("y", visit.y());
        at.putDouble("z", visit.z());
        at.putInt("mode", visit.gameMode());
        tag.put("visit", at);
        tag.put("carried", carried.copy());
        tag.put("kit", kit.copy());
        tag.put("chest", chest.copy());
        tag.put("chestBefore", chestBefore.copy());
        tag.put("tribute", tributeChest.copy());
        tag.put("room", room.copy());
        return new TributeVisitRecord(tag);
    }

    /**
     * A record of {@code room} ({@link TributeVisitRoom}) and nothing else: the visit ended as it should, but its
     * room did not reach disk. No items are in it, so putting it back can double nothing.
     */
    public static TributeVisitRecord roomOnly(UUID player, String key, CompoundTag room) {
        TributeVisitRecord record = of(player, key, "", new Visit("", "", "", 0, 0, 0, 0), new CompoundTag(),
            new ListTag(), new ListTag(), new ListTag(), new ListTag(), room);
        record.tag.putBoolean("roomOnly", true);
        return record;
    }

    /** Whether only {@link #room} is to be put back ({@link #roomOnly(UUID, String, CompoundTag)}). */
    public boolean roomOnly() {
        return tag.getBoolean("roomOnly");
    }

    /**
     * This record with the player's Dungeon Chest on {@code profile}: {@code now}, and {@code before}, what its
     * file held as the record was made.
     */
    public TributeVisitRecord withDungeonChest(String profile, CompoundTag now, CompoundTag before) {
        CompoundTag next = tag.copy();
        next.putString("dungeonProfile", profile);
        next.put("dungeon", now.copy());
        next.put("dungeonBefore", before.copy());
        return new TributeVisitRecord(next);
    }

    /**
     * This record, with {@code tributeChest} as the player's Tribute Chest, or null when its file could not be
     * read: then the record does not know the chest, and putting the record back must not write it.
     */
    public TributeVisitRecord withTributeChest(@Nullable ListTag tributeChest) {
        CompoundTag next = tag.copy();
        next.put("tribute", tributeChest != null ? tributeChest.copy() : new ListTag());
        if (tributeChest != null) next.remove("tributeUnknown");
        else next.putBoolean("tributeUnknown", true);
        return new TributeVisitRecord(next);
    }

    /** Whether the Tribute Chest's file could not be read as the record was made. False for older records. */
    public boolean tributeUnknown() {
        return tag.getBoolean("tributeUnknown");
    }

    /** This record, noting whether the player loses what they carry when they leave ({@code LoseAllOnDeath}). */
    public TributeVisitRecord withLoseAll(boolean loseAll) {
        CompoundTag next = tag.copy();
        next.putBoolean("loseAll", loseAll);
        return new TributeVisitRecord(next);
    }

    /** False too for a record from before this was noted. */
    public boolean loseAll() {
        return tag.getBoolean("loseAll");
    }

    /** The Dungeon Chest profile the record holds, or empty for a record from before it held one. */
    public String dungeonProfile() {
        return tag.getString("dungeonProfile");
    }

    public CompoundTag dungeonChest() {
        return tag.getCompound("dungeon").copy();
    }

    /**
     * Whether {@code onDisk} is a state this visit left the Dungeon Chest's file in: what it held, what it was
     * about to hold, or what the two share ({@code DungeonChestStore.flushRemovals}).
     */
    public boolean knowsDungeonChest(CompoundTag onDisk, HolderLookup.Provider registries) {
        if (dungeonProfile().isEmpty()) return false;
        CompoundTag before = tag.getCompound("dungeonBefore");
        return onDisk.equals(tag.getCompound("dungeon")) || onDisk.equals(before)
            || onDisk.equals(DungeonChestStore.common(before, tag.getCompound("dungeon"), registries));
    }

    /** Null for a tag that is not a record this build reads. */
    @Nullable
    public static TributeVisitRecord decode(CompoundTag tag) {
        if (tag.getInt("v") != VERSION || !tag.hasUUID("player") || tag.getString("id").isEmpty()) return null;
        for (String part : List.of("visit", "carried", "room")) {
            if (!tag.contains(part, Tag.TAG_COMPOUND)) return null;
        }
        for (String part : List.of("kit", "chest", "chestBefore", "tribute")) {
            if (!tag.contains(part, Tag.TAG_LIST)) return null;
        }
        return new TributeVisitRecord(tag);
    }

    public String id() {
        return tag.getString("id");
    }

    public UUID player() {
        return tag.getUUID("player");
    }

    /** The tribute room key ({@link TributeRoomKeys}) the visit was under. */
    public String key() {
        return tag.getString("key");
    }

    /** The Ender Chest slot the live chest stood for. */
    public String slot() {
        return tag.getString("slot");
    }

    public Visit visit() {
        CompoundTag at = tag.getCompound("visit");
        return new Visit(at.getString("world"), at.getString("level"), at.getString("dim"),
            at.getDouble("x"), at.getDouble("y"), at.getDouble("z"), at.getInt("mode"));
    }

    public CompoundTag carried() {
        return tag.getCompound("carried").copy();
    }

    /** The copies of their drops the room handed them: never theirs to keep past the visit. */
    public ListTag kit() {
        return tag.getList("kit", Tag.TAG_COMPOUND).copy();
    }

    public ListTag chest() {
        return tag.getList("chest", Tag.TAG_COMPOUND).copy();
    }

    /** Empty too when the chest is not known ({@link #tributeUnknown}): ask that first. */
    public ListTag tributeChest() {
        return tag.getList("tribute", Tag.TAG_COMPOUND).copy();
    }

    /** See {@link TributeVisitRoom}. */
    public CompoundTag room() {
        return tag.getCompound("room").copy();
    }

    /** This record, noting the Ender Chest a restore is about to write, so one cut short can be told and finished. */
    public TributeVisitRecord withTarget(ListTag target) {
        CompoundTag next = tag.copy();
        next.put("target", target.copy());
        return new TributeVisitRecord(next);
    }

    /** Whether {@code onDisk} is a state this visit left the Ender Chest file in, so it may be written over. */
    public boolean knowsChest(ListTag onDisk) {
        return onDisk.equals(tag.getList("chest", Tag.TAG_COMPOUND))
            || onDisk.equals(tag.getList("chestBefore", Tag.TAG_COMPOUND))
            || tag.contains("target", Tag.TAG_LIST) && onDisk.equals(tag.getList("target", Tag.TAG_COMPOUND));
    }

    /** Whether {@code other} is of this very visit, as one stood again after a crash is: same world, same death. */
    boolean sameVisit(TributeVisitRecord other) {
        if (roomOnly() || other.roomOnly()) return false;
        Visit mine = visit();
        Visit theirs = other.visit();
        return mine.world().equals(theirs.world())
            && mine.x() == theirs.x() && mine.y() == theirs.y() && mine.z() == theirs.z();
    }

    /** This record, noting that it was moved out of a later visit's way ({@link TributeVisitRecordStore#makeWay}). */
    TributeVisitRecord withWaited(boolean waited) {
        CompoundTag next = tag.copy();
        if (waited) next.putBoolean("waited", true);
        else next.remove("waited");
        return new TributeVisitRecord(next);
    }

    /** Whether a later visit was recorded under this record's key since: the Tribute Chest may have moved on. */
    boolean waited() {
        return tag.getBoolean("waited");
    }

    /** Whether {@code other} holds exactly the same state, so writing it again would save nothing. */
    public boolean sameState(@Nullable TributeVisitRecord other) {
        return other != null && content(tag).equals(content(other.tag));
    }

    private static CompoundTag content(CompoundTag tag) {
        CompoundTag out = tag.copy();
        NOT_CONTENT.forEach(out::remove);
        return out;
    }
}
