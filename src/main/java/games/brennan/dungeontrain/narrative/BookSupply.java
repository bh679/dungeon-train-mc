package games.brennan.dungeontrain.narrative;

import java.util.Collection;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.stream.Stream;

/**
 * How many community books a player has left, and when to load more — the arithmetic only, so it can be
 * tested without a server.
 *
 * <p>{@link SharedBookPool} holds a window of at most {@link SharedBookPool#MAX_SNAPSHOT} books out of a
 * language that may have tens of thousands. A player who loots fast empties the window in seconds, which
 * says nothing about whether they are running out of books to read. {@link SharedBookSelector} mixes in
 * another language only when the LANGUAGE runs low, so it is told that number from here.</p>
 */
final class BookSupply {

    /** Load more once fewer than this many books in the window are still usable. */
    static final int REFILL_BELOW = 60;
    /** Shortest gap between refills while they bring new books. */
    static final long REFILL_MS = 2_000;
    /** Gap once a refill brought nothing new. */
    static final long REFILL_RETRY_MS = 10_000;
    /** Longest a pickup waits on an empty window before a book is repeated instead. */
    static final long MAX_WAIT_MS = 10_000;

    /** "Not known": never counts as running out. */
    static final int UNKNOWN = Integer.MAX_VALUE;

    private BookSupply() {}

    /**
     * Unread books left in one language: the relay's own count when it sent one, else the language's
     * total less everything the player has read. {@link #UNKNOWN} when neither is known.
     *
     * @param relayUnread the relay's count for this player, or -1
     * @param total       approved books in the language, or 0 or less when not known
     * @param read        books this player has read, in any language
     */
    static int languageUnread(int relayUnread, int total, int read) {
        if (relayUnread >= 0) return relayUnread;
        return total <= 0 ? UNKNOWN : Math.max(0, total - read);
    }

    /** Sum of two counts; {@link #UNKNOWN} if either is. */
    static int plus(int a, int b) {
        return (int) Math.min(UNKNOWN, (long) a + b);
    }

    /**
     * What the fade should count as left beyond the window: {@code languageUnread} less the unread books
     * already handed out or on show.
     *
     * <p>Filters the relay does not know (a player's political filter) can leave a small language's count
     * too high. Once the count is small enough for the window to hold all of it and a refill brought
     * nothing new, the window IS what is left, so this answers 0 and the window decides.</p>
     */
    static int left(int languageUnread, int outstanding, boolean lastRefillBroughtNew) {
        if (languageUnread == UNKNOWN) return UNKNOWN;
        int left = Math.max(0, languageUnread - outstanding);
        return left < SharedBookPool.MAX_SNAPSHOT && !lastRefillBroughtNew ? 0 : left;
    }

    /**
     * Unread books in the player's languages already handed out or on show. {@code otherLanguage} books
     * were never part of the count they are taken from, so they do not use it up.
     */
    static int outstanding(Collection<Integer> served, Collection<Integer> shown,
                           Set<Integer> otherLanguage, IntPredicate hasRead) {
        return (int) Stream.concat(served.stream(), shown.stream()).distinct()
                .filter(id -> !otherLanguage.contains(id) && !hasRead.test(id))
                .count();
    }

    /** Whether to load more: the window is low and the language has books it does not hold. */
    static boolean wantsRefill(int usable, int left) {
        return usable < REFILL_BELOW && left > usable;
    }

    /** The gap to leave since the last refill. */
    static long refillGap(boolean lastRefillBroughtNew) {
        return lastRefillBroughtNew ? REFILL_MS : REFILL_RETRY_MS;
    }

    /**
     * Whether a pickup should wait for books rather than take a repeat: nothing usable is loaded, the
     * language has more, and it has not already waited {@link #MAX_WAIT_MS}.
     */
    static boolean shouldWait(int usable, int left, long dryForMs) {
        return usable == 0 && left > 0 && dryForMs < MAX_WAIT_MS;
    }
}
