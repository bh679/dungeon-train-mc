package games.brennan.dungeontrain.archivebot.archive;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Pure rules for which program a player may open, unlock next, or not yet. Shared by the server
 * (deciding an unlock) and the client (drawing cards and the locked screen).
 */
public final class ArchiveLadder {

    /** How a program looks to one player. */
    public enum State { OPEN, READY, LOCKED }

    private ArchiveLadder() {}

    public static State state(ArchiveProgram program, Set<ArchiveProgram> unlocked) {
        if (unlocked.contains(program)) return State.OPEN;
        return missing(program, unlocked).isEmpty() ? State.READY : State.LOCKED;
    }

    /** Prerequisites of {@code program} not yet unlocked, in menu order. */
    public static List<ArchiveProgram> missing(ArchiveProgram program, Set<ArchiveProgram> unlocked) {
        return program.prerequisites().stream().filter(p -> !unlocked.contains(p)).toList();
    }

    /**
     * The program a hand-over unlocks: the first READY program in menu order that {@code qualifies}
     * contains (programs held back never unlock). At most one per hand-over, so each tier is earned one step at a time.
     */
    public static Optional<ArchiveProgram> unlockFor(Set<ArchiveProgram> qualifies, Set<ArchiveProgram> unlocked) {
        for (ArchiveProgram p : ArchiveProgram.menu()) {
            if (qualifies.contains(p) && state(p, unlocked) == State.READY) return Optional.of(p);
        }
        return Optional.empty();
    }

    /** Programs earned by sorting alone, given how many books the player has sorted. */
    public static Set<ArchiveProgram> qualifiedBySorting(int sortedCount) {
        Set<ArchiveProgram> out = EnumSet.noneOf(ArchiveProgram.class);
        if (sortedCount >= ArchiveProgram.ARCHIVE_SORTS) out.add(ArchiveProgram.ARCHIVE);
        if (sortedCount >= ArchiveProgram.BOARD_SORTS) out.add(ArchiveProgram.BOARD);
        return out;
    }
}
