package games.brennan.dungeontrain.archivebot.archive;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * One player's archive record: unlocked program ids and the books they have sorted (book key to
 * purpose id). Immutable; every change returns a new record. Ids are kept as strings so a record
 * written by a newer version keeps programs this one does not know.
 */
public record ArchiveRecord(Set<String> unlocks, Map<String, String> sorts) {

    public static final ArchiveRecord EMPTY = new ArchiveRecord(Set.of(), Map.of());

    public ArchiveRecord {
        unlocks = Set.copyOf(unlocks);
        sorts = Map.copyOf(sorts);
    }

    public Set<ArchiveProgram> programs() {
        Set<ArchiveProgram> out = EnumSet.noneOf(ArchiveProgram.class);
        for (String id : unlocks) ArchiveProgram.byId(id).ifPresent(out::add);
        return out;
    }

    public int sortedCount() {
        return sorts.size();
    }

    public ArchiveRecord withUnlock(ArchiveProgram program) {
        if (unlocks.contains(program.id())) return this;
        Set<String> next = new LinkedHashSet<>(unlocks);
        next.add(program.id());
        return new ArchiveRecord(next, sorts);
    }

    public ArchiveRecord withSort(String bookKey, ArchivePurpose purpose) {
        if (purpose.id().equals(sorts.get(bookKey))) return this;
        Map<String, String> next = new HashMap<>(sorts);
        next.put(bookKey, purpose.id());
        return new ArchiveRecord(unlocks, next);
    }

    /**
     * Grow-only union: every unlock from both, every sorted book from both ({@code this} wins a
     * purpose clash, since it is the newer local vote).
     */
    public ArchiveRecord union(ArchiveRecord other) {
        Set<String> u = new LinkedHashSet<>(unlocks);
        u.addAll(other.unlocks);
        Map<String, String> s = new HashMap<>(other.sorts);
        s.putAll(sorts);
        return new ArchiveRecord(u, s);
    }
}
