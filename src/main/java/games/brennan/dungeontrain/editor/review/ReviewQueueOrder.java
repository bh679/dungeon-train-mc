package games.brennan.dungeontrain.editor.review;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Which build a reviewer is handed next, and the order the X menu lists them in. One rule for both, so
 * the list always reads as the queue Next will walk.
 *
 * <p>Builds the player has not voted on come first, a vote on an older version of the build not counting
 * as one. Within each half the relay's order holds, except that a build the player pressed Next on moves
 * behind the ones they have not been shown, in the order they passed them. When every unvoted build is
 * used up the same walk carries on through the voted ones, and passing those moves them back too, so a
 * reviewer going round again meets each build before any repeats.</p>
 *
 * <p>Pure: no Minecraft types and no state. The passed-over ids are the caller's to keep.</p>
 */
public final class ReviewQueueOrder {

    private ReviewQueueOrder() {}

    /** Every row in queue order. {@code back} holds the passed-over ids, the most recent last. */
    public static List<ReviewRow> ordered(List<ReviewRow> rows, List<Integer> back) {
        List<ReviewRow> out = new ArrayList<>(rows);
        // Stable, so rows that tie keep the relay's order.
        out.sort(Comparator.<ReviewRow>comparingInt(r -> r.voted() ? 1 : 0)
            .thenComparingInt(r -> back.indexOf(r.id())));
        return List.copyOf(out);
    }

    /**
     * The build to hand over after {@code currentId}: the first in queue order that is not the current
     * one and that this world can stand up. Empty when there is no other. A current id that is no longer
     * listed, or 0 for none, excludes nothing.
     */
    public static Optional<ReviewRow> next(List<ReviewRow> rows, List<Integer> back, int currentId) {
        return ordered(rows, back).stream()
            .filter(r -> r.testable() && r.id() != currentId)
            .findFirst();
    }

    /** {@code back} with {@code id} moved to the very end. */
    public static List<Integer> sendToBack(List<Integer> back, int id) {
        List<Integer> out = new ArrayList<>(back.size() + 1);
        for (int other : back) {
            if (other != id) out.add(other);
        }
        out.add(id);
        return List.copyOf(out);
    }

    /** The row with this id, if it is still in the queue. */
    public static Optional<ReviewRow> find(List<ReviewRow> rows, int id) {
        return rows.stream().filter(r -> r.id() == id).findFirst();
    }

    /**
     * A freshly fetched list, keeping what this world already learned: a build it could not stand up is
     * still not offered, unless the builder has changed it since.
     */
    public static List<ReviewRow> refreshed(List<ReviewRow> fresh, List<ReviewRow> known) {
        return fresh.stream()
            .map(r -> r.withTestable(find(known, r.id())
                .map(old -> old.testable() || old.updatedTs() != r.updatedTs()).orElse(true)))
            .toList();
    }
}
