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
 *
 * @param wipes advancement resets that uninstalled every program; of two copies, the one with more of them
 *              says which programs are installed ({@link #union})
 */
public record ArchiveRecord(Set<String> unlocks, Map<String, String> sorts, Map<String, String> notes,
                            ArchivePrintRequest request, int earned, int printed,
                            ArchiveResetPrice reset, int wipes) {

    public static final ArchiveRecord EMPTY =
        new ArchiveRecord(Set.of(), Map.of(), Map.of(), ArchivePrintRequest.NONE, 0, 0, ArchiveResetPrice.NONE, 0);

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
        request = request == null ? ArchivePrintRequest.NONE : request;
        earned = Math.max(0, earned);
        printed = Math.max(0, printed);
        wipes = Math.max(0, wipes);
        reset = reset == null ? ArchiveResetPrice.NONE : reset;
    }

    public ArchiveRecord(Set<String> unlocks, Map<String, String> sorts) {
        this(unlocks, sorts, Map.of(), ArchivePrintRequest.NONE, 0, 0, ArchiveResetPrice.NONE, 0);
    }

    public ArchiveRecord(Set<String> unlocks, Map<String, String> sorts, Map<String, String> notes) {
        this(unlocks, sorts, notes, ArchivePrintRequest.NONE, 0, 0, ArchiveResetPrice.NONE, 0);
    }

    /** Prints the player can make: one per request met, less those already printed. */
    public int printPoints() {
        return Math.max(0, earned - printed);
    }

    /** This record with a request to show: the current one, or a fresh roll when there is none. */
    public ArchiveRecord withRequestReady(net.minecraft.util.RandomSource random) {
        return request.valid() ? this : new ArchiveRecord(unlocks, sorts, notes, ArchivePrintRequest.roll(random), earned, printed, reset, wipes);
    }

    /**
     * {@code n} of the requested item handed in. Meeting the request earns a print and rolls the next
     * request at once.
     */
    public ArchiveRecord withHandedIn(int n, net.minecraft.util.RandomSource random) {
        ArchivePrintRequest next = request.withAdded(n);
        if (next.met()) return new ArchiveRecord(unlocks, sorts, notes, ArchivePrintRequest.roll(random), earned + 1, printed, reset, wipes);
        return new ArchiveRecord(unlocks, sorts, notes, next, earned, printed, reset, wipes);
    }

    /** Spend one print; unchanged when there is none. */
    public ArchiveRecord withPrint() {
        return printPoints() <= 0 ? this : new ArchiveRecord(unlocks, sorts, notes, request, earned, printed + 1, reset, wipes);
    }

    /** This record with the perk reset's progress replaced. */
    public ArchiveRecord withResetPrice(ArchiveResetPrice next) {
        return next.equals(reset) ? this : new ArchiveRecord(unlocks, sorts, notes, request, earned, printed, next, wipes);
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
        return new ArchiveRecord(next, sorts, notes, request, earned, printed, reset, wipes);
    }

    /**
     * This record after an advancement reset: no program installed, everything else kept. The higher
     * {@link #wipes} is what stops an older copy bringing the programs back.
     */
    public ArchiveRecord withProgramsCleared() {
        return new ArchiveRecord(Set.of(), sorts, notes, request, earned, printed, reset, wipes + 1);
    }

    /**
     * Whether this record missed an advancement reset: the player has done one ({@code hasReset}), yet none
     * was ever counted here, so it was done on a version that left the programs installed.
     */
    public boolean missedReset(boolean hasReset) {
        return hasReset && wipes == 0;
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
        return new ArchiveRecord(unlocks, nextSorts, nextNotes, request, earned, printed, reset, wipes);
    }

    /**
     * Grow-only union: every unlock from both (or only the newer copy's, when an advancement reset
     * uninstalled the other's: the one with more {@link #wipes}), every sorted book from both ({@code this} wins a
     * purpose clash, since it is the newer local vote; a book's note goes with its winning purpose).
     * Counts take the larger of the two (both only ever grow); the request is {@code this} one's,
     * unless it has none. The perk reset's progress is the newer copy's ({@link ArchiveResetPrice#newerOf}).
     * A blank purpose (the relay only says a book was sorted) never overwrites a known one.
     */
    public ArchiveRecord union(ArchiveRecord other) {
        Set<String> u = new LinkedHashSet<>(wipes >= other.wipes ? unlocks : Set.of());
        if (other.wipes >= wipes) u.addAll(other.unlocks);
        Map<String, String> s = new HashMap<>(other.sorts);
        Map<String, String> n = new HashMap<>(other.notes);
        for (var e : sorts.entrySet()) {
            if (e.getValue().isEmpty() && !s.getOrDefault(e.getKey(), "").isEmpty()) continue;
            s.put(e.getKey(), e.getValue());
            n.remove(e.getKey());
            String note = notes.get(e.getKey());
            if (note != null) n.put(e.getKey(), note);
        }
        return new ArchiveRecord(u, s, n, request.valid() ? request : other.request,
            Math.max(earned, other.earned), Math.max(printed, other.printed), reset.newerOf(other.reset),
            Math.max(wipes, other.wipes));
    }
}
