package games.brennan.dungeontrain.trader.broker;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The listings one broker shows: {@link #LIMIT} of the shared pool, chosen by their own
 * {@code browseSeed}. Each listing gets a rank from {@code hash(browseSeed, listingId)} alone, and the
 * broker shows the lowest-ranked open listings that are not the viewer's own. Because a rank never
 * depends on the other listings, the same broker keeps showing the same listings while they stay open,
 * and a sold one is replaced by the next in their order without moving the rest.
 *
 * <p>Pure and storage-agnostic: the backend passes its open listings plus how to read each one's
 * stable id (the market's 24-hex listing id; any stable string works) and whether it belongs to the
 * viewer. For a plain id list, pass {@code Function.identity()}.</p>
 */
public final class BrokerBrowse {

    /** Listings one broker shows (Brennan: 10 at first, then "only list 8 items max"). */
    public static final int LIMIT = 8;

    private BrokerBrowse() {}

    public static <T> List<T> pick(Collection<T> open, Function<T, String> listingId,
                                   Predicate<T> isViewersOwn, long browseSeed) {
        return pick(open, listingId, isViewersOwn, browseSeed, LIMIT);
    }

    public static <T> List<T> pick(Collection<T> open, Function<T, String> listingId,
                                   Predicate<T> isViewersOwn, long browseSeed, int limit) {
        if (open == null || open.isEmpty() || limit <= 0) return List.of();
        return open.stream()
            .filter(listing -> !isViewersOwn.test(listing))
            .sorted(Comparator.comparingLong((T listing) -> rank(browseSeed, listingId.apply(listing)))
                .thenComparing(listingId))
            .limit(limit)
            .toList();
    }

    static long rank(long browseSeed, String id) {
        return BrokerIdentity.mix(browseSeed, fnv1a64(id));
    }

    /** 64-bit FNV-1a over the id's UTF-8 bytes: stable across runs and JVMs, unlike {@code hashCode}. */
    static long fnv1a64(String id) {
        long h = 0xcbf29ce484222325L;
        for (byte b : id.getBytes(StandardCharsets.UTF_8)) {
            h ^= b & 0xFF;
            h *= 0x100000001b3L;
        }
        return h;
    }
}
