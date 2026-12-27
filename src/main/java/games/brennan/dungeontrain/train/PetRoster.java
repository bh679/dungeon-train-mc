package games.brennan.dungeontrain.train;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The owned pets in a drifting carriage's entity list: which ones an upload really carried, and a
 * signature to notice one sitting down, standing up, changing owner or dying. None of those changes a
 * block, so nothing else would queue an upload for them.
 *
 * @param signature every pet that belongs in the list, by type and owner; independent of order. Counts
 *                  pets the upload had no room for too, or they would read as a change for ever
 * @param ids       entity ids, in this world, of the pets the list really holds
 */
public record PetRoster(long signature, Set<UUID> ids) {

    public static final PetRoster EMPTY = new PetRoster(0L, Set.of());

    private static final long SPREAD = 0x9E3779B97F4A7C15L;

    /** One pet of a capture; {@code entry} is its place in the captured list, or -1 when it was left out. */
    public record Ref(UUID id, long hash, int entry) {
        public static Ref of(UUID id, String type, UUID owner, int entry) {
            return new Ref(id, (31L * type.hashCode() + owner.hashCode() + 1L) * SPREAD, entry);
        }
    }

    /** The roster of a captured list of which only the first {@code entryLimit} entries are uploaded. */
    public static PetRoster of(List<Ref> refs, int entryLimit) {
        if (refs.isEmpty()) return EMPTY;
        long signature = 0L;
        Set<UUID> ids = new HashSet<>();
        for (Ref ref : refs) {
            signature += ref.hash();
            if (ref.entry() >= 0 && ref.entry() < entryLimit) ids.add(ref.id());
        }
        return new PetRoster(signature, Set.copyOf(ids));
    }

    public PetRoster plus(PetRoster other) {
        Set<UUID> all = new HashSet<>(ids);
        all.addAll(other.ids);
        return new PetRoster(signature + other.signature, Set.copyOf(all));
    }
}
