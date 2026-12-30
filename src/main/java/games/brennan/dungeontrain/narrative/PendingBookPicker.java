package games.brennan.dungeontrain.narrative;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.PoliticalFilterMirror;
import games.brennan.dungeontrain.event.ReadingLanguagesMirror;
import games.brennan.dungeontrain.event.SharedBookGate;
import games.brennan.dungeontrain.event.SharedBookReadMirror;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.function.IntPredicate;

/**
 * Chooses the community book a pending stand-in becomes, and makes a chosen book a player's own.
 *
 * <p>Two steps, because a chiseled bookshelf needs them apart: {@link #pick} chooses a book for a
 * player without recording anything, so a shelf can show it ({@link ShelfBookLoader}); {@link #claim}
 * records it as found once a player really has it. A pickup from a chest, pot or drop does both at
 * once ({@link #resolvePending}).</p>
 */
public final class PendingBookPicker {

    private static final Logger LOGGER = LogUtils.getLogger();

    private PendingBookPicker() {}

    /**
     * Minimum gap between exhausted-window pool refreshes fired from {@link #pick}. Long
     * enough that a completed nothing-new refresh stops blocking resolution (the selector relaxes to
     * a repeat instead), short enough that a genuinely fresh relay tier is picked up promptly.
     */
    private static final long EXHAUSTED_REFRESH_RETRY_MS = 10_000;

    /** Last time an exhausted-window refresh was fired (server thread only). */
    private static long lastExhaustedRefreshMs = 0;

    /**
     * Claim the right to fire an exhausted-window refresh, at most once per
     * {@link #EXHAUSTED_REFRESH_RETRY_MS}. Returns whether the caller may fetch.
     *
     * <p>BOTH exhausted-window refreshes go through this — the pre-select one that decides whether to
     * defer, and the post-serve prefetch. The prefetch used to be ungated, so once a player's window
     * was exhausted it fired a relay request on essentially every book pickup (only
     * {@link SharedBookPool#refreshAsync}'s in-flight flag held it back), every one of them returning
     * nothing new. That is not an edge case for the players it hits hardest: the snapshot is
     * language-scoped, so a non-English player draws from a much smaller set and lives in the
     * exhausted state.</p>
     *
     * <p>The budget is deliberately GLOBAL rather than per player: the pool snapshot is world-shared,
     * so two players exhausting it want the same single fetch, not one each.</p>
     *
     * <p>Package-private and clock-injected so the throttle can be tested without a server.</p>
     */
    static boolean claimRefreshSlot(long now) {
        if (now - lastExhaustedRefreshMs <= EXHAUSTED_REFRESH_RETRY_MS) return false;
        lastExhaustedRefreshMs = now;
        return true;
    }

    /**
     * Last fetch per {@link FallbackBookPool} family, each on its own budget so neither the main window
     * nor another language's window competes with it.
     */
    private static final java.util.Map<String, Long> LAST_FALLBACK_REFRESH_MS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** {@link #claimRefreshSlot}'s twin for one {@link FallbackBookPool} family, same interval. */
    static boolean claimFallbackRefreshSlot(String family, long now) {
        if (family == null) return false;
        boolean[] claimed = {false};
        LAST_FALLBACK_REFRESH_MS.compute(family, (f, last) -> {
            if (last != null && now - last <= EXHAUSTED_REFRESH_RETRY_MS) return last;
            claimed[0] = true;
            return now;
        });
        return claimed[0];
    }


    /**
     * The {@link FallbackBookPool} window of each of this player's reading languages that the host's
     * window doesn't cover, fetching the next page of any with nothing left for them. {@code null} when
     * the pickup should wait for a fresh page of a used-up window that is already on its way. Languages the relay has no
     * books in are skipped — it would answer with English.
     */
    private static List<List<SharedBookPool.PoolBook>> readingWindows(ServerPlayer player,
            SharedBookSelector.PlayerContext ctx, boolean kidSafeFetch, long now) {
        BookLanguages.refreshIfStale(kidSafeFetch, now);
        String hostFamily = LanguageFamily.of(WorldLanguage.hostLocale(player.getServer()));
        List<List<SharedBookPool.PoolBook>> windows = new java.util.ArrayList<>();
        for (String family : ctx.readingFamilies().keySet()) {
            if (family.equals(hostFamily) || BookLanguages.knownEmpty(family)) continue;
            List<SharedBookPool.PoolBook> window = FallbackBookPool.snapshot(family);
            // Nothing left for them in this language — fetch its next page and wait for it (as the main
            // window does), or every pickup until it lands would go to the other languages. A fetch that
            // brought new books may be repeated at once (a burst of pickups can use a page up within
            // seconds); once one brings nothing, the per-family throttle lets pickups through instead.
            if (SharedBookSelector.needsFamilyFetch(window, family, ctx)) {
                if (FallbackBookPool.isInFlight(family)) return null;
                if (claimFallbackRefreshSlot(family, now) || FallbackBookPool.lastFetchWasProductive(family)) {
                    FallbackBookPool.refreshAsync(family,
                            WorldLanguage.hostUuidConsented(player.getServer()), kidSafeFetch);
                    if (FallbackBookPool.isInFlight(family)) return null;
                }
            }
            windows.add(window);
        }
        return windows;
    }

    /**
     * A pickup in an inventory: turn the pending stand-in {@code stack} into a community book chosen
     * for {@code player} and record it as found. Returns {@code false} (leaving the marker for a later
     * retry) when discovery is off or the relay pool is empty/unreachable — the only cases where
     * keeping the built-in fallback is correct.
     */
    static boolean resolvePending(ServerPlayer player, ItemStack stack) {
        // Off a chiseled bookshelf: the book is already chosen and showing. It becomes this player's as
        // it is, unless it breaks their Kid mode or political filter (the shelf may have chosen it for
        // somebody else), in which case it goes back to a stand-in and is chosen again below.
        Optional<ShelfPickTag.Pick> shelf = ShelfPickTag.read(stack);
        if (shelf.isPresent()) {
            ShelfPickTag.Pick shown = shelf.get();
            if (SharedBookGate.canDiscover() && ShelfPickTag.suits(shown,
                    ContentModeMirror.isKid(player), PoliticalFilterMirror.isEnabled(player))) {
                claim(player, stack, shown.id(), shown.authorToken(), shown.author());
                return true;
            }
            putBackStandIn(stack);
        }
        Optional<SharedBookPool.PoolBook> chosen = pick(player, stack, ShelfBookLoader::isShown);
        if (chosen.isEmpty()) return false;
        SharedBookPool.PoolBook book = chosen.get();
        writeContent(stack, book);
        claim(player, stack, book.id(), book.authorToken(), book.author());

        // Serving that book may have just drained the window — pull the next tier now so the NEXT pickup
        // already has fresh content waiting (the pre-select guard in pick then has nothing to wait for).
        // Throttled on the SAME budget as that guard: ungated, this fired once per pickup for as long
        // as the window stayed exhausted. See claimRefreshSlot.
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        if (windowExhaustedFor(run::wasServed) && claimRefreshSlot(System.currentTimeMillis())) {
            SharedBookPool.refreshAsync(WorldLanguage.hostLocale(player.getServer()),
                    WorldLanguage.hostUuidConsented(player.getServer()),
                    WorldLanguage.hostFetchesKidSafeBooks(player.getServer()));
        }
        return true;
    }

    /**
     * Choose a community book for {@code player}, recording nothing. Empty when discovery is off, the
     * pool is empty/unreachable, or a fresh window is on its way (callers retry).
     *
     * @param seedStack the stack the book is for — only its identity is used, to vary the seed
     * @param heldBack  book ids to treat as already served: the ones showing on loaded shelves. Like
     *                  any served book they come back once nothing else is left.
     */
    static Optional<SharedBookPool.PoolBook> pick(ServerPlayer player, ItemStack seedStack, IntPredicate heldBack) {
        if (!SharedBookGate.canDiscover()) return Optional.empty();
        MinecraftServer server = player.getServer();
        ServerLevel ow = server == null ? null : server.overworld();
        if (ow == null) return Optional.empty();
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        java.util.UUID uuid = player.getUUID();
        IntPredicate served = id -> run.wasServed(id) || heldBack.test(id);

        if (SharedBookPool.isEmpty()) return Optional.empty();

        // Window exhausted for this player? Pull the relay's next weight tier BEFORE selecting, and if
        // that fetch is in flight, defer rather than resolving — otherwise the selector can only relax
        // and re-serve a book they just had, which is precisely the repeat we are trying to avoid. The
        // 1s inventory sweep retries, so the book resolves a moment later out of the FRESH window.
        // A failed/unreachable fetch clears the in-flight flag, so this can never wedge: the next sweep
        // falls through and serves a repeat rather than leaving a built-in book forever.
        if (windowExhaustedFor(served)) {
            // Defer only while a fresh window is genuinely on its way. Refresh at most once per
            // EXHAUSTED_REFRESH_RETRY_MS: when a COMPLETED refresh brought nothing new (a small or
            // fully-served pool — the relay has no fresh tier to give), fall through so the selector
            // can relax to a repeat. Previously this re-fired a fetch and deferred on EVERY sweep,
            // wedging pending placeholders forever as unburnable built-in books once the whole pool
            // had been served (observed against a 3-book test pool).
            if (SharedBookPool.isRefreshInFlight()) return Optional.empty();
            if (claimRefreshSlot(System.currentTimeMillis())) {
                SharedBookPool.refreshAsync(WorldLanguage.hostLocale(server),
                        WorldLanguage.hostUuidConsented(server),
                        WorldLanguage.hostFetchesKidSafeBooks(server));
                if (SharedBookPool.isRefreshInFlight()) return Optional.empty();
            }
            // Recent refresh already completed with nothing new — fall through; selector relaxes.
        }
        int nowSeconds = clockSeconds();
        SharedBookSelector.PlayerContext ctx = new SharedBookSelector.PlayerContext(
            // THIS holder's locale, not the world/host language: the pool is host-scoped at fetch time,
            // but which of those books count as "my language" is per-player.
            WorldInfoReporter.clientLanguage(player),
            // GLOBAL read history: the client's cross-world read set, login-synced into the per-player
            // server mirror (SharedBookReadMirror). Replaces the retired per-world NarrativeProgressData
            // set, so a book read in another world still reads as "read" here. This is the fallback for
            // unread-first; the relay's &uuid= pool personalisation is the primary global signal.
            id -> SharedBookReadMirror.has(player, id),
            served,
            // A held-back book was never served: "just now", so the timed repeat never frees it.
            id -> { Integer at = run.servedAtSeconds(id); return at == null ? nowSeconds : at; },
            nowSeconds,
            DungeonTrainConfig.getSharedBookRepeatMinutes() * 60,
            // THIS holder's mode, not the host's — the snapshot is world-shared, so a child on an
            // adult's server is filtered down to kid-safe books right here, at the moment of pickup.
            ContentModeMirror.isKid(player),
            // THIS holder's political-filter answer, for the same reason as the locale above: the pool
            // is shared, the preference is not.
            PoliticalFilterMirror.isEnabled(player),
            // Books THIS holder wrote. The sign-book mixin submits the player's name as the author,
            // and names are unique, so a name match is authorship. A renamed player's old books just
            // read as somebody else's — the behaviour before this existed.
            SharedBookSelector.isOwnBy(player.getName().getString()),
            // Every language THIS holder reads, with its weight (just the game language unless they
            // added more in Options) — each pick's language is rolled by weight.
            ReadingLanguagesMirror.families(player));
        // Fallback-language mix: once only this player's own books are left unread in their language
        // (and they are a real share of it), the selector mixes in another language — English, or for
        // an English player the biggest other one. Both the language list and that language's window
        // are fetched lazily, only when a pickup actually needs them.
        boolean kidSafeFetch = WorldLanguage.hostFetchesKidSafeBooks(server);
        long now = System.currentTimeMillis();
        // Extra reading languages: every one the host's window doesn't cover gets its own window. A
        // pickup waits (the 1s sweep retries) while a still-empty one is on its way, so a newly added
        // language gets its share from the first book rather than after a few.
        List<SharedBookPool.PoolBook> pool = SharedBookPool.snapshot();
        if (ctx.readingFamilies().size() > 1) {
            List<List<SharedBookPool.PoolBook>> windows = readingWindows(player, ctx, kidSafeFetch, now);
            if (windows == null) return Optional.empty();
            pool = SharedBookSelector.withWindows(pool, windows);
        }
        String fallbackFamily = BookLanguages.fallbackFamilyFor(ctx.readingFamilies().keySet());
        if (fallbackFamily == null) BookLanguages.refreshIfStale(kidSafeFetch, now);
        List<SharedBookPool.PoolBook> fallback = FallbackBookPool.snapshot(fallbackFamily);
        if (SharedBookSelector.needsFallbackFetch(pool, fallbackFamily, fallback, ctx)
                && claimFallbackRefreshSlot(fallbackFamily, now)) {
            FallbackBookPool.refreshAsync(fallbackFamily,
                    WorldLanguage.hostUuidConsented(server), kidSafeFetch);
        }
        long seed = seedFor(ow, uuid, seedStack);
        // Favourite Author: a share of books come from the authors this player follows, while any are unread.
        Optional<SharedBookPool.PoolBook> chosen =
            games.brennan.dungeontrain.trainperks.follow.FavouriteAuthorBooks.pick(player, ctx, seed);
        // Book replies: sometimes the next reply in a chain this player has been reading.
        if (chosen.isEmpty()) chosen = games.brennan.dungeontrain.narrative.reply.ReplyLoot.pick(uuid, ctx, seed);
        if (chosen.isEmpty()) {
            chosen = SharedBookSelector.selectSparingRepeats(pool, fallbackFamily, fallback, ctx, run::wasServed, seed);
        }
        // Empty here is defensive only. The selector relaxes its per-life dedup on exhaustion, so it
        // yields a book whenever the pool has one — the built-in placeholder therefore survives ONLY when
        // the relay is unreachable / has no approved books, never merely because this player has already
        // seen everything.
        return chosen;
    }

    /**
     * Undo a shelf's pick: {@code stack} is a built-in book again, still pending. Used when the book
     * the shelf showed must not reach the player holding it.
     */
    static void putBackStandIn(ItemStack stack) {
        ShelfPickTag.clear(stack);
        ShelfRandomBooks.clear(stack);
        RandomBookFactory.rollFromPool(System.identityHashCode(stack) * 0x9E3779B97F4A7C15L).ifPresent(local -> {
            stack.set(DataComponents.WRITTEN_BOOK_CONTENT, local.get(DataComponents.WRITTEN_BOOK_CONTENT));
            RandomBookTag.read(local).ifPresent(id -> RandomBookTag.stamp(stack, id.basename(), id.variantIndex()));
        });
    }

    /** Give {@code stack} the pages, title and author of {@code book}. Marks nothing. */
    static void writeContent(ItemStack stack, SharedBookPool.PoolBook book) {
        ItemStack shared = SharedBookPool.buildStack(book);
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, shared.get(DataComponents.WRITTEN_BOOK_CONTENT));
    }

    /**
     * Record that {@code player} now has community book {@code bookId}, whose content {@code stack}
     * already carries.
     *
     * <p>Shared by every way a book reaches a player — the ordinary mixed pool, an author-locked
     * portal room and a book taken off a shelf — so each carries exactly the same identity, burn and
     * read-tracking markers. Anything only one path did would show up later as a book that cannot
     * burn, or one the author-stats line never recognises.</p>
     */
    static void claim(ServerPlayer player, ItemStack stack, int bookId, String authorToken, String author) {
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        RandomBookTag.clearIdentity(stack);   // drop stale dt_random_book* keys (incl. any held marker)
        PlayerBookPendingTag.clear(stack);    // resolved — no longer pending
        ShelfPickTag.clear(stack);            // no longer the shelf's to re-pick
        ShelfRandomBooks.clear(stack);        // nor a settled built-in book
        SharedBookFoundTag.stamp(stack);      // it's now a discovered player book
        SharedBookReadTag.stampId(stack, bookId);
        games.brennan.dungeontrain.narrative.reply.ReplyBooks.stampIfReply(stack, bookId);
        games.brennan.dungeontrain.narrative.reply.ReplyMail.noteObtained(player, bookId);
        // If this stack is being resolved while ALREADY in a hand slot (equipment-change path, or the
        // sweep catching a held book), no further equipment change will fire to stamp the shared-found
        // held marker — stamp it now so the burn-after-reading flow works on this very hold.
        if (stack == player.getMainHandItem() || stack == player.getOffhandItem()) {
            SharedBookFoundTag.markHeld(stack);
        }
        run.markServed(bookId, clockSeconds()); // counts as read until the timed repeat
        // Favourite Author: counted for this life's finds, and the writer offered to the Follow box.
        games.brennan.dungeontrain.trainperks.follow.FollowService.recordFound(player, authorToken, author);
        LOGGER.info("[DungeonTrain] PlayerBook: resolved pending placeholder to community book {} (for {})",
            bookId, player.getName().getString());
    }

    /** Real time in seconds. Not game time, which starts over when a nap moves the run to a new world. */
    private static int clockSeconds() {
        return (int) (System.currentTimeMillis() / 1000L);
    }

    /**
     * The selection seed for one pickup.
     *
     * <p>Varies per stack as well as per tick: a sweep resolving several placeholders in the SAME tick
     * would otherwise feed the selector an identical seed and hand out the same book for each.</p>
     */
    private static long seedFor(ServerLevel ow, java.util.UUID uuid, ItemStack stack) {
        return ow.getGameTime() ^ uuid.getLeastSignificantBits()
            ^ (System.identityHashCode(stack) * 0x9E3779B9L);
    }

    /** True when every book in the current pool window is {@code served} — nothing new is left to offer. */
    static boolean windowExhaustedFor(IntPredicate served) {
        for (SharedBookPool.PoolBook b : SharedBookPool.snapshot()) {
            if (!served.test(b.id())) return false;
        }
        return true;
    }
}
