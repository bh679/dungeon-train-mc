package games.brennan.dungeontrain.trader.broker;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The listings one broker shows: {@link #LIMIT} of the shared pool, chosen by his own
 * {@code browseSeed}. Each listing gets a rank from {@code hash(browseSeed, listingId)} alone, and the
 * broker shows the lowest-ranked open listings that are not the viewer's own. Because a rank never
 * depends on the other listings, the same broker keeps showing the same listings while they stay open,
 * and a sold one is replaced by the next in his order without moving the rest.
 *
 * <p>Pure and storage-agnostic: the backend passes its open listings plus how to read each one's
 * stable id and whether it belongs to the viewer.</p>
 */
public final class BrokerBrowse {

    /** Listings one broker shows (Brennan: "only 10 randomly selected per mob"). */
    public static final int LIMIT = 10;

    private BrokerBrowse() {}

    public static <T> List<T> pick(Collection<T> open, Function<T, UUID> listingId,
                                   Predicate<T> isViewersOwn, long browseSeed) {
        return pick(open, listingId, isViewersOwn, browseSeed, LIMIT);
    }

    public static <T> List<T> pick(Collection<T> open, Function<T, UUID> listingId,
                                   Predicate<T> isViewersOwn, long browseSeed, int limit) {
        if (open == null || open.isEmpty() || limit <= 0) return List.of();
        return open.stream()
            .filter(listing -> !isViewersOwn.test(listing))
            .sorted(Comparator.comparingLong((T listing) -> rank(browseSeed, listingId.apply(listing)))
                .thenComparing(listingId))
            .limit(limit)
            .toList();
    }

    static long rank(long browseSeed, UUID id) {
        return BrokerIdentity.mix(BrokerIdentity.mix(browseSeed, id.getMostSignificantBits()),
            id.getLeastSignificantBits());
    }
}
