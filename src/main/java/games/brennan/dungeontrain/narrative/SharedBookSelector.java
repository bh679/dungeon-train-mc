package games.brennan.dungeontrain.narrative;

import games.brennan.dungeontrain.narrative.SharedBookPool.PoolBook;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;

/**
 * Per-player selection of a community (player-written) book from the {@link SharedBookPool} snapshot,
 * replacing the uniform {@link SharedBookPool#rollShared} pick with a priority chain so the book a player
 * receives feels curated to them. Applied when a pending loot placeholder is resolved into a player's hand
 * (see {@code NarrativeBookEvents}); the world-level "does a shared book appear at all" taper is unchanged.
 *
 * <h3>Priority chain (design model A)</h3>
 * <ol>
 *   <li><b>Eligible</b> — a book already served this life is skipped, UNLESS it is still unread AND was
 *       served at least {@code repeatSeconds} ago: picking a book up counts as reading it until then. If
 *       that leaves NOTHING, the dedup is relaxed and the whole pool is reconsidered — see
 *       "Exhaustion" below.</li>
 *   <li><b>Language bucket</b> (hard) — books available in the player's language ({@link Origin#MINE} +
 *       {@link Origin#TRANSLATED}) are fully drained before any {@link Origin#OTHER} book.</li>
 *   <li><b>Unread-first</b> (soft) — within the chosen bucket, prefer books the player hasn't read.</li>
 *   <li><b>Weight tier</b> (hard) — keep only the top {@code effectiveWeight} group, where
 *       {@code effectiveWeight = weight - (origin==TRANSLATED ? 1 : 0)}.</li>
 *   <li><b>Random</b> — seeded tiebreak within the surviving group.</li>
 * </ol>
 *
 * <h3>Division of labour with the relay</h3>
 * <p>The relay already tiers by curation weight across the WHOLE approved pool and returns only its
 * highest tier, so within one snapshot {@code weight} is normally uniform and step 4 degenerates to
 * exactly "a native book edges out a translated one" — which is precisely the translated −1 rule. The
 * relay also family-scopes the pool, so {@link Origin#OTHER} books normally only appear via its English
 * fallback. What the relay cannot do is the PER-PLAYER part — dedup, unread, and the timed repeat —
 * which is why those live here.</p>
 *
 * <h3>Exhaustion — when a life has seen everything</h3>
 * <p>The no-duplicates-per-life rule is a PREFERENCE, not a hard gate. When every servable book has
 * already been served this life, the dedup is relaxed and the full pool is reconsidered rather than
 * returning nothing. This matters because the caller bakes a built-in mod book as the placeholder: a
 * "no pick" answer does not mean "no book", it means the player silently gets MOD content out of a slot
 * whose contract is PLAYER writing. Repeating a community book is the better failure. Consequently
 * {@link #select} returns empty only for a genuinely empty pool — i.e. the relay is unreachable or has
 * no approved books, the two cases where a built-in fallback is actually correct.</p>
 *
 * <p>Pure and side-effect-free: the caller supplies the player's state, so this is unit-testable without
 * a live server. Recording a pick as "served" is the caller's job.</p>
 */
public final class SharedBookSelector {

    private SharedBookSelector() {}

    /**
     * A book's language relationship to one particular player, derived at selection time from the book's
     * stored {@code lang} and that player's locale — NOT a stored field, because a single shared pool
     * snapshot serves every player and the answer differs per player.
     */
    public enum Origin {
        /** Authored in the player's language family. */
        MINE,
        /**
         * Authored in another language but available translated into the player's.
         *
         * <p><b>Currently dormant:</b> the relay stores a translation for some books but does not expose
         * translation availability on {@code /books/pool}, so {@link #originOf} never returns this today.
         * The −1 weight penalty and the bucket placement are implemented and unit-tested, ready for when
         * the relay surfaces it.</p>
         */
        TRANSLATED,
        /** Neither authored in nor translated into the player's language — last-resort fallback. */
        OTHER
    }

    /**
     * The per-player facts the chain needs, passed in so selection stays pure and testable.
     *
     * @param playerLang      the player's raw client locale (e.g. {@code "en_us"}); blank/null is treated
     *                        as English by {@link LanguageFamily}
     * @param hasRead         whether the player has ever read the book with this relay id (across lives)
     * @param wasServed       whether the player has already been served this id this life
     * @param servedAt        for an already-served id, when it was served, in seconds
     * @param nowSeconds      the current time on the same clock as {@code servedAt}
     * @param repeatSeconds   how long ago a served-but-unread book must have been served to become
     *                        eligible again
     * @param kidMode         whether THIS player is in Kid mode. Per-player rather than per-world on
     *                        purpose: the pool snapshot is shared by everyone on a server, so a child
     *                        playing on an adult's world is protected here rather than at fetch time.
     * @param politicalFilter whether this player asked not to be served content the relay tagged as
     *                        politically sensitive (mirrored server-side from their client — see
     *                        {@link games.brennan.dungeontrain.event.PoliticalFilterMirror}). Per
     *                        player for the same reason {@code kidMode} is.
     * @param isOwn           whether a book was written by THIS player. Drives the English mix-in only
     *                        (see {@link #select(List, List, PlayerContext, long)}); own books are
     *                        otherwise ordinary candidates.
     * @param readingFamilies the language families this player reads, each with its weight (1+), the
     *                        game language's family first. Every one of them counts as "my language";
     *                        with more than one, each pick's family is rolled by weight — see
     *                        {@link #byWeightedFamily}. Null/empty means just {@code playerLang}'s family,
     *                        which is exactly the single-language behaviour.
     * @param named           whether the player has seen this book's name on a chiseled bookshelf this life.
     *                        Such a book is never chosen again that life, even when nothing else is left.
     */
    public record PlayerContext(String playerLang,
                                IntPredicate hasRead,
                                IntPredicate wasServed,
                                IntUnaryOperator servedAt,
                                int nowSeconds,
                                int repeatSeconds,
                                boolean kidMode,
                                boolean politicalFilter,
                                Predicate<PoolBook> isOwn,
                                Map<String, Integer> readingFamilies,
                                IntPredicate named) {

        public PlayerContext {
            readingFamilies = normaliseFamilies(playerLang, readingFamilies);
        }

        /** The same player with a different idea of what they were served. */
        PlayerContext withServed(IntPredicate served) {
            return new PlayerContext(playerLang, hasRead, served, servedAt, nowSeconds, repeatSeconds,
                    kidMode, politicalFilter, isOwn, readingFamilies, named);
        }

        /** Context for a player who has seen no book's name on a shelf. */
        public PlayerContext(String playerLang,
                             IntPredicate hasRead,
                             IntPredicate wasServed,
                             IntUnaryOperator servedAt,
                             int nowSeconds,
                             int repeatSeconds,
                             boolean kidMode,
                             boolean politicalFilter,
                             Predicate<PoolBook> isOwn,
                             Map<String, Integer> readingFamilies) {
            this(playerLang, hasRead, wasServed, servedAt, nowSeconds, repeatSeconds,
                    kidMode, politicalFilter, isOwn, readingFamilies, id -> false);
        }

        /** Context for a player who reads only their game language. */
        public PlayerContext(String playerLang,
                             IntPredicate hasRead,
                             IntPredicate wasServed,
                             IntUnaryOperator servedAt,
                             int nowSeconds,
                             int repeatSeconds,
                             boolean kidMode,
                             boolean politicalFilter,
                             Predicate<PoolBook> isOwn) {
            this(playerLang, hasRead, wasServed, servedAt, nowSeconds, repeatSeconds,
                    kidMode, politicalFilter, isOwn, null);
        }

        /** Context with no own-book knowledge — every book counts as somebody else's. */
        public PlayerContext(String playerLang,
                             IntPredicate hasRead,
                             IntPredicate wasServed,
                             IntUnaryOperator servedAt,
                             int nowSeconds,
                             int repeatSeconds,
                             boolean kidMode,
                             boolean politicalFilter) {
            this(playerLang, hasRead, wasServed, servedAt, nowSeconds, repeatSeconds,
                    kidMode, politicalFilter, b -> false);
        }

        /** Unfiltered context — the shape every call site had before either content filter existed. */
        public PlayerContext(String playerLang,
                             IntPredicate hasRead,
                             IntPredicate wasServed,
                             IntUnaryOperator servedAt,
                             int nowSeconds,
                             int repeatSeconds) {
            this(playerLang, hasRead, wasServed, servedAt, nowSeconds, repeatSeconds, false, false);
        }
    }

    /**
     * Choose a book for the player from {@code pool}, or empty if nothing is eligible (e.g. every book is
     * served this life and none is due a repeat). Deterministic for a given
     * {@code (pool, ctx, seed)}.
     */
    public static Optional<PoolBook> select(List<PoolBook> pool, PlayerContext ctx, long seed) {
        return select(pool, null, List.of(), ctx, seed);
    }

    /**
     * {@link #select(List, String, List, PlayerContext, int, long)} for a context that also counts books held
     * back on shelves as served. When that leaves only a book the player already had ({@code hadThisLife}),
     * the held-back ones are let in first: a second copy of a book on a shelf beats repeating one just taken.
     */
    static Optional<PoolBook> selectSparingRepeats(List<PoolBook> pool, String fallbackFamily,
                                                   List<PoolBook> fallbackPool, PlayerContext ctx,
                                                   int languageLeft, IntPredicate hadThisLife, long seed) {
        Optional<PoolBook> chosen = select(pool, fallbackFamily, fallbackPool, ctx, languageLeft, seed);
        if (chosen.isEmpty() || !hadThisLife.test(chosen.get().id())) return chosen;
        return select(pool, fallbackFamily, fallbackPool, ctx.withServed(hadThisLife), languageLeft, seed);
    }

    /**
     * {@link #select(List, PlayerContext, long)} with a fallback-language window to mix in.
     *
     * <h3>Fallback-language mix</h3>
     * <p>As a player runs out of unread books in their own language, books from {@code fallbackFamily}
     * (English for a non-English player, the biggest other language for an English one) fade in. It
     * depends only on how many unread in-language books by OTHER writers are {@code left} — never on how
     * much the player has written: with {@link #FADE_START_BOOKS} or more left nothing changes; below
     * that, {@link #fallbackShare} of picks come from the fallback, reaching all of them at none left.
     * While the mix is active a player's own unread books are capped at {@link #OWN_PICK_PERCENT}% of
     * picks. Nothing servable in the fallback, or no fallback family → the ordinary chain, unchanged.</p>
     *
     * <h3>Reading languages</h3>
     * <p>A player may read several languages ({@link PlayerContext#readingFamilies}). All of them count
     * as "my language" — for the bucket, for "left" in the fade, and the fallback is never one of them —
     * and once the chain has narrowed to its candidates, {@link #byWeightedFamily} rolls which of those
     * languages this pick comes from, in proportion to their weights.</p>
     */
    public static Optional<PoolBook> select(List<PoolBook> pool, String fallbackFamily,
                                            List<PoolBook> fallbackPool, PlayerContext ctx, long seed) {
        return select(pool, fallbackFamily, fallbackPool, ctx, 0, seed);
    }

    /**
     * {@link #select(List, String, List, PlayerContext, long)} knowing how much of the player's language
     * lies beyond {@code pool}. The pool is only the part loaded so far, so the fade runs on the larger of
     * what it still holds and {@code languageLeft} — see {@link BookSupply#left}.
     *
     * @param languageLeft unread books left in the player's whole language, or 0 to judge by the pool alone
     */
    public static Optional<PoolBook> select(List<PoolBook> pool, String fallbackFamily,
                                            List<PoolBook> fallbackPool, PlayerContext ctx,
                                            int languageLeft, long seed) {
        if (pool == null || pool.isEmpty()) return Optional.empty();

        // 0. The two hard per-player content filters, BEFORE anything else. Applied to the input pool
        // rather than as one more preference tier, because every later step is allowed to relax back
        // toward the wider set it was given — step 1's exhaustion fallback reconsiders `pool` wholesale,
        // which would hand back the very books this player asked not to see. Filtering here means they
        // are never in the set any fallback can reach. An empty result is a legitimate answer: the
        // caller falls back to a built-in book, which is the right outcome for both filters — better mod
        // content than an unjudged stranger's writing, or content the player opted out of.
        pool = contentFiltered(pool, ctx);
        if (pool.isEmpty()) return Optional.empty();

        // 1. Eligibility — drop books already served this life unless unread and due a repeat.
        List<PoolBook> eligible = eligibleOrAll(pool, ctx);

        List<PoolBook> pool3;
        List<PoolBook> fallback = servableFallback(pool, fallbackFamily, fallbackPool, ctx);
        List<PoolBook> othersUnread = othersUnread(eligible, ctx);
        double share = fallbackShare(Math.max(languageLeft, othersUnread.size()), fallbackFamily, ctx);
        if (share > 0 && !fallback.isEmpty()) {
            // Fallback-language mix — see the method javadoc.
            List<PoolBook> ownUnread = filter(eligible, b -> originOf(b, ctx) != Origin.OTHER
                    && ctx.isOwn().test(b) && !ctx.hasRead().test(b.id()));
            if (!ownUnread.isEmpty() && unitRoll(seed ^ COIN_SALT) * 100 < OWN_PICK_PERCENT) {
                pool3 = ownUnread;
            } else if (othersUnread.isEmpty() || unitRoll(seed ^ FADE_SALT) < share) {
                pool3 = fallback;
            } else {
                pool3 = othersUnread;
            }
        } else {
            // 2. Language bucket (hard) — {MINE, TRANSLATED} drained before OTHER.
            List<PoolBook> inLanguage = filter(eligible, b -> originOf(b, ctx) != Origin.OTHER);
            List<PoolBook> tier = inLanguage.isEmpty() ? eligible : inLanguage;

            // 3. Unread-first (soft) — prefer unread within the tier, else fall back to the whole tier.
            List<PoolBook> unread = filter(tier, b -> !ctx.hasRead().test(b.id()));
            pool3 = unread.isEmpty() ? tier : unread;
        }

        // 3b. Reading languages — with several, roll which one this pick comes from, by weight.
        pool3 = byWeightedFamily(pool3, ctx, seed);

        // 4. Weight tier (hard). With nothing fresh left, the longest-ago pickup instead: by weight, the
        // same top book would come back on every pick.
        List<PoolBook> finalists = pool3.stream().noneMatch(b -> isEligible(b, ctx))
                ? servedLongestAgo(pool3, ctx) : topWeight(pool3, ctx);

        // 5. Seeded random tiebreak.
        int index = (int) Long.remainderUnsigned(mix(seed), finalists.size());
        return Optional.of(finalists.get(index));
    }

    /**
     * This book's language relationship to the player: same family → {@link Origin#MINE}, else
     * {@link Origin#OTHER}. {@link Origin#TRANSLATED} is not yet reachable — see its javadoc.
     */
    static Origin originOf(PoolBook book, PlayerContext ctx) {
        return ctx.readingFamilies().containsKey(LanguageFamily.of(book.lang())) ? Origin.MINE : Origin.OTHER;
    }

    /**
     * The game language's family first (weight from {@code families} if listed there, else 1), then every
     * other listed family with a weight of at least 1. Immutable; order kept.
     */
    static Map<String, Integer> normaliseFamilies(String playerLang, Map<String, Integer> families) {
        String own = LanguageFamily.of(playerLang);
        Map<String, Integer> out = new LinkedHashMap<>();
        int ownWeight = families == null ? 1 : Math.max(1, families.getOrDefault(own, 1));
        out.put(own, ownWeight);
        if (families != null) {
            for (Map.Entry<String, Integer> e : families.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                out.putIfAbsent(LanguageFamily.of(e.getKey()), Math.max(1, e.getValue()));
            }
        }
        return Collections.unmodifiableMap(out);
    }

    /**
     * For a player reading several languages: roll one of the reading families present in {@code in},
     * each with probability weight / (sum of the weights of the families present), and keep only that
     * family's books. A family with nothing left in {@code in} is simply not in the roll, so its share
     * goes to the others. Books outside the reading families are never in the roll; a list with fewer
     * than two reading families present comes back unchanged — so a single-language player is unaffected.
     */
    static List<PoolBook> byWeightedFamily(List<PoolBook> in, PlayerContext ctx, long seed) {
        Map<String, Integer> reading = ctx.readingFamilies();
        if (reading.size() < 2) return in;
        Map<String, List<PoolBook>> present = new LinkedHashMap<>();
        for (String family : reading.keySet()) present.put(family, new ArrayList<>());
        for (PoolBook b : in) {
            List<PoolBook> bucket = present.get(LanguageFamily.of(b.lang()));
            if (bucket != null) bucket.add(b);
        }
        present.values().removeIf(List::isEmpty);
        if (present.size() < 2) return in;
        int total = 0;
        for (String family : present.keySet()) total += reading.get(family);
        double roll = unitRoll(seed ^ LANGUAGE_SALT) * total;
        for (Map.Entry<String, List<PoolBook>> e : present.entrySet()) {
            roll -= reading.get(e.getKey());
            if (roll < 0) return e.getValue();
        }
        return in; // unreachable — the roll is below the total
    }

    /** {@code weight}, docked 1 for a translated book so a native book of equal raw weight ranks above it. */
    static int effectiveWeight(PoolBook b, PlayerContext ctx) {
        return b.weight() - (originOf(b, ctx) == Origin.TRANSLATED ? 1 : 0);
    }

    /**
     * Authorship by display name, case-insensitive; a blank name or author never matches. The sign-book
     * mixin submits the signer's name as the author and names are unique, so a match is authorship.
     */
    public static Predicate<PoolBook> isOwnBy(String playerName) {
        if (playerName == null || playerName.isBlank()) return b -> false;
        return b -> b.author() != null && b.author().equalsIgnoreCase(playerName);
    }

    /**
     * The fallback language starts fading in once fewer than this many unread in-language books by other
     * writers are left, and serves every pick at none left.
     */
    public static final int FADE_START_BOOKS = 10;

    /** Once mixing, the percentage chance a pick is one of the player's own books; the rest is the fallback language. */
    public static final int OWN_PICK_PERCENT = 5;

    /** Salt for the own-vs-fallback roll, so it is independent of the index pick drawn from the same seed. */
    private static final long COIN_SALT = 0x454e474c495348L; // "ENGLISH"

    /** Salt for the fade roll — independent of the own roll and the index pick. */
    private static final long FADE_SALT = 0x46414445L; // "FADE"

    /** Salt for the reading-language roll — independent of the other rolls and the index pick. */
    private static final long LANGUAGE_SALT = 0x4c414e4755414745L; // "LANGUAGE"

    /**
     * Whether a pickup by this player is in the fade (fallback share above zero) but has nothing in the
     * fallback window to mix in — i.e. whether fetching {@code fallbackFamily}'s window would actually help. The caller
     * uses it to fetch lazily.
     */
    public static boolean needsFallbackFetch(List<PoolBook> pool, String fallbackFamily,
                                             List<PoolBook> fallbackPool, PlayerContext ctx) {
        return needsFallbackFetch(pool, fallbackFamily, fallbackPool, ctx, 0);
    }

    /** As above, with {@code languageLeft} as in {@link #select(List, String, List, PlayerContext, int, long)}. */
    public static boolean needsFallbackFetch(List<PoolBook> pool, String fallbackFamily,
                                             List<PoolBook> fallbackPool, PlayerContext ctx, int languageLeft) {
        if (pool == null || pool.isEmpty()) return false;
        List<PoolBook> filtered = contentFiltered(pool, ctx);
        if (filtered.isEmpty()) return false;
        int left = Math.max(languageLeft, othersUnread(eligibleOrAll(filtered, ctx), ctx).size());
        return fallbackShare(left, fallbackFamily, ctx) > 0
                && servableFallback(filtered, fallbackFamily, fallbackPool, ctx).isEmpty();
    }

    /** Books in {@code pool} this player could be given fresh: theirs to read, by others, unread, not handed out. */
    static int usable(List<PoolBook> pool, PlayerContext ctx) {
        return othersUnread(filter(contentFiltered(pool, ctx), b -> isEligible(b, ctx)), ctx).size();
    }

    /** Whether {@code pool} holds any book in a language this player reads. */
    static boolean holdsReadingLanguage(List<PoolBook> pool, PlayerContext ctx) {
        for (PoolBook b : pool) if (originOf(b, ctx) != Origin.OTHER) return true;
        return false;
    }

    /**
     * Whether {@code family}'s window holds nothing this player could be served from it — no unread
     * book in that family by somebody else that passes their content filters and per-life eligibility.
     * The caller fetches the window's next page when this is true.
     */
    public static boolean needsFamilyFetch(List<PoolBook> window, String family, PlayerContext ctx) {
        if (family == null) return false;
        if (window == null || window.isEmpty()) return true;
        for (PoolBook b : contentFiltered(window, ctx)) {
            if (LanguageFamily.of(b.lang()).equals(family) && !ctx.isOwn().test(b)
                    && !ctx.hasRead().test(b.id()) && isEligible(b, ctx)) {
                return false;
            }
        }
        return true;
    }

    /** {@code main} followed by every window's books not already in it (first copy of an id wins). */
    public static List<PoolBook> withWindows(List<PoolBook> main, List<List<PoolBook>> windows) {
        if (windows == null || windows.isEmpty()) return main;
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        List<PoolBook> out = new ArrayList<>();
        for (PoolBook b : main) if (seen.add(b.id())) out.add(b);
        for (List<PoolBook> w : windows) {
            for (PoolBook b : w) if (seen.add(b.id())) out.add(b);
        }
        return out;
    }

    /** The hard filters: kid, political, and books whose name this player already saw on a shelf. */
    private static List<PoolBook> contentFiltered(List<PoolBook> in, PlayerContext ctx) {
        List<PoolBook> out = filter(in, b -> !ctx.named().test(b.id()));
        if (ctx.kidMode()) out = filter(out, PoolBook::kidSafe);
        if (ctx.politicalFilter()) out = filter(out, b -> !b.political());
        return out;
    }

    /**
     * Books not yet served this life (or due a timed repeat). RELAXATION: no-duplicates-per-life
     * is a PREFERENCE, not a hard gate. Once a life has seen the whole servable pool, honouring it
     * strictly would leave the caller with nothing and a random_playerbook slot would silently degrade
     * to a built-in book — but that slot's contract is to serve PLAYER writing. Re-showing a community
     * book the player already got beats handing them mod content, so on exhaustion the entire pool is
     * reconsidered. The built-in fallback is then reserved for the only cases that truly warrant it:
     * the relay being unreachable or having no books at all, which the caller checks first.
     */
    private static List<PoolBook> eligibleOrAll(List<PoolBook> pool, PlayerContext ctx) {
        List<PoolBook> eligible = filter(pool, b -> isEligible(b, ctx));
        return eligible.isEmpty() ? pool : eligible;
    }

    /** Unread in-language books by OTHER writers in {@code eligible} — what is "left" in the player's language. */
    private static List<PoolBook> othersUnread(List<PoolBook> eligible, PlayerContext ctx) {
        return filter(eligible, b -> originOf(b, ctx) != Origin.OTHER
                && !ctx.isOwn().test(b) && !ctx.hasRead().test(b.id()));
    }

    /**
     * Share of picks taken from the fallback language with {@code left} unread in-language books by
     * other writers: 0 at {@link #FADE_START_BOOKS} or more, rising linearly to 1 at none. 0 when there
     * is no fallback family, or it is the player's own.
     */
    static double fallbackShare(int left, String fallbackFamily, PlayerContext ctx) {
        if (fallbackFamily == null || ctx.readingFamilies().containsKey(fallbackFamily)) return 0;
        if (left >= FADE_START_BOOKS) return 0;
        return (double) (FADE_START_BOOKS - Math.max(0, left)) / FADE_START_BOOKS;
    }

    /**
     * Unread books in {@code family} from {@code fallbackPool} this player may be served: same hard
     * content filters and per-life eligibility as the main pool, not their own, and not already in the
     * main pool (the relay's English fallback can put the same ids in both).
     */
    private static List<PoolBook> servableFallback(List<PoolBook> pool, String family,
                                                   List<PoolBook> fallbackPool, PlayerContext ctx) {
        if (family == null || fallbackPool == null || fallbackPool.isEmpty()) return List.of();
        java.util.Set<Integer> inMain = new java.util.HashSet<>();
        for (PoolBook b : pool) inMain.add(b.id());
        return filter(contentFiltered(fallbackPool, ctx), b -> !inMain.contains(b.id())
                && LanguageFamily.of(b.lang()).equals(family)
                && !ctx.isOwn().test(b)
                && !ctx.hasRead().test(b.id())
                && isEligible(b, ctx));
    }

    /** A uniform value in [0, 1) from {@code seed}. */
    private static double unitRoll(long seed) {
        return (mix(seed) >>> 11) * 0x1.0p-53;
    }

    /** A book is eligible unless served this life — then only if still unread AND served long enough ago. */
    private static boolean isEligible(PoolBook b, PlayerContext ctx) {
        if (!ctx.wasServed().test(b.id())) return true;
        if (ctx.hasRead().test(b.id())) return false;
        return ctx.nowSeconds() - ctx.servedAt().applyAsInt(b.id()) >= ctx.repeatSeconds();
    }

    private static List<PoolBook> topWeight(List<PoolBook> in, PlayerContext ctx) {
        int top = in.stream().mapToInt(b -> effectiveWeight(b, ctx)).max().orElseThrow();
        return filter(in, b -> effectiveWeight(b, ctx) == top);
    }

    private static List<PoolBook> servedLongestAgo(List<PoolBook> in, PlayerContext ctx) {
        int oldest = in.stream().mapToInt(b -> ctx.servedAt().applyAsInt(b.id())).min().orElseThrow();
        return filter(in, b -> ctx.servedAt().applyAsInt(b.id()) == oldest);
    }

    private static List<PoolBook> filter(List<PoolBook> in, Predicate<PoolBook> keep) {
        List<PoolBook> out = new ArrayList<>();
        for (PoolBook b : in) {
            if (keep.test(b)) out.add(b);
        }
        return out;
    }

    /**
     * Favourite Author's tier, asked before {@link #select}: with probability {@code share} (rolled from
     * {@code seed}), an unread book from {@code followed} (active followed authors' catalogues). The
     * kid / political filters, the per-life eligibility and the player's own books still apply, and only
     * UNREAD books count: with none left the answer is empty and the normal pick runs.
     */
    public static Optional<PoolBook> selectFollowed(List<PoolBook> followed, double share, PlayerContext ctx, long seed) {
        if (followed.isEmpty() || share <= 0 || unitRoll(seed ^ FOLLOW_SALT) >= share) return Optional.empty();
        List<PoolBook> left = filter(contentFiltered(followed, ctx),
            b -> !b.isWithheld() && isEligible(b, ctx) && !ctx.isOwn().test(b) && !ctx.hasRead().test(b.id()));
        if (left.isEmpty()) return Optional.empty();
        return Optional.of(left.get((int) Long.remainderUnsigned(mix(seed), left.size())));
    }

    /** Keeps the follow roll independent of the pick index drawn from the same seed. */
    private static final long FOLLOW_SALT = 0x464F4C4C4F57L; // "FOLLOW"

    /** Splittable-mix so a raw seed spreads uniformly across the surviving group index (matches SharedBookPool). */
    private static long mix(long seed) {
        long state = seed ^ 0x53454c454354L; // "SELECT"
        state = (state ^ (state >>> 30)) * 0xBF58476D1CE4E5B9L;
        state = (state ^ (state >>> 27)) * 0x94D049BB133111EBL;
        state = state ^ (state >>> 31);
        return state;
    }
}
