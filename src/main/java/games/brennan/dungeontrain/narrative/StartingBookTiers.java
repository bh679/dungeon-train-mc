package games.brennan.dungeontrain.narrative;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * Tiered delivery of the top-level (DEFAULT) welcome books.
 *
 * <p>Every book carries a {@code tier} (1 when the JSON leaves it out). A roll draws from the
 * <b>lowest tier that still holds a book this player hasn't read</b>, and only from that tier's
 * unread books, weighted by {@code weight}. So tier 2 never appears until every tier 1 book has
 * been read, and so on. A book counts as read once ANY of its variants has been read. When every
 * book has been read the roll is the plain weighted pick over the whole pool, as before tiers.</p>
 *
 * <p>Pure: no registry, server or IO. The read set (basenames) lives per player per installation
 * in {@link PlayerPlayedMarker#readWelcomeBooks}.</p>
 */
public final class StartingBookTiers {

    /** The tier a book without a {@code tier} field belongs to. */
    public static final int FIRST_TIER = 1;

    private StartingBookTiers() {}

    /**
     * The tier currently being delivered: the lowest tier holding an unread book, or empty when
     * every book has been read (or {@code books} is empty).
     */
    public static OptionalInt currentTier(List<RandomBookFile> books, ToIntFunction<RandomBookFile> tierOf,
                                          Set<String> readBasenames) {
        OptionalInt lowest = OptionalInt.empty();
        for (RandomBookFile book : books) {
            if (readBasenames.contains(book.basename())) continue;
            int tier = tierOf.applyAsInt(book);
            if (lowest.isEmpty() || tier < lowest.getAsInt()) lowest = OptionalInt.of(tier);
        }
        return lowest;
    }

    /**
     * Pick the next welcome book. {@code books} must be in a deterministic order (the registry's
     * alphabetical order) so the same seed gives the same book on every machine.
     *
     * @return empty only when {@code books} is empty or every candidate has zero weight
     */
    public static Optional<RandomBookFile> pick(List<RandomBookFile> books, ToIntFunction<RandomBookFile> tierOf,
                                                Set<String> readBasenames, long seed) {
        OptionalInt tier = currentTier(books, tierOf, readBasenames);
        List<RandomBookFile> candidates = tier.isPresent()
            ? unreadIn(books, tierOf, readBasenames, tier.getAsInt())
            : books;
        Optional<RandomBookFile> hit = weighted(candidates, seed);
        // An unread tier made only of zero-weight books would otherwise block delivery for good:
        // fall back to the whole pool rather than hand out nothing.
        return hit.isPresent() ? hit : weighted(books, seed);
    }

    private static List<RandomBookFile> unreadIn(List<RandomBookFile> books, ToIntFunction<RandomBookFile> tierOf,
                                                 Set<String> readBasenames, int tier) {
        List<RandomBookFile> out = new ArrayList<>();
        for (RandomBookFile book : books) {
            if (tierOf.applyAsInt(book) == tier && !readBasenames.contains(book.basename())) out.add(book);
        }
        return out;
    }

    private static Optional<RandomBookFile> weighted(List<RandomBookFile> books, long seed) {
        double total = 0;
        for (RandomBookFile book : books) total += book.weight();
        if (total <= 0) return Optional.empty();
        double target = WeightedPick.target(seed, total);
        for (RandomBookFile book : books) {
            target -= book.weight();
            if (target < 0) return Optional.of(book);
        }
        return Optional.of(books.get(books.size() - 1));
    }
}
