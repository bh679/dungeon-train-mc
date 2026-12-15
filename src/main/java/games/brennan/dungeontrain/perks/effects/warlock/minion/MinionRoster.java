package games.brennan.dungeontrain.perks.effects.warlock.minion;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A player's minions, oldest first. This list, not the world, says which minions are real: a marked mob
 * that is not on it is a stale copy and is removed. Each entry keeps the mob as it was last seen, so a
 * minion that is unloaded, left behind or logged out with its owner can be brought back.
 *
 * <p>Immutable. Stored as a top-level key of the player's persistent data, so it ends with the life.</p>
 */
record MinionRoster(List<Entry> entries) {

    static final String KEY = "dungeontrain:minions";
    private static final String ID = "id", MOB = "mob";

    /** One minion: its current entity id and its last saved state. */
    record Entry(UUID id, CompoundTag mob) {}

    MinionRoster {
        entries = List.copyOf(entries);
    }

    static MinionRoster of(ServerPlayer player) {
        return read(player.getPersistentData());
    }

    void store(ServerPlayer player) {
        write(player.getPersistentData());
    }

    static MinionRoster read(CompoundTag data) {
        ListTag list = data.getList(KEY, Tag.TAG_COMPOUND);
        List<Entry> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            if (entry.hasUUID(ID)) out.add(new Entry(entry.getUUID(ID), entry.getCompound(MOB)));
        }
        return new MinionRoster(out);
    }

    void write(CompoundTag data) {
        if (entries.isEmpty()) {
            data.remove(KEY);
            return;
        }
        ListTag list = new ListTag();
        for (Entry e : entries) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID(ID, e.id());
            entry.put(MOB, e.mob());
            list.add(entry);
        }
        data.put(KEY, list);
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    boolean has(UUID id) {
        return entries.stream().anyMatch(e -> e.id().equals(id));
    }

    /** With a new minion as the youngest. */
    MinionRoster with(UUID id, CompoundTag mob) {
        List<Entry> next = new ArrayList<>(entries);
        next.add(new Entry(id, mob));
        return new MinionRoster(next);
    }

    /** With {@code id}'s entry swapped in place (its age kept); unchanged when it isn't listed. */
    MinionRoster replacing(UUID id, UUID newId, CompoundTag mob) {
        return new MinionRoster(entries.stream()
            .map(e -> e.id().equals(id) ? new Entry(newId, mob) : e).toList());
    }

    MinionRoster without(UUID id) {
        return new MinionRoster(entries.stream().filter(e -> !e.id().equals(id)).toList());
    }

    /** The oldest entries past {@code limit}: the ones that have to go. */
    List<Entry> over(int limit) {
        return entries.subList(0, Math.max(0, entries.size() - Math.max(0, limit)));
    }

    /** The youngest {@code limit} entries. */
    MinionRoster keeping(int limit) {
        return new MinionRoster(entries.subList(over(limit).size(), entries.size()));
    }
}
