package games.brennan.dungeontrain.archivebot.archive;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * One player's archive record: unlocked program ids and the books they have sorted (book key to
 * purpose id), with the typed words for books sorted as "other" (book key to note). Immutable; every change returns a new record. Ids are kept as strings so a record
 * written by a newer version keeps programs this one does not know.
 */
public record ArchiveRecord(Set<String> unlocks, Map<String, String> sorts, Map<String, String> notes,
                            int given, int printed) {

    public static final ArchiveRecord EMPTY = new ArchiveRecord(Set.of(), Map.of(), Map.of(), 0, 0);

    /** Books an Archive Bot must be given for each print point. */
    public static final int BOOKS_PER_PRINT_POINT = 10;

    public ArchiveRecord {
        unlocks = Set.copyOf(unlocks);
        sorts = Map.copyOf(sorts);
        Map<String, String> kept = new HashMap<>();
        for (var e : notes.entrySet()) {
            if (ArchivePurpose.OTHER.id().equals(sorts.get(e.getKey())) && !e.getValue().isEmpty()) {
                kept.put(e.getKey(), e.getValue());
            }
        }
        notes = Map.copyOf(kept);
        given = Math.max(0, given);
        printed = Math.max(0, printed);
    }

    public ArchiveRecord(Set<String> unlocks, Map<String, String> sorts) {
        this(unlocks, sorts, Map.of(), 0, 0);
    }

    public ArchiveRecord(Set<String> unlocks, Map<String, String> sorts, Map<String, String> notes) {
        this(unlocks, sorts, notes, 0, 0);
    }

    /** Print points to spend: one per {@link #BOOKS_PER_PRINT_POINT} books given, less those printed. */
    public int printPoints() {
        return Math.max(0, given / BOOKS_PER_PRINT_POINT - printed);
    }

    /** Books still to give before the next print point. */
    public int booksToNextPoint() {
        return BOOKS_PER_PRINT_POINT - given % BOOKS_PER_PRINT_POINT;
    }

    public ArchiveRecord withBookGiven() {
        return new ArchiveRecord(unlocks, sorts, notes, given + 1, printed);
    }

    /** Spend one print point; unchanged when there is none. */
    public ArchiveRecord withPrint() {
        return printPoints() <= 0 ? this : new ArchiveRecord(unlocks, sorts, notes, given, printed + 1);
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
        return new ArchiveRecord(next, sorts, notes, given, printed);
    }

    public ArchiveRecord withSort(String bookKey, ArchivePurpose purpose) {
        return withSort(bookKey, purpose, "");
    }

    /** Sort {@code bookKey} under {@code purpose}; {@code note} is kept only for {@link ArchivePurpose#OTHER}. */
    public ArchiveRecord withSort(String bookKey, ArchivePurpose purpose, String note) {
        String words = purpose == ArchivePurpose.OTHER ? ArchiveNote.clean(note) : "";
        if (purpose.id().equals(sorts.get(bookKey)) && words.equals(notes.getOrDefault(bookKey, ""))) return this;
        Map<String, String> nextSorts = new HashMap<>(sorts);
        nextSorts.put(bookKey, purpose.id());
        Map<String, String> nextNotes = new HashMap<>(notes);
        nextNotes.remove(bookKey);
        if (!words.isEmpty()) nextNotes.put(bookKey, words);
        return new ArchiveRecord(unlocks, nextSorts, nextNotes, given, printed);
    }

    /**
     * Grow-only union: every unlock from both, every sorted book from both ({@code this} wins a
     * purpose clash, since it is the newer local vote; a book's note goes with its winning purpose).
     * Counts take the larger of the two (both only ever grow).
     * A blank purpose (the relay only says a book was sorted) never overwrites a known one.
     */
    public ArchiveRecord union(ArchiveRecord other) {
        Set<String> u = new LinkedHashSet<>(unlocks);
        u.addAll(other.unlocks);
        Map<String, String> s = new HashMap<>(other.sorts);
        Map<String, String> n = new HashMap<>(other.notes);
        for (var e : sorts.entrySet()) {
            if (e.getValue().isEmpty() && !s.getOrDefault(e.getKey(), "").isEmpty()) continue;
            s.put(e.getKey(), e.getValue());
            n.remove(e.getKey());
            String note = notes.get(e.getKey());
            if (note != null) n.put(e.getKey(), note);
        }
        return new ArchiveRecord(u, s, n, Math.max(given, other.given), Math.max(printed, other.printed));
    }
}
