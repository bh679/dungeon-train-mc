package games.brennan.dungeontrain.narrative;

import games.brennan.dungeontrain.narrative.SharedBookPool.PoolBook;
import games.brennan.dungeontrain.narrative.SharedBookSelector.Origin;
import games.brennan.dungeontrain.narrative.SharedBookSelector.PlayerContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises {@link SharedBookSelector}'s priority chain (design model A):
 * eligible → language bucket → unread-first → effectiveWeight tier → seeded random. The selector is pure,
 * so each case supplies the player state directly and asserts which book survives.
 *
 * <p>Origin is DERIVED per-player from the book's {@code lang} vs the player's locale (the relay sends
 * {@code lang}; it does not send a per-player origin), so the language cases here vary {@code lang}.</p>
 */
final class SharedBookSelectorTest {

    private static final String EN = "en_us";

    /** Convenience factory — pages/title are irrelevant to selection. Kid-safe unless stated otherwise. */
    private static PoolBook book(int id, String lang, int weight) {
        return book(id, lang, weight, true);
    }

    /** As {@link #book(int, String, int)} but with an explicit kid-safe verdict. */
    private static PoolBook book(int id, String lang, int weight, boolean kidSafe) {
        return new PoolBook(id, "title" + id, "author", List.of("p"), lang, weight, kidSafe, false, SharedBookPool.STATUS_UNKNOWN, false, 0, 0);
    }

    /** An en_us player who has read nothing and been served nothing. */
    private static PlayerContext freshPlayer() {
        return new PlayerContext(EN, id -> false, id -> false, id -> 0, 0, 10);
    }

    @Test
    @DisplayName("empty / null pool → empty")
    void emptyPool() {
        assertTrue(SharedBookSelector.select(List.of(), freshPlayer(), 1L).isEmpty());
        assertTrue(SharedBookSelector.select(null, freshPlayer(), 1L).isEmpty());
    }

    @Test
    @DisplayName("origin is derived per-player: same family → MINE, different → OTHER")
    void originDerivation() {
        PlayerContext en = freshPlayer();
        assertEquals(Origin.MINE, SharedBookSelector.originOf(book(1, "en_us", 1), en));
        assertEquals(Origin.MINE, SharedBookSelector.originOf(book(1, "en_gb", 1), en), "en_gb same family as en_us");
        assertEquals(Origin.MINE, SharedBookSelector.originOf(book(1, null, 1), en), "untagged → English default");
        assertEquals(Origin.OTHER, SharedBookSelector.originOf(book(1, "es_es", 1), en));
        // Same pool book, different player → different origin (proves it is not a stored field).
        PlayerContext es = new PlayerContext("es_es", id -> false, id -> false, id -> 0, 0, 10);
        assertEquals(Origin.MINE, SharedBookSelector.originOf(book(1, "es_es", 1), es));
        assertEquals(Origin.OTHER, SharedBookSelector.originOf(book(1, "en_us", 1), es));
    }

    @Test
    @DisplayName("language bucket dominates weight: a heavy foreign book loses to a light in-language one")
    void languageDominatesWeight() {
        List<PoolBook> pool = List.of(
            book(1, EN, 1),
            book(2, "es_es", 99));
        for (long seed = 0; seed < 200; seed++) {
            Optional<PoolBook> pick = SharedBookSelector.select(pool, freshPlayer(), seed);
            assertEquals(1, pick.orElseThrow().id(),
                "in-language book must win regardless of the foreign book's weight (seed " + seed + ")");
        }
    }

    @Test
    @DisplayName("OTHER is a real fallback: with no in-language book, a foreign one is served")
    void foreignFallback() {
        List<PoolBook> pool = List.of(book(7, "fr_fr", 1), book(8, "ja_jp", 1));
        Optional<PoolBook> pick = SharedBookSelector.select(pool, freshPlayer(), 3L);
        assertTrue(pick.isPresent(), "no in-language book → fall back to OTHER rather than serving nothing");
    }

    @Test
    @DisplayName("unread-first: within the language bucket an unread book beats a read one of higher weight")
    void unreadFirst() {
        List<PoolBook> pool = List.of(
            book(1, EN, 9),   // read
            book(2, EN, 1));  // unread
        Set<Integer> read = new HashSet<>(Set.of(1));
        PlayerContext ctx = new PlayerContext(EN, read::contains, id -> false, id -> 0, 0, 10);
        for (long seed = 0; seed < 200; seed++) {
            assertEquals(2, SharedBookSelector.select(pool, ctx, seed).orElseThrow().id(),
                "unread book wins even though the read one is heavier");
        }
    }

    @Test
    @DisplayName("unread-first is soft: an all-read tier still returns the heaviest read book")
    void allReadFallsBack() {
        List<PoolBook> pool = List.of(book(1, EN, 9), book(2, EN, 1));
        PlayerContext ctx = new PlayerContext(EN, id -> true, id -> false, id -> 0, 0, 10);
        for (long seed = 0; seed < 50; seed++) {
            assertEquals(1, SharedBookSelector.select(pool, ctx, seed).orElseThrow().id(),
                "all read → fall back to the tier, top weight wins");
        }
    }

    @Test
    @DisplayName("weight tier: within one language bucket the heavier book wins")
    void weightTier() {
        List<PoolBook> pool = List.of(book(1, EN, 5), book(2, EN, 3));
        for (long seed = 0; seed < 100; seed++) {
            assertEquals(1, SharedBookSelector.select(pool, freshPlayer(), seed).orElseThrow().id());
        }
    }

    private static final int TWENTY_MINUTES = 20 * 60;

    /** Every book unread; those in {@code servedAt} were picked up at that second. */
    private static PlayerContext pickedUp(Map<Integer, Integer> servedAt, int now) {
        return new PlayerContext(EN, id -> false, servedAt::containsKey, servedAt::get, now, TWENTY_MINUTES);
    }

    @Test
    @DisplayName("a picked-up unread book stays out for 20 minutes, even as the top-weighted book")
    void pickedUpCountsAsReadForTwentyMinutes() {
        List<PoolBook> pool = List.of(book(1, EN, 9), book(2, EN, 1));
        for (int now : new int[] {100, 700, 100 + TWENTY_MINUTES - 1}) {
            for (long seed = 0; seed < 100; seed++) {
                assertEquals(2, SharedBookSelector.select(pool, pickedUp(Map.of(1, 100), now), seed).orElseThrow().id());
            }
        }
    }

    @Test
    @DisplayName("a picked-up unread book may come back once 20 minutes have passed")
    void pickedUpReturnsAfterTwentyMinutes() {
        List<PoolBook> pool = List.of(book(1, EN, 9), book(2, EN, 1));
        assertEquals(1, SharedBookSelector.select(pool, pickedUp(Map.of(1, 100), 100 + TWENTY_MINUTES), 1L)
            .orElseThrow().id());
    }

    @Test
    @DisplayName("a book that was opened does not come back after 20 minutes while others are left")
    void openedStaysOutAfterTwentyMinutes() {
        List<PoolBook> pool = List.of(book(1, EN, 9), book(2, EN, 1));
        PlayerContext ctx = new PlayerContext(EN, id -> id == 1, id -> id == 1, id -> 0, TWENTY_MINUTES * 5, TWENTY_MINUTES);
        assertEquals(2, SharedBookSelector.select(pool, ctx, 1L).orElseThrow().id());
    }

    @Test
    @DisplayName("with everything picked up, only the book past 20 minutes repeats, not the one just taken")
    void olderPickupRepeatsBeforeARecentOne() {
        List<PoolBook> pool = List.of(book(1, EN, 5), book(2, EN, 5));
        PlayerContext ctx = pickedUp(Map.of(1, 0, 2, 600), TWENTY_MINUTES);
        for (long seed = 0; seed < 100; seed++) {
            assertEquals(1, SharedBookSelector.select(pool, ctx, seed).orElseThrow().id());
        }
    }

    @Test
    @DisplayName("with every other book on a shelf, one of those is given before a book just picked up")
    void shelvedBooksComeBeforeARecentPickup() {
        // 1 was picked up a minute ago; 2 and 3 are only held back because shelves show them.
        List<PoolBook> pool = List.of(book(1, EN, 9), book(2, EN, 5), book(3, EN, 1));
        PlayerContext ctx = new PlayerContext(EN, id -> false, id -> true, id -> id == 1 ? 0 : 60, 60, TWENTY_MINUTES);
        for (long seed = 0; seed < 100; seed++) {
            assertEquals(2, SharedBookSelector.selectSparingRepeats(pool, null, List.of(), ctx, 0, id -> id == 1, seed)
                .orElseThrow().id());
        }
    }

    @Test
    @DisplayName("once every book was really picked up, one still repeats rather than none")
    void allPickedUpStillRepeats() {
        List<PoolBook> pool = List.of(book(1, EN, 5));
        assertTrue(SharedBookSelector.selectSparingRepeats(pool, null, List.of(), pickedUp(Map.of(1, 0), 60),
            0, id -> id == 1, 1L).isPresent());
    }

    @Test
    @DisplayName("when every book was picked up recently, the one from longest ago comes back, not the top-weighted")
    void allPickedUpRepeatsTheOldest() {
        List<PoolBook> pool = List.of(book(1, EN, 9), book(2, EN, 1), book(3, EN, 5));
        PlayerContext ctx = pickedUp(Map.of(1, 50, 2, 10, 3, 30), 60);
        for (long seed = 0; seed < 100; seed++) {
            assertEquals(2, SharedBookSelector.select(pool, ctx, seed).orElseThrow().id());
        }
    }

    /** A player who has seen the names of {@code named} on a shelf, long ago, and taken none of them. */
    private static PlayerContext sawNames(Set<Integer> named) {
        return new PlayerContext(EN, id -> false, id -> false, id -> 0, TWENTY_MINUTES * 10, TWENTY_MINUTES,
            false, false, b -> false, null, named::contains);
    }

    @Test
    @DisplayName("a book named on a shelf is never given again that life, however long ago")
    void namedOnAShelfNeverComesBack() {
        List<PoolBook> pool = List.of(book(1, EN, 9), book(2, EN, 1));
        for (long seed = 0; seed < 100; seed++) {
            assertEquals(2, SharedBookSelector.select(pool, sawNames(Set.of(1)), seed).orElseThrow().id());
        }
    }

    @Test
    @DisplayName("a book named on a shelf stays out even when nothing else is left")
    void namedOnAShelfIsNotRelaxedIn() {
        List<PoolBook> pool = List.of(book(1, EN, 9));
        PlayerContext ctx = sawNames(Set.of(1));
        assertTrue(SharedBookSelector.select(pool, ctx, 1L).isEmpty());
        assertTrue(SharedBookSelector.selectSparingRepeats(pool, null, List.of(), ctx, 0, id -> true, 1L).isEmpty());
        assertTrue(SharedBookSelector.selectFollowed(pool, 1.0, ctx, 1L).isEmpty());
    }

    @Test
    @DisplayName("exhaustion relaxes dedup: a served+read book repeats rather than yielding no pick")
    void exhaustionRelaxesDedup() {
        // Served AND read, so neither plain eligibility nor the timed repeat admits it. Returning
        // empty here would make the caller keep its built-in placeholder — mod content out of a
        // player-book slot — so the dedup is relaxed instead.
        List<PoolBook> pool = List.of(book(1, EN, 5));
        Set<Integer> served = new HashSet<>(Set.of(1));
        PlayerContext ctx = new PlayerContext(EN, id -> true, served::contains, id -> 0, 0, 10);
        Optional<PoolBook> pick = SharedBookSelector.select(pool, ctx, 1L);
        assertTrue(pick.isPresent(), "a repeated community book beats falling back to a built-in");
        assertEquals(1, pick.get().id());
    }

    @Test
    @DisplayName("exhaustion still respects the rest of the chain: relaxed pick prefers in-language")
    void exhaustionKeepsLanguagePriority() {
        // Everything served+read → relaxed, but the language bucket must still win.
        List<PoolBook> pool = List.of(book(1, "ja_jp", 9), book(2, EN, 1));
        PlayerContext ctx = new PlayerContext(EN, id -> true, id -> true, id -> 0, 0, 10);
        for (long seed = 0; seed < 100; seed++) {
            assertEquals(2, SharedBookSelector.select(pool, ctx, seed).orElseThrow().id(),
                "relaxation reconsiders the pool, it does not bypass the language bucket");
        }
    }

    @Test
    @DisplayName("empty pool is the ONLY no-pick case — that is what reserves the built-in fallback")
    void onlyEmptyPoolYieldsNoPick() {
        PlayerContext everythingSeen = new PlayerContext(EN, id -> true, id -> true, id -> 0, 0, 10);
        assertTrue(SharedBookSelector.select(List.of(), everythingSeen, 1L).isEmpty());
        // ...but any non-empty pool always yields something, however thoroughly seen.
        assertTrue(SharedBookSelector.select(List.of(book(1, "fr_fr", 0)), everythingSeen, 1L).isPresent());
    }

    // ---- political filter ----

    /** A tagged book — the relay marked it politically sensitive; see PoliticalFilterPrefs. */
    private static PoolBook politicalBook(int id, String lang, int weight) {
        return new PoolBook(id, "title" + id, "author", List.of("p"), lang, weight, true, true, SharedBookPool.STATUS_UNKNOWN, false, 0, 0);
    }

    private static PlayerContext filteringPlayer() {
        return new PlayerContext(EN, id -> false, id -> false, id -> 0, 0, 10, false, true);
    }

    @Test
    @DisplayName("political filter OFF changes nothing — a tagged book is picked like any other")
    void politicalFilterOffServesTaggedBooks() {
        List<PoolBook> pool = List.of(politicalBook(1, EN, 5));
        assertEquals(1, SharedBookSelector.select(pool, freshPlayer(), 1L).orElseThrow().id());
    }

    @Test
    @DisplayName("political filter ON never yields a tagged book, at any seed")
    void politicalFilterOnSkipsTaggedBooks() {
        List<PoolBook> pool = List.of(politicalBook(1, EN, 9), book(2, EN, 1));
        for (long seed = 0; seed < 200; seed++) {
            // Note the tagged book carries the HIGHER weight, so it would win outright if the filter
            // were merely a preference rather than a hard exclusion.
            assertEquals(2, SharedBookSelector.select(pool, filteringPlayer(), seed).orElseThrow().id());
        }
    }

    @Test
    @DisplayName("a pool of nothing but tagged books yields NO pick — the caller falls back to a built-in")
    void allTaggedYieldsNoPick() {
        List<PoolBook> pool = List.of(politicalBook(1, EN, 5), politicalBook(2, EN, 5));
        assertTrue(SharedBookSelector.select(pool, filteringPlayer(), 1L).isEmpty(),
            "handing back mod content beats handing back content the player opted out of");
    }

    @Test
    @DisplayName("REGRESSION: exhaustion relaxation must not resurrect a filtered-out book")
    void exhaustionCannotResurrectTaggedBooks() {
        // The subtle failure this guards: step 1 falls back to the WHOLE pool when nothing is eligible.
        // If the political filter ran as a later tier instead of on the input pool, this player — who
        // has seen everything — would be handed the tagged book by that fallback.
        List<PoolBook> pool = List.of(politicalBook(1, EN, 9), book(2, EN, 1));
        PlayerContext seenEverything = new PlayerContext(EN, id -> true, id -> true, id -> 0, 0, 10, false, true);
        for (long seed = 0; seed < 200; seed++) {
            assertEquals(2, SharedBookSelector.select(pool, seenEverything, seed).orElseThrow().id());
        }
    }

    @Test
    @DisplayName("REGRESSION: the language fallback must not resurrect a filtered-out book either")
    void languageFallbackCannotResurrectTaggedBooks() {
        // Only the tagged book is in the player's language, so the language bucket empties and the chain
        // relaxes to out-of-language books. The tagged one must still not come back.
        List<PoolBook> pool = List.of(politicalBook(1, EN, 9), book(2, "ja_jp", 1));
        for (long seed = 0; seed < 200; seed++) {
            assertEquals(2, SharedBookSelector.select(pool, filteringPlayer(), seed).orElseThrow().id(),
                "an out-of-language book beats a filtered-out one");
        }
    }

    @Test
    @DisplayName("the filter is per PLAYER: one snapshot, two players, different answers")
    void filterIsPerPlayerNotPerPool() {
        // The pool is a single shared snapshot on the server, so this is the case that would break if
        // filtering were done at fetch time instead of at selection.
        List<PoolBook> pool = List.of(politicalBook(1, EN, 5));
        assertEquals(1, SharedBookSelector.select(pool, freshPlayer(), 1L).orElseThrow().id());
        assertTrue(SharedBookSelector.select(pool, filteringPlayer(), 1L).isEmpty());
    }

    @Test
    @DisplayName("determinism: same (pool, ctx, seed) always yields the same pick")
    void deterministic() {
        List<PoolBook> pool = List.of(book(1, EN, 5), book(2, EN, 5), book(3, EN, 5));
        int first = SharedBookSelector.select(pool, freshPlayer(), 42L).orElseThrow().id();
        for (int i = 0; i < 20; i++) {
            assertEquals(first, SharedBookSelector.select(pool, freshPlayer(), 42L).orElseThrow().id());
        }
    }

    // ---- Kid mode ----

    /** An en_us KID-mode player, otherwise identical to {@link #freshPlayer()}. */
    private static PlayerContext freshKid() {
        return new PlayerContext(EN, id -> false, id -> false, id -> 0, 0, 10, true, false);
    }

    @Test
    @DisplayName("kid mode: only kid-safe books are ever picked")
    void kidModeFiltersToKidSafe() {
        List<PoolBook> pool = List.of(
                book(1, EN, 5, false),  // higher weight, but not kid-safe — must lose anyway
                book(2, EN, 0, true));
        for (long seed = 0; seed < 30; seed++) {
            assertEquals(2, SharedBookSelector.select(pool, freshKid(), seed).orElseThrow().id());
        }
        // the same pool in adult mode prefers the weight-5 book, proving the filter is what changed it
        assertEquals(1, SharedBookSelector.select(pool, freshPlayer(), 1L).orElseThrow().id());
    }

    @Test
    @DisplayName("kid mode: no kid-safe books yields NO pick — the caller falls back to a built-in book")
    void kidModeEmptyRatherThanRelaxing() {
        List<PoolBook> adultOnly = List.of(book(1, EN, 5, false), book(2, EN, 3, false));
        assertTrue(SharedBookSelector.select(adultOnly, freshKid(), 1L).isEmpty());
        // adult mode serves the same pool happily — the emptiness is the kid filter, not the pool
        assertTrue(SharedBookSelector.select(adultOnly, freshPlayer(), 1L).isPresent());
    }

    @Test
    @DisplayName("kid mode: the exhaustion relaxation cannot reintroduce a non-kid-safe book")
    void kidFilterSurvivesExhaustionRelaxation() {
        // Everything read AND served this life → step 1's relaxation reconsiders the WHOLE pool. That
        // relaxation must reconsider only the kid-safe books, which is why the kid filter runs first.
        PlayerContext seenEverything = new PlayerContext(EN, id -> true, id -> true, id -> 0, 0, 10, true, false);
        List<PoolBook> pool = List.of(book(1, EN, 5, false), book(2, EN, 0, true));
        for (long seed = 0; seed < 30; seed++) {
            assertEquals(2, SharedBookSelector.select(pool, seenEverything, seed).orElseThrow().id());
        }
    }

    @Test
    @DisplayName("kid mode: a wrong-language kid-safe book beats a native non-kid-safe one")
    void kidFilterOutranksLanguageBucket() {
        // Language is a hard bucket at step 2, but it only ever sees what step 0 left — so an English
        // player in Kid mode gets the French kid-safe book rather than the English adult one.
        List<PoolBook> pool = List.of(book(1, EN, 5, false), book(2, "fr_fr", 5, true));
        assertEquals(2, SharedBookSelector.select(pool, freshKid(), 1L).orElseThrow().id());
    }

    @Test
    @DisplayName("the 6-arg PlayerContext constructor still means adult mode, filter off")
    void legacyContextIsAdult() {
        PlayerContext legacy = new PlayerContext(EN, id -> false, id -> false, id -> 0, 0, 10);
        assertFalse(legacy.kidMode());
        assertFalse(legacy.politicalFilter());
    }
}
