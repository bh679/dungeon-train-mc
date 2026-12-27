package games.brennan.dungeontrain.narrative;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The leaderboard boards a {@link LeaderboardBookFactory leaderboard book} can be about — one entry
 * per category the relay serves at {@code GET /leaderboard?cat=}.
 *
 * <p>{@link #id()} is the wire value and is the contract with {@code leaderboard.js}; changing one
 * silently empties that board rather than failing loudly, so they are kept identical on both sides
 * and covered by a test.</p>
 *
 * <h2>Scope is a flag, not a separate board</h2>
 * <p>Most metrics come in a pair: the best a player has ever managed in ONE life, and the same
 * counter added up across EVERY life. Those two are not different subjects — they are the same
 * subject asked over a different span. So they share a {@link #base} name and a single
 * {@link #headerKey() header}, and the span is said once, in one place, by {@link Scope}:</p>
 *
 * <ul>
 *   <li>{@link Scope#RUN} — one life. Title gains {@code ", One Life"}; the heading is
 *       wrapped by {@code dungeontrain.leaderboard.scope.run}.</li>
 *   <li>{@link Scope#TOTAL} — every life. Title gains {@code ", All Lives"}; the heading
 *       is wrapped by {@code dungeontrain.leaderboard.scope.total}.</li>
 *   <li>{@link Scope#NONE} — the boards measured over no span of play at all: translations and
 *       donations, which are contributions rather than runs. Nothing is appended.</li>
 * </ul>
 *
 * <p>Both are subject to {@link #labelsSpan()}: a {@code RUN} board with no {@code TOTAL} twin keeps
 * its scope for what it measures, but says nothing about it on the cover.</p>
 *
 * <p>The point is that a wording change lands once instead of twice, and the two halves of a pair
 * cannot drift apart: "Furthest Distance, One Life" and "Furthest Distance, All Lives" are the same
 * five words plus the flag. It also cuts the translated headings from one per board to one per
 * subject, with the two span sentences translated once each.</p>
 *
 * <p><b>A lone board says nothing about its span.</b> The span is a qualifier, and on a subject with
 * only one board there is nothing to qualify against — "Most Books Read, All Lives" spends five
 * words answering a question nobody asked. So the label is applied only where the subject has both
 * halves, and {@link SpanLabel} is the per-board override for the cases where that reads wrong.</p>
 *
 * <p>The scope sentence is a FORMAT with a {@code %s}, not a suffix glued on in code, so a
 * translator can put the span first where the language wants it there.</p>
 *
 * <h2>Localisation</h2>
 * <p>{@link #title()} is English: {@code WrittenBookContent} takes a plain string, so there is
 * nowhere for a translation to happen and the suffix is concatenated. The heading is a
 * {@link net.minecraft.network.chat.Component} and resolves on the reader's own client.</p>
 */
public enum LeaderboardCategory {

    // id                    base                  base title              scope         format
    PLAYTIME_TOTAL("playtime_total", "playtime", "Longest Aboard", Scope.TOTAL, Format.DURATION),
    PLAYTIME_RUN("playtime_run", "playtime", "Longest Aboard", Scope.RUN, Format.DURATION),
    CARRIAGES_TOTAL("carriages_total", "carriages", "Furthest Carriage", Scope.TOTAL, Format.COUNT),
    CARRIAGES_RUN("carriages_run", "carriages", "Furthest Carriage", Scope.RUN, Format.COUNT),
    DISTANCE_RUN("distance_run", "distance", "Furthest Distance", Scope.RUN, Format.DISTANCE),
    DISTANCE_TOTAL("distance_total", "distance", "Furthest Distance", Scope.TOTAL, Format.DISTANCE),
    PACIFIST_CARRIAGES("pacifist_carriages", "pacifist_carriages", "Furthest Pacifist", Scope.RUN, Format.COUNT),
    FRIENDS_RUN("friends_run", "friends", "Friendliest Passenger", Scope.RUN, Format.COUNT),
    FRIENDS_TOTAL("friends_total", "friends", "Friendliest Passenger", Scope.TOTAL, Format.COUNT),
    LIVES("lives", "lives", "Most Lives Spent", Scope.TOTAL, Format.COUNT),
    CHESTS_OPENED("chests_opened", "chests", "Most Chests Opened", Scope.TOTAL, Format.COUNT),
    CHESTS_RUN("chests_run", "chests", "Most Chests Opened", Scope.RUN, Format.COUNT),
    BOOKS_WRITTEN("books_written", "books_written", "Most Books Written", Scope.TOTAL, Format.COUNT),
    BOOKS_READ("books_read", "books_read", "Most Books Read", Scope.TOTAL, Format.COUNT),
    ADVANCEMENTS("advancements", "advancements", "Most Advancements", Scope.TOTAL, Format.COUNT),
    ECHOES_KILLED_RUN("echoes_killed_run", "echoes_killed", "Echoes Put Down", Scope.RUN, Format.COUNT),
    ECHOES_KILLED_TOTAL("echoes_killed_total", "echoes_killed", "Echoes Put Down", Scope.TOTAL, Format.COUNT),
    CARRIAGES_NO_CHEST("carriages_no_chest", "carriages_no_chest", "Walk Past The Loot", Scope.RUN, Format.COUNT),
    // The note and vote boards are lifetime tallies: they accumulate across lives the same way
    // chests and books do, so they carry Scope.TOTAL. Alone they say nothing about it (see
    // labelsSpan), but the scope is what makes a one-life half of any of them expressible at all.
    DEATHNOTES_WRITTEN("deathnotes_written", "deathnotes_written", "Most Death Notes", Scope.TOTAL, Format.COUNT),
    DEATHNOTES_FOUGHT("deathnotes_fought", "deathnotes_fought", "Most Death Notes Survived", Scope.TOTAL, Format.COUNT),
    DEATHNOTES_PEOPLE("deathnotes_people", "deathnotes_people", "Most People Named", Scope.TOTAL, Format.COUNT),
    LOVENOTES_WRITTEN("lovenotes_written", "lovenotes_written", "Most Love Notes Written", Scope.TOTAL, Format.COUNT),
    LOVENOTES_RECEIVED("lovenotes_received", "lovenotes_received", "Most Love Notes Received", Scope.TOTAL, Format.COUNT),
    LOVENOTES_PEOPLE("lovenotes_people", "lovenotes_people", "Most Lovers", Scope.TOTAL, Format.COUNT),
    LOVENOTES_ADMIRERS("lovenotes_admirers", "lovenotes_admirers", "Most Loved", Scope.TOTAL, Format.COUNT),
    BOOK_VOTES("book_votes", "book_votes", "Best Loved Writers", Scope.TOTAL, Format.COUNT),
    TRANSLATIONS("translations", "translations", "Most Words Translated", Scope.NONE, Format.COUNT),
    // All-time given, and the biggest one gift. Two subjects rather than a scoped pair: the span
    // vocabulary is a LIFE, and a payment is not one - "Kindest Benefactors, One Life" is nonsense.
    DONATIONS("donations", "donations", "Kindest Benefactors", Scope.NONE, Format.MONEY),
    DONATIONS_SINGLE("donations_single", "donations_single", "Biggest Single Gift", Scope.NONE, Format.MONEY),
    // The two builder boards. Scope.NONE for the same reason the two above have it: the span
    // vocabulary here is a LIFE, and neither building nor shipping a build happens inside one —
    // time in the Train Builder is not measured from a spawn and does not reset at a death.
    BUILDER_TIME("builder_time", "builder_time", "Longest Building", Scope.NONE, Format.DURATION),
    BUILDS_APPROVED("builds_approved", "builds_approved", "Most Builds Approved", Scope.NONE, Format.COUNT),
    // Templates that ship with the mod, credited to their original builder (the editor's Built-by
    // field, mirrored to the relay). Scope.NONE like the two above: a template is built once, not
    // within a life.
    TEMPLATES_BUILT("templates_built", "templates_built", "Most Templates Built", Scope.NONE, Format.COUNT),
    // Books the community liked: an author's shared books whose up-votes beat down-votes better
    // than ten to one. The Credits page's Writers card reads this one; books_written above counts
    // everything ever submitted.
    BOOKS_PRAISED("books_praised", "books_praised", "Most Praised Writers", Scope.NONE, Format.COUNT),
    // The photo boards, off the relay's per-player photo counters. Lifetime tallies like the note
    // boards, so Scope.TOTAL. Tributes received counts other people's only — paying your own photo
    // is not being admired. Emeralds spent is every Tribute's price, found photos and own prints.
    PHOTOS_TAKEN("photos_taken", "photos_taken", "Most Photos Taken", Scope.TOTAL, Format.COUNT),
    PHOTOS_TRIBUTED("photos_tributed", "photos_tributed", "Most Photos Tributed", Scope.TOTAL, Format.COUNT),
    PHOTO_TRIBUTES_RECEIVED("photo_tributes_received", "photo_tributes_received", "Most Tributed Photographer", Scope.TOTAL, Format.COUNT),
    TRIBUTE_EMERALDS("tribute_emeralds", "tribute_emeralds", "Most Emeralds Tributed", Scope.TOTAL, Format.COUNT),
    // The single priciest Tribute a player has paid — a record, not a running total.
    TRIBUTE_BIGGEST("tribute_biggest", "tribute_biggest", "Most Expensive Tribute", Scope.TOTAL, Format.COUNT),
    // Photos by what was in the frame (PhotoSubjectTally): a passenger (another player, a PlayerMob
    // or a villager), a hostile mob, or a peaceful creature. One photo counts once per board.
    PHOTOS_PASSENGERS("photos_passengers", "photos_passengers", "Passenger Portraits", Scope.TOTAL, Format.COUNT),
    PHOTOS_HOSTILE("photos_hostile", "photos_hostile", "Bravest Photographer", Scope.TOTAL, Format.COUNT),
    PHOTOS_ANIMALS("photos_animals", "photos_animals", "Wildlife Photographer", Scope.TOTAL, Format.COUNT),
    // The one-life halves of the photo boards the player earns themselves (the relay keeps a counter
    // per life). Tributes received, emeralds spent and the biggest Tribute are all-lives only.
    PHOTOS_TAKEN_RUN("photos_taken_run", "photos_taken", "Most Photos Taken", Scope.RUN, Format.COUNT),
    PHOTOS_TRIBUTED_RUN("photos_tributed_run", "photos_tributed", "Most Photos Tributed", Scope.RUN, Format.COUNT),
    PHOTOS_PASSENGERS_RUN("photos_passengers_run", "photos_passengers", "Passenger Portraits", Scope.RUN, Format.COUNT),
    PHOTOS_HOSTILE_RUN("photos_hostile_run", "photos_hostile", "Bravest Photographer", Scope.RUN, Format.COUNT),
    PHOTOS_ANIMALS_RUN("photos_animals_run", "photos_animals", "Wildlife Photographer", Scope.RUN, Format.COUNT),
    // Time on the Live Feed: on air with the Live Eye, and watching it on a TV. The relay measures
    // both from the feed's own traffic (livetime.js); the one-life halves key on the life id the
    // server sends the client (LiveLifePacket), so a pair like the photo boards.
    LIVE_STREAM_TIME("live_stream_time", "live_stream_time", "Longest Stream", Scope.TOTAL, Format.DURATION),
    LIVE_STREAM_RUN("live_stream_run", "live_stream_time", "Longest Stream", Scope.RUN, Format.DURATION),
    LIVE_VIEW_TIME("live_view_time", "live_view_time", "Longest Viewer", Scope.TOTAL, Format.DURATION),
    LIVE_VIEW_RUN("live_view_run", "live_view_time", "Longest Viewer", Scope.RUN, Format.DURATION),
    // Live Eyes a player has given away: gifts whose recipient went on to take the channel. The relay
    // counts each completed hand-over (livegifts.js). All lives only, so the cover says nothing of span.
    LIVE_GIFTS("live_gifts", "live_gifts", "Most Live Eyes Gifted", Scope.TOTAL, Format.COUNT),
    // Flowers planted in the Live chat for a player who died: whose deaths drew them, and who planted them.
    // The relay counts each one it announces (live-respects.js). A life has one death, so the one-life half
    // of the first is the most for a single death.
    RESPECTS_RECEIVED_TOTAL("respects_received_total", "respects_received", "Most Respected", Scope.TOTAL, Format.COUNT),
    RESPECTS_RECEIVED_RUN("respects_received_run", "respects_received", "Most Respected", Scope.RUN, Format.COUNT),
    RESPECTS_PAID_TOTAL("respects_paid_total", "respects_paid", "Most Respects Paid", Scope.TOTAL, Format.COUNT),
    RESPECTS_PAID_RUN("respects_paid_run", "respects_paid", "Most Respects Paid", Scope.RUN, Format.COUNT),
    // The least play time a player took to earn Everything Burrito, since first played or their last
    // reset (BurritoClock: in the world, on or off the train, minus pause menu and death screens). The one board where LOWER wins: the relay sends it fastest first, and the
    // book renders rows in the order given. Scope.NONE because an attempt spans many lives.
    BURRITO_FASTEST("burrito_fastest", "burrito_fastest", "Fastest Everything Burrito", Scope.NONE, Format.DURATION),
    // The least time aboard a player took to earn The Challenge (AllAtOnceAdvancement), timed over the
    // one life that earned it: the life's own clock (PlayerRunState#trainTimeTicks). Lower wins like
    // the burrito. Scope.NONE, not RUN: it is the time of a single feat, not a counter a life builds.
    CHALLENGE_FASTEST("challenge_fastest", "challenge_fastest", "Fastest Challenge", Scope.NONE, Format.DURATION),
    // The emeralds a player holds right now in their Live Dungeon Chest (every difficulty's, never Free Play
    // or the perk test's), read off their newest backup on the relay. A balance, not a record: it falls when
    // they spend. Scope.NONE because it is neither one life's count nor a total over lives.
    EMERALDS_HELD("emeralds_held", "emeralds_held", "Richest Passenger", Scope.NONE, Format.COUNT),
    // How many of a player's bug reports led to a fix that has shipped, off the relay's own bug fix
    // links. Scope.NONE because a report belongs to the player, not to one of their lives.
    BUG_FIXES("bug_fixes", "bug_fixes", "Most Repairs to the Train", Scope.NONE, Format.COUNT);

    /**
     * Which span of play a board measures — the flag that turns a pair of boards into one subject
     * asked twice.
     */
    public enum Scope {
        NONE(null, ""),
        RUN("dungeontrain.leaderboard.scope.run", Suffix.RUN),
        TOTAL("dungeontrain.leaderboard.scope.total", Suffix.TOTAL);

        /**
         * The suffixes, one class removed from the constants that use them.
         *
         * <p>Not stylistic: an enum constant may not read a static field of its own enum, because
         * the constants are initialised before the fields are. Holding them here makes the
         * reference legal while keeping them named — the alternative is two bare literals in the
         * constant list, which is where a mismatched pair would hide.</p>
         */
        private static final class Suffix {
            /** Appended to the English cover title of every one-life board. */
            static final String RUN = ", One Life";
            /** Appended to the English cover title of every all-lives board. */
            static final String TOTAL = ", All Lives";

            private Suffix() {}
        }

        private final String key;
        private final String titleSuffix;

        Scope(String key, String titleSuffix) {
            this.key = key;
            this.titleSuffix = titleSuffix;
        }

        /**
         * Translation key of the sentence that says this span, a format taking the board's own
         * heading as its {@code %s}. Null for {@link #NONE}, which says nothing.
         */
        public String key() { return key; }

        public String titleSuffix() { return titleSuffix; }
    }

    /**
     * Whether a board says its span out loud.
     *
     * <p>The span is a qualifier, and a qualifier with nothing to qualify against is noise: on a
     * subject that only has one board, "One Life" answers a question nobody was asking. So the
     * default is {@link #AUTO} — say it only where there is a twin to be told apart from — and the
     * other two values are the override for when that reads wrong.</p>
     */
    public enum SpanLabel {
        /** Say the span only when this subject has both halves. The default, and usually right. */
        AUTO,
        /** Say it even alone — for a board whose span a reader would otherwise assume wrongly. */
        ALWAYS,
        /** Never say it, even paired — for a subject whose titles already carry the distinction. */
        NEVER,
    }

    /** How a board's numbers read. The score itself is always an integer on the wire. */
    public enum Format { COUNT, DURATION, MONEY, DISTANCE }

    private final String id;
    private final String base;
    private final String baseTitle;
    private final Scope scope;
    private final SpanLabel spanLabel;
    private final Format format;

    LeaderboardCategory(String id, String base, String baseTitle, Scope scope, Format format) {
        this(id, base, baseTitle, scope, format, SpanLabel.AUTO);
    }

    LeaderboardCategory(String id, String base, String baseTitle, Scope scope, Format format,
                        SpanLabel spanLabel) {
        this.id = id;
        this.base = base;
        this.baseTitle = baseTitle;
        this.scope = scope;
        this.spanLabel = spanLabel;
        this.format = format;
    }

    /**
     * Subjects served by more than one board — the ones where a span actually distinguishes
     * something. Filled after the constants exist, which is what a static block is for.
     */
    private static final Set<String> PAIRED_SUBJECTS;
    static {
        Map<String, Integer> counts = new HashMap<>();
        for (LeaderboardCategory c : values()) counts.merge(c.base, 1, Integer::sum);
        Set<String> paired = new HashSet<>();
        counts.forEach((base, n) -> { if (n > 1) paired.add(base); });
        PAIRED_SUBJECTS = Set.copyOf(paired);
    }

    /** The relay's category id. Must match {@code leaderboard.js}'s CATEGORIES exactly. */
    public String id() { return id; }

    /**
     * The subject this board is about, shared with its opposite-scope twin where it has one. Names
     * the heading key, so a pair reads from one translated string.
     */
    public String base() { return base; }

    /** The cover title without its span — what a pair has in common. */
    public String baseTitle() { return baseTitle; }

    public Scope scope() { return scope; }

    public SpanLabel spanLabel() { return spanLabel; }

    /**
     * Whether this board appends its span to the title and wraps its heading in the span sentence.
     * A lone board says nothing about its span unless {@link SpanLabel#ALWAYS} asks it to.
     */
    public boolean labelsSpan() {
        if (scope == Scope.NONE || spanLabel == SpanLabel.NEVER) return false;
        return spanLabel == SpanLabel.ALWAYS || PAIRED_SUBJECTS.contains(base);
    }

    /** Whether more than one board covers this subject. */
    public boolean isPaired() { return PAIRED_SUBJECTS.contains(base); }

    /** The book's cover title: the subject, and the span when there is one worth saying. */
    public String title() { return baseTitle + (labelsSpan() ? scope.titleSuffix() : ""); }

    public Format format() { return format; }

    /**
     * Translation key for the line introducing the board on the book's first page. Keyed on the
     * SUBJECT, not the board — the one-life and all-lives halves of a pair share it, and
     * {@link #scopeKey()} is what tells them apart.
     */
    public String headerKey() { return "dungeontrain.leaderboard." + base + ".header"; }

    /**
     * Translation key of the sentence wrapping {@link #headerKey()} to say which span this board
     * covers, or {@code null} when the board has no span to say.
     */
    public String scopeKey() { return labelsSpan() ? scope.key() : null; }

    /** Translation key for the closing line telling the reader where they stand. */
    public static final String YOU_KEY = "dungeontrain.leaderboard.you";

    /** Translation key for the closing line shown to a reader who is not on the board. */
    public static final String YOU_UNRANKED_KEY = "dungeontrain.leaderboard.you_unranked";

    /** Closing line for a reader who IS on the board, but too far down for the relay to place exactly. */
    public static final String YOU_BEYOND_KEY = "dungeontrain.leaderboard.you_beyond";

    public static Optional<LeaderboardCategory> byId(String id) {
        if (id == null) return Optional.empty();
        for (LeaderboardCategory c : values()) {
            if (c.id.equals(id)) return Optional.of(c);
        }
        return Optional.empty();
    }

    /**
     * A score as it appears in the book's right-hand column. Deliberately plain digits with no
     * thousands separator: the separator is locale-dependent and the column is not — a book page
     * built for one reader is read by whoever picks it up next.
     */
    public String render(long score) {
        return switch (format) {
            case DURATION -> duration(score);
            case MONEY -> "$" + score;
            // No space before the unit: the column is right-justified against a fixed margin, and
            // every pixel it does not spend is one a long name gets to keep.
            case DISTANCE -> score + "m";
            case COUNT -> Long.toString(score);
        };
    }

    /**
     * Seconds as the two largest useful units — {@code 3d 4h}, {@code 5h 12m}, {@code 42m},
     * {@code 30s}. Two units keeps the column narrow enough to leave room for a name.
     */
    static String duration(long seconds) {
        if (seconds < 0) seconds = 0;
        long days = seconds / 86400;
        long hours = (seconds % 86400) / 3600;
        long minutes = (seconds % 3600) / 60;
        if (days > 0) return String.format(Locale.ROOT, "%dd %dh", days, hours);
        if (hours > 0) return String.format(Locale.ROOT, "%dh %dm", hours, minutes);
        if (minutes > 0) return String.format(Locale.ROOT, "%dm", minutes);
        return seconds + "s";
    }
}
