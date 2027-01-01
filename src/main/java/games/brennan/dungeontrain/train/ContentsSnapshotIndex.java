package games.brennan.dungeontrain.train;

import net.minecraft.nbt.CompoundTag;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What each of this session's contents snapshots holds, kept in memory so the questions asked of a
 * snapshot during play never touch the disk: which mobs are in it ({@link #holds}) and its pets
 * ({@link #pets}). Only the entity ids, the pets' NBT and the NBT of what a player left aboard
 * (boats, minecarts, armour stands) are kept, so the heap stays small; the full mob NBT lives on disk ({@link ContentsSnapshotStore}).
 *
 * <p>Kept in step with {@link ContentsSnapshotWriter}'s queue: a write puts the entry, a delete removes
 * it at once (even one the disk has not done yet, so the group reads as gone), and the session ending
 * clears it. Snapshots from a previous session have no entry; only the bootstrap wipe reads those,
 * from disk.</p>
 */
final class ContentsSnapshotIndex {

    /**
     * Ids of the captured entities (top-level, like the readers check), copies of the pets' tags,
     * and copies of the tags that go back to the world if the snapshot is dropped
     * ({@link ContentsEntitySnapshot#worldReturns}).
     */
    record Entry(Set<UUID> entityIds, List<CompoundTag> pets, List<CompoundTag> worldReturns) {}

    private static final Map<Path, Entry> ENTRIES = new ConcurrentHashMap<>();

    private ContentsSnapshotIndex() {}

    static void put(Path file, ContentsEntitySnapshot snapshot) {
        ENTRIES.put(file, entryFor(snapshot));
    }

    static void remove(Path file) {
        ENTRIES.remove(file);
    }

    static void clear() {
        ENTRIES.clear();
    }

    /** The entry for {@code file}, or null when this session has no snapshot there. */
    static Entry get(Path file) {
        return ENTRIES.get(file);
    }

    static Entry entryFor(ContentsEntitySnapshot snapshot) {
        Set<UUID> ids = new HashSet<>();
        List<CompoundTag> pets = new ArrayList<>();
        for (CompoundTag tag : snapshot.entities()) {
            if (tag.hasUUID("UUID")) ids.add(tag.getUUID("UUID"));
            if (tag.hasUUID(CarriagePets.NBT_OWNER)) pets.add(tag.copy());
        }
        return new Entry(Set.copyOf(ids), List.copyOf(pets), List.copyOf(snapshot.worldReturns()));
    }
}
