package games.brennan.dungeontrain.narrative;

import java.util.Optional;

/**
 * The "moment" a welcome-lightning book is being rolled for. Picks the
 * sub-folder of {@code data/dungeontrain/narratives/starting_books/} the
 * registry rolls from. {@link #DEFAULT} maps to the top-level pool (and is
 * also the fallback for the other contexts when their folder is empty).
 *
 * <p>Resolution rules — at strike-fire time, not enqueue time — live in
 * {@code StartingBookEvents.resolveLoginContext}.</p>
 *
 * <ul>
 *   <li>{@link #DEFAULT} — first-ever play on this installation, OR fallback
 *       when a context-specific folder has no books authored yet.</li>
 *   <li>{@link #NEW_WORLD} — player has played the mod before (gamedir
 *       marker present) but this world has no other players welcomed yet.</li>
 *   <li>{@link #JOINED_WORLD} — first login on a world where at least one
 *       other player has already been welcomed (multiplayer feel).</li>
 *   <li>{@link #RESPAWN} — every (non-End-conquered) respawn.</li>
 *   <li>{@link #NETHER} — first login of a run that <em>starts</em> in the
 *       Nether ({@code dungeon_train_nether} world type). Dimension-routed,
 *       so it takes precedence over the lifecycle contexts above for the
 *       welcome strike — see {@code StartingBookEvents.resolveLoginContext}.</li>
 *   <li>{@link #END} — first login of a run that <em>starts</em> in the End
 *       ({@code dungeon_train_end} world type). Same dimension-routed
 *       precedence as {@link #NETHER}.</li>
 * </ul>
 */
public enum StartingBookContext {

    /** Top-level pool — the existing flat folder. Also the fallback. */
    DEFAULT(""),

    NEW_WORLD("new_world"),
    JOINED_WORLD("joined_world"),
    RESPAWN("respawn"),

    /** Dimension-routed welcome pool for runs that start in the Nether. */
    NETHER("nether"),

    /** Dimension-routed welcome pool for runs that start in the End. */
    END("end"),

    /**
     * A Death Note curse of this player's has landed in its target's world and the ending was never
     * reported (the target logged out, the echo unloaded) — the story is told without one. Also the
     * fallback when an outcome-specific cursed pool below is empty.
     */
    CURSED("cursed"),

    /** A landed curse that ran its course: the author's echo killed the target. */
    CURSED_FULFILLED("cursed_fulfilled"),

    /** A landed curse that was survived: the target killed the author's echo. */
    CURSED_DEFIED("cursed_defied"),

    /**
     * A Love Note of this player's has landed in its target's world and no ending was reported.
     *
     * <p>Note this is the <b>good</b> ending, and the mirror image of {@link #CURSED}: for a curse,
     * "no outcome" means nobody knows how the fight went; for a Love Note it means there was no
     * fight — the echo found them, gave them what it carried, and they parted. Also the fallback
     * when an outcome-specific loved pool below is empty.</p>
     */
    LOVED("loved"),

    /** A landed Love Note the target refused: they killed the echo that came to love them. */
    LOVED_BETRAYED("loved_betrayed"),

    /**
     * A landed Love Note that ended in the target's death. Only reachable when the target attacked
     * the echo first and it defended itself — a loving echo never opens hostilities.
     */
    LOVED_TURNED("loved_turned"),

    /**
     * Duel Note letters, delivered to the <em>echo's</em> player by mailbox (not by a welcome strike):
     * the one who called their echo killed it.
     */
    DUEL_WON_KILL("duel_won_kill"),

    /** …or won it over, and it gave them everything. */
    DUEL_WON_FRIEND("duel_won_friend"),

    /** …or their echo won the duel. */
    DUEL_LOST("duel_lost"),

    /** The openings every duel letter starts with, whatever the outcome; an ending folder above follows. */
    DUEL_OPENING("duel_opening");

    /** Folder name relative to {@code .../starting_books/}. Empty for DEFAULT. */
    private final String folderName;

    StartingBookContext(String folderName) {
        this.folderName = folderName;
    }

    /** Folder name under {@code .../starting_books/}; empty string for DEFAULT. */
    public String folderName() {
        return folderName;
    }

    /**
     * Parse a {@link StartingBookContext} from a user-supplied string (case
     * insensitive). Accepts the enum-name form ({@code "RESPAWN"}) or the
     * folder-name form ({@code "respawn"}, {@code "new_world"}, {@code "joined_world"},
     * {@code "default"}). Returns empty on no match.
     *
     * <p>Used by the {@code /narrative startingbook fire <context>} test
     * command's parser.</p>
     */
    public static Optional<StartingBookContext> fromString(String raw) {
        if (raw == null || raw.isEmpty()) return Optional.empty();
        String norm = raw.trim().toLowerCase();
        if (norm.equals("default")) return Optional.of(DEFAULT);
        for (StartingBookContext ctx : values()) {
            if (ctx.folderName.equals(norm)) return Optional.of(ctx);
            if (ctx.name().toLowerCase().equals(norm)) return Optional.of(ctx);
        }
        return Optional.empty();
    }

    /**
     * Map a {@code StartingDimension} nbt id (the value returned by
     * {@code StartingDimension.nbtId()}) to the dimension-routed welcome
     * context that should fire on first login for a run started in that
     * dimension: {@code "the_nether"} → {@link #NETHER}, {@code "the_end"} →
     * {@link #END}. Everything else — including {@code "overworld"}, an
     * unknown id, or {@code null} — returns {@link Optional#empty()},
     * signalling "no dimension override; use the lifecycle context".
     *
     * <p>Keyed on the raw nbt-id string rather than the
     * {@code StartingDimension} enum so this class keeps its single
     * {@code java.util.Optional} import and stays unit-testable without
     * bootstrapping any Minecraft class. The two literals here mirror
     * {@code StartingDimension.NETHER.nbtId()} / {@code END.nbtId()}.</p>
     */
    public static Optional<StartingBookContext> forDimensionNbtId(String nbtId) {
        if (nbtId == null) return Optional.empty();
        return switch (nbtId) {
            case "the_nether" -> Optional.of(NETHER);
            case "the_end" -> Optional.of(END);
            default -> Optional.empty();
        };
    }

    /**
     * The {@code story_set_completed} set id this folder contributes as a
     * stand-alone "read every book in this folder" advancement, or
     * {@link Optional#empty()} for folders that are delivery-timing buckets
     * rather than a collectible goal.
     *
     * <p><b>The single place a starting-book folder is declared an achievement
     * set.</b> {@code AchievementEvents} loops every context and fires whatever
     * id this returns, so adding a new dimension book-set needs only one
     * {@code case} here — beside the folder + routing that must already exist
     * for the books to be deliverable — plus its advancement JSON and lang.
     * No change to the achievement engine.</p>
     *
     * <ul>
     *   <li>{@link #NETHER} &rarr; {@code "nether_starting_books"} (no advancement currently
     *       listens for this set-completed id)</li>
     *   <li>{@link #END} &rarr; {@code "end_starting_books"} (no advancement currently listens
     *       for this set-completed id)</li>
     *   <li>Lifecycle folders (DEFAULT / NEW_WORLD / JOINED_WORLD / RESPAWN)
     *       &rarr; empty: their books still roll into the grand-slam
     *       {@code all_starting_books} set, but aren't a "collect this folder"
     *       goal on their own.</li>
     * </ul>
     *
     * <p>A non-empty id also marks the folder as dimension-routed
     * (per-installation delivery cycling tracked in {@code PlayerPlayedMarker});
     * the grand-slam check keys off this to pick the right seen-store per
     * folder.</p>
     */
    public Optional<String> achievementSetId() {
        return switch (this) {
            case NETHER -> Optional.of("nether_starting_books");
            case END -> Optional.of("end_starting_books");
            // The cursed folders are earned by cursing another player and having it land, not by
            // playing on — so they must not hold the grand-slam "read every starting book" hostage.
            // Declaring a set id is how a folder opts out of it (and into the per-installation
            // seen-store the cursed cycle uses); no advancement listens for this id.
            case CURSED, CURSED_FULFILLED, CURSED_DEFIED -> Optional.of("cursed_starting_books");
            // Likewise the loved folders — earned by someone else reaching your Love Note's target,
            // not by playing on. Their own set id, so the two note cycles don't share a seen-store.
            case LOVED, LOVED_BETRAYED, LOVED_TURNED -> Optional.of("loved_starting_books");
            // Duel letters are mail about someone else's duel with your echo, never a welcome book.
            case DUEL_WON_KILL, DUEL_WON_FRIEND, DUEL_LOST, DUEL_OPENING -> Optional.of("duel_letters");
            default -> Optional.empty();
        };
    }

    /**
     * True for the folders whose titles the "Welcome Back"
     * ({@code starting_books_all_titles}) milestone requires: every lifecycle
     * folder (no stand-alone {@link #achievementSetId()}) except
     * {@link #JOINED_WORLD}. That one is rolled only at first login on a world
     * where another player was already welcomed — never on a respawn — so a
     * solo player could never collect it, and even on a server it competes
     * with {@link #NEW_WORLD} for the single first-login strike. It still
     * counts toward the grand-slam {@code all_starting_books} set.
     */
    public boolean countsTowardWelcomeBack() {
        return achievementSetId().isEmpty() && this != JOINED_WORLD;
    }

    /** True for the three cursed pools — the Death Note story books, routed by {@code CursedBookFactory}. */
    public boolean isCursed() {
        return this == CURSED || this == CURSED_FULFILLED || this == CURSED_DEFIED;
    }

    /** True for the three loved pools — the Love Note story books, routed by {@code CursedBookFactory}. */
    public boolean isLoved() {
        return this == LOVED || this == LOVED_BETRAYED || this == LOVED_TURNED;
    }

    /**
     * True for any signed-note story pool, of either {@link NoteKind}. These six share the rules
     * that separate them from the lifecycle pools: they are <em>earned</em> rather than reached by
     * playing on, they never fall through to {@link #DEFAULT} (handing out an ordinary welcome book
     * in place of a note's story would be worse than handing out nothing), and they sit out the
     * collection milestones.
     */
    public boolean isNoteStory() {
        return isCursed() || isLoved();
    }

    /** A Duel Note letter folder: mailed to the echo's player, never struck as a welcome book. */
    public boolean isDuelLetter() {
        return this == DUEL_WON_KILL || this == DUEL_WON_FRIEND || this == DUEL_LOST || this == DUEL_OPENING;
    }
}
