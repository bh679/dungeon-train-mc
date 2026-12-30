package games.brennan.dungeontrain.narrative;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/**
 * Server-side, read-mostly cache of approved community books fetched from the Dungeon Train relay's
 * {@code /books/pool} endpoint, for the shared-books DISCOVERY half. Chest loot ({@code
 * ContainerContentsRoller.rollItemStack}) reads a snapshot with {@link #rollShared} to (sometimes)
 * substitute a rolled written book with a community submission crediting its author.
 *
 * <h3>Threading</h3>
 * <p>The snapshot is a single {@code volatile} reference to an immutable list. {@link #rollShared} only
 * reads that reference and never blocks or touches the network — safe to call from the loot roll on the
 * server thread. {@link #refreshAsync} is fire-and-forget off-thread (its own {@link HttpClient}), and
 * atomically swaps in a fresh immutable list when the relay replies. All swaps replace the reference
 * wholesale (never mutate a published list), so a reader always sees a consistent snapshot.</p>
 *
 * <h3>De-duplication (server-side)</h3>
 * <p>Each fetch requests at most {@link #POOL_LIMIT} books and identifies this world with a stable
 * per-process {@link #SESSION} token ({@code &session=}). The relay tracks which ids it has already
 * offered this session and hands back fresh content on repeat fetches, recycling once the whole pool has
 * been served — so the client no longer accumulates a "seen" set or ships a growing {@code exclude=}
 * CSV (a T2 scaling fix). Against an older relay that ignores {@code session} the fetch still returns a
 * random window — graceful degradation, just without the dedup.</p>
 */
public final class SharedBookPool {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Max books requested per fetch. */
    static final int POOL_LIMIT = 20;

    /**
     * Stable per-process token identifying THIS world/server to the relay's server-side pool session
     * state. Generated once at class load — the same lifetime the old process-static seen-set had, so a
     * game restart starts a fresh session (the relay re-offers), exactly as before. Opaque to the relay.
     */
    private static final String SESSION = UUID.randomUUID().toString();

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1) // relay is HTTP/1.1; avoids h2c against a bare-Node relay (matches NarrativePool/DeathReporter/BookStatsClient)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    /**
     * One approved community book, materialised from the relay's pool response.
     *
     * <p>{@code lang} is the AUTHOR's raw client locale as stored by the relay (e.g. {@code "en_us"}), or
     * {@code null} for legacy untagged books. It is player-independent, so it is parsed once here; the
     * per-player language relationship (is this MY language?) is derived at selection time by
     * {@link SharedBookSelector}, because one shared snapshot serves every player.</p>
     *
     * <p>{@code weight} is the moderator-assigned curation weight. The relay ALREADY restricts a pool
     * response to its single highest weight tier, so within one snapshot this is usually uniform; it is
     * carried anyway so the selector's translated-penalty comparison has a base value. Absent from the
     * relay payload today → defaults to 1 (see {@link #parseBook}).</p>
     *
     * <p>{@code kidSafe} is the relay's separate "fit for a young child" verdict — a stricter bar than
     * the approval that got the book into the pool at all. Absent from the payload (an older relay) →
     * {@code false}, so a Kid player is served nothing rather than everything.</p>
     *
     * <p>{@code political} is the relay's moderation tag for politically sensitive content — the one
     * moderation VERDICT that crosses to the game, because whether it matters depends on the READER
     * (see {@link games.brennan.dungeontrain.client.PoliticalFilterPrefs}).</p>
     *
     * <p>Both are carried per-book rather than only narrowing the fetch, and for the same reason ONE
     * snapshot serves everybody on a server: two players may have answered differently, so like
     * {@code lang} these are stored per book and applied per player at selection time.</p>
     */
    /**
     * The moderation state a book is in, as the relay names it. {@code "approved"} for every book the
     * ordinary pool serves; the withheld states — {@code "pending"} (submitted, nothing has read it
     * yet), {@code "flagged"} / {@code "needs_human_review"} (read, no verdict), {@code "rejected"} —
     * reach a client ONLY on the writer's own shelf ({@code /books/pool?mine=1}), and only their own.
     *
     * <p>Never null, and the unknown case is {@code "approved"} — which reads backwards next to
     * {@code kidSafe} above, so it is worth saying why. {@code kidSafe} guesses closed because guessing
     * wrong means showing a child something nobody judged. Here the closed guess is the harmful one:
     * this field only ever decorates a book, and a garbled value defaulting to "withheld" would tint a
     * perfectly ordinary community book red and tell its reader the train dislikes it.</p>
     */
    public static final String STATUS_APPROVED = "approved";

    /**
     * The relay said nothing about this book's state — an ordinary community book, by anyone.
     *
     * <p>Distinct from {@link #STATUS_APPROVED}, and the distinction is load-bearing: only the
     * author's own shelf ({@code mine=1}) carries a {@code status} at all, so a present
     * {@code "approved"} means "yours, and released" while an absent one means "somebody's, and we
     * were not told". The vote page shows different controls for those two.</p>
     */
    public static final String STATUS_UNKNOWN = null;

    public record PoolBook(int id, String title, String author, List<String> pages, String lang, int weight,
                           boolean kidSafe, boolean political, String status, boolean isPrivate,
                           int votesUp, int votesDown, boolean priority, String authorToken) {

        /**
         * The pre-Favourite-Author shape: no author token. {@code authorToken} is the relay's opaque
         * handle for the writer's account ({@code /books/authors}' {@code p…} token); "" when the relay
         * sent none (an older relay, or a book with no player behind it).
         */
        public PoolBook(int id, String title, String author, List<String> pages, String lang, int weight,
                        boolean kidSafe, boolean political, String status, boolean isPrivate,
                        int votesUp, int votesDown, boolean priority) {
            this(id, title, author, pages, lang, weight, kidSafe, political, status, isPrivate,
                    votesUp, votesDown, priority, "");
        }

        public PoolBook {
            if (authorToken == null) authorToken = "";
        }

        /** The pre-Priority-Book shape: {@code priority} false. */
        public PoolBook(int id, String title, String author, List<String> pages, String lang, int weight,
                        boolean kidSafe, boolean political, String status, boolean isPrivate,
                        int votesUp, int votesDown) {
            this(id, title, author, pages, lang, weight, kidSafe, political, status, isPrivate,
                    votesUp, votesDown, false);
        }

        /**
         * Whether the relay declined to call this book released — i.e. anything but a literal
         * {@code "approved"}, including a status this jar does not recognise.
         *
         * <p><b>This deliberately answers a different question from
         * {@link BookModerationState#fromStatus}, and defaults the opposite way.</b> That one asks
         * "what should I show the writer?", where an unrecognised status must fail OPEN — tinting an
         * ordinary community book red and telling its reader the train dislikes it is the harmful
         * mistake. This one asks "may this be written into a shelf other players can read?", where an
         * unrecognised status must fail CLOSED, because the harmful mistake is the other one. A future
         * relay state this jar has never heard of is therefore shown as an ordinary book and still
         * kept off a shared shelf, which is the safe reading of both questions at once.</p>
         *
         * @see games.brennan.dungeontrain.portal.PortalRoomLibrarian#shelvable
         */
        public boolean isWithheld() {
            return status != null && !STATUS_APPROVED.equals(status);
        }

        /**
         * Whether the relay told us this book's state at all — which it does only on the author's own
         * shelf, so in practice: is this the reader's own book.
         */
        public boolean isOwn() {
            return status != null;
        }
    }

    /** A non-negative int field, or 0 when absent / null / not a number. */
    private static int optInt(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull() || !o.get(key).isJsonPrimitive()) return 0;
        try {
            return Math.max(0, o.get(key).getAsInt());
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    /**
     * Upper bound on the accumulated snapshot. Fetches MERGE into it (see {@link #applyResponse}) so a
     * long session would otherwise grow it without limit; past this the oldest entries are evicted.
     */
    static final int MAX_SNAPSHOT = 200;

    /**
     * Current immutable snapshot. Fetches merge into it rather than replacing it (see
     * {@link #applyResponse}); read by {@link #rollShared} and {@link SharedBookSelector}.
     */
    private static volatile List<PoolBook> snapshot = List.of();

    /**
     * The locale {@link #snapshot} was accumulated for. When a fetch comes back for a DIFFERENT locale the
     * accumulated books are wrong-language and are replaced wholesale rather than merged.
     */
    private static volatile String snapshotLang = null;

    /**
     * Total count of APPROVED community books in the relay pool (the whole loot-eligible universe, NOT
     * the ≤{@link #POOL_LIMIT} window in {@link #snapshot}). Reported by the relay's {@code /books/pool}
     * response {@code total} field and refreshed on every fetch. Feeds the shared-book loot taper (the
     * denominator of "community books read / total"). Stays 0 against an older relay that omits the
     * field, which the taper reads as "unknown" → no taper (today's flat-max behaviour).
     */
    private static volatile int approvedTotal = 0;

    /**
     * How many approved books in the host's language the host has neither read nor written, as of the last
     * fetch, or -1 when the relay did not say (no consented uuid, or a relay too old). Exact when small,
     * a lower bound when plenty are left. See {@link BookSupply}.
     */
    private static volatile int hostUnread = -1;

    /** Whether the last completed fetch brought books the snapshot did not hold; a failed one did not. */
    private static volatile boolean lastFetchBroughtNew = true;

    /** Prevents overlapping in-flight fetches (a slow relay shouldn't stack requests every tick). */
    private static volatile boolean fetchInFlight = false;

    private SharedBookPool() {}

    /**
     * Pick a community book at random from the current snapshot and build a plain written book
     * crediting its author. Returns {@link ItemStack#EMPTY} when the snapshot is empty. Deterministic
     * per {@code rollSeed} so the same chest at the same world seed always yields the same book.
     *
     * <p>The built stack carries NO {@link SharedBookTag} — a found book is not part of the CONTRIBUTION
     * half's immediate-burn flow, and reading it never counts as a story read. It IS stamped with two
     * markers on distinct CUSTOM_DATA keys: {@link SharedBookFoundTag} (the read-event handler uses it to
     * grant the "read a stranger's book" advancement, and — together with its held-marker — the burn
     * lifecycle burns it after being read/dropped, same as a random loot book, since it was written by a
     * real player) and a {@link SharedBookReadTag} pool id (so a read can be attributed to the specific
     * submission on the data-explorer's Books page, inert to loot/burning/progression).</p>
     */
    public static ItemStack rollShared(long rollSeed) {
        List<PoolBook> pool = snapshot; // single volatile read → consistent snapshot
        if (pool.isEmpty()) return ItemStack.EMPTY;
        int index = (int) (Long.remainderUnsigned(mix(rollSeed), pool.size()));
        return buildStack(pool.get(index));
    }

    /**
     * The current immutable pool snapshot (a single volatile read → consistent view). Used by
     * {@link SharedBookSelector} to run the per-player priority chain over the full window rather than the
     * uniform pick {@link #rollShared} makes. Never mutate the returned list.
     */
    public static List<PoolBook> snapshot() {
        return snapshot;
    }

    /**
     * Build a plain written book for a specific pool entry and stamp the same discovery/telemetry markers
     * {@link #rollShared} applies. Used by {@link SharedBookSelector} once it has picked a book per-player,
     * so both the uniform and the curated paths produce identically-tagged stacks.
     */
    public static ItemStack buildStack(PoolBook book) {
        ItemStack stack = BookFactory.buildPlainBook(book.title(), book.author(), book.pages());
        SharedBookFoundTag.stamp(stack);               // "read a stranger's book" advancement marker
        SharedBookReadTag.stampId(stack, book.id());   // read-telemetry identity only
        games.brennan.dungeontrain.narrative.reply.ReplyBooks.stampIfReply(stack, book.id()); // chain root, for Reply
        // The moderation state rides along as data ONLY. The book itself — title, author, pages — is
        // exactly the book its writer wrote: no tint, no renamed item, no added lore. Where the train
        // has something to say about it, it says so on the vote page (see BookVoteClientEvents), which
        // is the train's own page rather than any part of the author's.
        BookModerationTag.stamp(stack, BookModerationState.fromStatus(book.status()));
        if (book.isOwn()) {
            // Guarded on isOwn() and not on the numbers themselves. The tally is sent even at zero, so
            // 0/0 from the relay ("nobody voted") and 0/0 from an absent field ("we were not told")
            // are indistinguishable once parsed — and stamping the second would put a component on
            // every ordinary community book and claim nobody cared about it. isOwn() IS the "the relay
            // told us about this book" signal, so it is the one to gate on.
            BookPrivateTag.stamp(stack, book.isPrivate());
            BookVoteCountsTag.stamp(stack, book.votesUp(), book.votesDown());
            BookPriorityTag.stamp(stack, book.priority());
        }
        return stack;
    }

    /** Whether the pool currently holds any books (cheap volatile read). */
    public static boolean isEmpty() {
        return snapshot.isEmpty();
    }

    /**
     * Whether a pool fetch is currently in flight — i.e. a NEW window (the relay's next weight tier) is
     * on its way. Callers that have exhausted the current window use this to wait for it rather than
     * re-serving a book the player just had. Clears on failure too, so a dead relay can't wedge a caller
     * into waiting forever.
     */
    public static boolean isRefreshInFlight() {
        return fetchInFlight;
    }

    /**
     * Total approved community books in the relay pool as of the last successful fetch, or 0 when the
     * relay is unreachable / has never replied / is too old to report it. The shared-book loot taper
     * treats 0 as "unknown" and skips the taper (flat config max), so this is safe to read from the
     * loot roll without a null/loading guard.
     */
    public static int approvedTotal() {
        return approvedTotal;
    }

    /** The relay's count of books the host has neither read nor written, or -1 when unknown. */
    public static int hostUnread() {
        return hostUnread;
    }

    /** Whether the last completed fetch brought new books — a reason to fetch again soon. */
    public static boolean lastFetchBroughtNew() {
        return lastFetchBroughtNew;
    }

    /**
     * Fetch a fresh pool from the relay off-thread and swap in the new snapshot. No-throw; a failed or
     * slow fetch leaves the existing snapshot in place. Skips if a fetch is already in flight.
     *
     * @param hostLang the host player's raw client locale (e.g. {@code "en_us"}) for language-matched
     *                 delivery, or {@code ""}/{@code null} to leave the pool unfiltered. See
     *                 {@link WorldLanguage#hostLocale}.
     * @param hostUuid the host player's dash-stripped UUID for per-player, globally-unread-biased delivery
     *                 (dp-relay {@code &uuid=}: the relay soft-deprioritises books this player has already
     *                 read, cross-world), or {@code ""}/{@code null} to leave the pool unpersonalised. Only
     *                 sent when the host consented — see {@link WorldLanguage#hostUuidConsented}. An older
     *                 relay ignores it, so the response is byte-identical to the no-uuid case.
     * @param hostKidMode whether the HOST is in Kid mode; narrows the fetch to books the relay has
     *                 flagged kid-safe ({@code &kidsafe=1}). Host-scoped because the snapshot is
     *                 world-shared — the per-player half is {@link SharedBookSelector}'s hard filter on
     *                 {@link PoolBook#kidSafe()}, which is what protects a child on an adult's server.
     */
    public static void refreshAsync(String hostLang, String hostUuid, boolean hostKidMode) {
        if (fetchInFlight) return;
        fetchInFlight = true;
        try {
            String url = DungeonTrain.relayBaseUrl()
                    + "/books/pool?session=" + SESSION + "&limit=" + POOL_LIMIT + POLITICAL_CAPABILITY
                    + langParam(hostLang) + uuidParam(hostUuid) + (hostKidMode ? "&kidsafe=1" : "");
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .whenComplete((resp, err) -> {
                        lastFetchBroughtNew = false; // until this reply proves otherwise
                        try {
                            if (err != null) {
                                LOGGER.debug("[DungeonTrain] shared-book pool fetch failed: {}", err.toString());
                                return;
                            }
                            if (resp.statusCode() / 100 != 2) {
                                LOGGER.debug("[DungeonTrain] shared-book pool fetch -> HTTP {}", resp.statusCode());
                                return;
                            }
                            applyResponse(resp.body(), hostLang);
                        } catch (Throwable t) {
                            LOGGER.debug("[DungeonTrain] shared-book pool parse failed: {}", t.toString());
                        } finally {
                            fetchInFlight = false;
                        }
                    });
        } catch (Throwable t) {
            // Building the request failed synchronously — release the guard so the next tick can retry.
            fetchInFlight = false;
            lastFetchBroughtNew = false;
            LOGGER.debug("[DungeonTrain] shared-book pool refresh failed to start: {}", t.toString());
        }
    }

    /**
     * Parse the relay JSON body and merge it into the snapshot.
     *
     * <h3>Why this ACCUMULATES rather than replaces</h3>
     * <p>The relay answers with ONE weight tier at a time and marks those ids "offered" for the session
     * as it hands them over — it will not offer them again until the session recycles. The refresh timer,
     * however, fires on a fixed ~30s cadence regardless of whether the game consumed that window. Replacing
     * the snapshot wholesale therefore STRANDED books: a curated top-weight book that arrived but wasn't
     * picked up before the next tick vanished from the snapshot and, because the relay considered it
     * already offered, did not come back until the whole session recycled — by which point selection had
     * walked down to the lowest tier. Observed in play as a weight-4 book arriving after the weight-0
     * floor had started.
     *
     * <p>Merging instead means a book stays a candidate until it is actually served. It also makes the
     * selector's own weight tier meaningful: with several tiers resident at once,
     * {@link SharedBookSelector} enforces "highest weight first" PER PLAYER rather than depending on the
     * timing of relay windows. Bounded by {@link #MAX_SNAPSHOT} (oldest evicted first) so a long session
     * can't grow it without limit.</p>
     *
     * <p>Read books are deliberately NOT pruned here: "read" is per-player but this snapshot is shared by
     * everyone on the server, so dropping a book because one player read it would deny it to the others.
     * Per-player read preference is applied at selection time instead (unread-first).</p>
     *
     * <p>A language change DOES replace wholesale — accumulated books are in the wrong language and must
     * not linger. A malformed reply keeps the last good snapshot rather than wiping loot over a blip.</p>
     */
    static void applyResponse(String body) {
        applyResponse(body, snapshotLang);
    }

    /** @param fetchLang the locale this response was fetched for; a change from {@link #snapshotLang} replaces. */
    static void applyResponse(String body, String fetchLang) {
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return;
        JsonObject obj = root.getAsJsonObject();
        if (!obj.has("ok") || !obj.get("ok").getAsBoolean()) {
            LOGGER.debug("[DungeonTrain] shared-book pool response not ok");
            return;
        }
        // Capture the relay-reported total of APPROVED books before the books-array checks, so it is
        // refreshed even on the empty-books branch (the relay counts the whole pool, not the window). A
        // relay too old to send `total` leaves the last value intact.
        if (obj.has("total") && obj.get("total").isJsonPrimitive()) {
            try {
                approvedTotal = Math.max(0, obj.get("total").getAsInt());
            } catch (RuntimeException ignored) {
                // non-numeric total — keep the last known value
            }
        }
        hostUnread = parseUnread(obj);
        if (!obj.has("books") || !obj.get("books").isJsonArray()) {
            // Malformed reply — keep the last good snapshot rather than wiping loot over a transient blip.
            LOGGER.debug("[DungeonTrain] shared-book pool response missing books array — keeping last snapshot");
            return;
        }
        List<PoolBook> parsed = new ArrayList<>();
        for (JsonElement el : obj.getAsJsonArray("books")) {
            if (!el.isJsonObject()) continue;
            PoolBook book = parseBook(el.getAsJsonObject());
            if (book != null) parsed.add(book);
        }
        boolean langChanged = !java.util.Objects.equals(fetchLang, snapshotLang);
        if (parsed.isEmpty()) {
            // Nothing to add. Only wipe when the LANGUAGE changed — then the accumulated books are all
            // wrong-language and must go. Otherwise keep what we have: an empty window mid-session is not
            // evidence that the previously-served books stopped existing.
            if (langChanged) {
                snapshot = List.of();
                snapshotLang = fetchLang;
                LOGGER.debug("[DungeonTrain] shared-book pool cleared (language changed, no books for it)");
            } else {
                LOGGER.debug("[DungeonTrain] shared-book pool: empty window, keeping {} accumulated", snapshot.size());
            }
            return;
        }

        java.util.Set<Integer> held = new java.util.HashSet<>();
        if (!langChanged) for (PoolBook b : snapshot) held.add(b.id());
        int added = 0;
        for (PoolBook b : parsed) if (held.add(b.id())) added++;

        List<PoolBook> merged;
        if (langChanged) {
            merged = List.copyOf(parsed);
        } else {
            // Keep existing entries (and their order) and append genuinely new ids.
            LinkedHashMap<Integer, PoolBook> byId = new LinkedHashMap<>();
            for (PoolBook b : snapshot) byId.put(b.id(), b);
            for (PoolBook b : parsed) byId.putIfAbsent(b.id(), b);
            List<PoolBook> all = new ArrayList<>(byId.values());
            // Bound: drop the OLDEST accumulated entries, keeping the freshest window intact.
            if (all.size() > MAX_SNAPSHOT) all = all.subList(all.size() - MAX_SNAPSHOT, all.size());
            merged = List.copyOf(all);
        }
        snapshot = merged;
        snapshotLang = fetchLang;
        lastFetchBroughtNew = added > 0;
        LOGGER.debug("[DungeonTrain] shared-book pool refreshed: {} book(s) ({} new this fetch)",
                merged.size(), added);
    }

    /** The reply's {@code unread}, or -1 when absent or not a number. */
    private static int parseUnread(JsonObject obj) {
        if (!obj.has("unread") || !obj.get("unread").isJsonPrimitive()) return -1;
        try {
            return Math.max(0, obj.get("unread").getAsInt());
        } catch (RuntimeException notANumber) {
            return -1;
        }
    }

    /**
     * Materialise one pool entry; returns {@code null} if it lacks the required fields.
     *
     * <p>Package-private rather than private so {@link AuthorBookPool} can reuse it: an
     * author-locked room's books come off the same endpoint in the same shape, and parsing them
     * twice in two places is how the two would eventually disagree about an optional field.</p>
     */
    public static PoolBook parseBook(JsonObject o) {
        if (!o.has("id")) return null;
        int id = o.get("id").getAsInt();
        String title = o.has("title") && !o.get("title").isJsonNull() ? o.get("title").getAsString() : "";
        String author = o.has("author") && !o.get("author").isJsonNull() ? o.get("author").getAsString() : "";
        List<String> pages = new ArrayList<>();
        if (o.has("pages") && o.get("pages").isJsonArray()) {
            JsonArray arr = o.getAsJsonArray("pages");
            for (JsonElement p : arr) {
                pages.add(p.isJsonNull() ? "" : p.getAsString());
            }
        }
        // The relay sends `lang` today (the author's locale); `weight` it does not (it tiers by weight
        // server-side instead). Both are optional here: a missing lang means "untagged", which
        // LanguageFamily treats as English, and a missing weight defaults to 1 so every book compares
        // equally and only the translated penalty separates them.
        String lang = o.has("lang") && !o.get("lang").isJsonNull() ? o.get("lang").getAsString() : null;
        int weight = 1;
        if (o.has("weight") && o.get("weight").isJsonPrimitive()) {
            try {
                weight = Math.max(0, o.get("weight").getAsInt());
            } catch (RuntimeException ignored) {
                // non-numeric weight — keep the default
            }
        }
        // Absent (a relay too old to send it) or non-boolean → false. Unlike lang/weight, guessing wrong
        // here means serving a child a book nobody judged, so the unknown case must be the closed one.
        boolean kidSafe = false;
        if (o.has("kidSafe") && o.get("kidSafe").isJsonPrimitive()) {
            try {
                kidSafe = o.get("kidSafe").getAsBoolean();
            } catch (RuntimeException ignored) {
                // non-boolean kidSafe — keep the closed default
            }
        }
        // The relay sends `political` only when true, and only to a request carrying `pol=1` (below) —
        // absent therefore means "not tagged", which is also the right read for a relay too old to know
        // about the tag at all.
        boolean political = o.has("political") && !o.get("political").isJsonNull()
                && o.get("political").isJsonPrimitive() && o.get("political").getAsBoolean();
        // `status` rides along only on the writer's-own-shelf response (`mine=1`); every ordinary pool
        // response omits it. Absent, null or garbled therefore means "an ordinary released book", which
        // is also the right read for a relay too old to send it. See PoolBook#STATUS_APPROVED for why
        // this default is the OPEN one while kidSafe's is closed.
        String status = STATUS_UNKNOWN;
        if (o.has("status") && !o.get("status").isJsonNull() && o.get("status").isJsonPrimitive()) {
            try {
                String raw = o.get("status").getAsString();
                if (raw != null && !raw.isBlank()) status = raw.trim();
            } catch (RuntimeException ignored) {
                // non-string status — read it as "the relay said nothing"
            }
        }
        // `private` is the author's own withdrawal, sent only on their own shelf and only when true —
        // the same omit-when-false handshake as `political`.
        boolean isPrivate = o.has("private") && !o.get("private").isJsonNull()
                && o.get("private").isJsonPrimitive() && o.get("private").getAsBoolean();
        // The 👍/👎 tally, sent only on the writer's own shelf — and sent there even at zero, which is
        // why absent means "we were told nothing" rather than "nobody voted". A relay too old to send
        // them lands on 0/0, and the page shows no counters at all rather than claiming nobody cared.
        int votesUp = optInt(o, "votesUp");
        int votesDown = optInt(o, "votesDown");
        // `priority` — the writer spent a Priority Book on it. Own shelf only, omitted when false.
        boolean priority = o.has("priority") && !o.get("priority").isJsonNull()
                && o.get("priority").isJsonPrimitive() && o.get("priority").getAsBoolean();
        // Favourite Author: the writer's opaque account token (older relays send none).
        String authorToken = o.has("authorToken") && o.get("authorToken").isJsonPrimitive()
                ? o.get("authorToken").getAsString() : "";
        return new PoolBook(id, title, author, pages, lang, weight, kidSafe, political, status, isPrivate,
            votesUp, votesDown, priority, authorToken);
    }

    /**
     * Declares to the relay that this jar understands the {@code political} tag and filters it per
     * player, so tagged books may be included in the response. WITHOUT it the relay withholds them —
     * that is what keeps older jars, which have no filter to apply, from ever being handed content
     * that needs one. Always sent: the pool is shared across every player on the server, and which of
     * them want it filtered is decided later, per player, by {@link SharedBookSelector}.
     */
    private static final String POLITICAL_CAPABILITY = "&pol=1";

    /** The {@code &lang=<locale>} query fragment for language-matched delivery, or {@code ""} when blank. */
    static String langParam(String hostLang) {
        if (hostLang == null || hostLang.isBlank()) return "";
        return "&lang=" + URLEncoder.encode(hostLang, StandardCharsets.UTF_8);
    }

    /**
     * The {@code &uuid=<player>} query fragment for per-player, globally-unread-biased delivery, or
     * {@code ""} when blank. Mirrors {@link #langParam}: optional end to end, so a blank uuid leaves the
     * relay window unpersonalised (and an older relay ignores it entirely).
     */
    static String uuidParam(String hostUuid) {
        if (hostUuid == null || hostUuid.isBlank()) return "";
        return "&uuid=" + URLEncoder.encode(hostUuid, StandardCharsets.UTF_8);
    }

    /** Splittable-mix so a raw roll seed spreads uniformly across the pool index. */
    private static long mix(long seed) {
        long state = seed ^ 0x53484152454442L; // "SHAREDB"
        state = (state ^ (state >>> 30)) * 0xBF58476D1CE4E5B9L;
        state = (state ^ (state >>> 27)) * 0x94D049BB133111EBL;
        state = state ^ (state >>> 31);
        return state;
    }

    /** Test/reset hook: drop the snapshot (used by unit tests and on server stop). */
    static synchronized void clear() {
        snapshot = List.of();
        snapshotLang = null;
        fetchInFlight = false;
        approvedTotal = 0;
        hostUnread = -1;
        lastFetchBroughtNew = true;
    }
}
