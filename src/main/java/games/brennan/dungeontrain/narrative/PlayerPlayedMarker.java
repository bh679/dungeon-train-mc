package games.brennan.dungeontrain.narrative;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Per-installation, per-player record of:
 * <ol>
 *   <li>"has this player been welcomed by the mod before, anywhere?"
 *       (file existence)</li>
 *   <li>How many NEW_WORLD scenarios this player has been through
 *       (counter — drives the every-second-world alternation).</li>
 *   <li>How many JOINED_WORLD scenarios this player has been through
 *       (counter — drives the alternating-from-first joined cadence).</li>
 *   <li>Which Nether/End welcome-book {@code (book, variant)} tuples this
 *       player has already been shown — a one-each "playlist" set that drives
 *       the dimension-welcome cycle in {@code StartingBookEvents}; once a
 *       dimension's whole pool is in this set, new runs in that dimension
 *       fall through to the lifecycle welcome.</li>
 *   <li>Which landed Death Note curses of this player's have already had
 *       their story told — the local half of the cursed-book "one story per
 *       curse" latch (see {@code CursedStoryPool}).</li>
 *   <li>Which top-level welcome books this player has read — drives the
 *       tiered delivery in {@link StartingBookTiers}.</li>
 *   <li>Whether this player has read the perk book, and how many Cosmic Apples
 *       they have eaten towards not needing it ({@link PerkWelcomeBook}).</li>
 * </ol>
 *
 * <p>Backed by a tiny {@link Properties} file at
 * {@code <FMLPaths.GAMEDIR>/dungeontrain/players_seen/<uuid>.properties}.
 * Location is per-Minecraft-installation rather than per-world: a player
 * hopping between singleplayer worlds is marked once, but a player who
 * moves to a different machine looks "new" again — an acceptable trade-off
 * for narrative flavour state.</p>
 *
 * <p>Backwards-compat: an earlier dev iteration of this class wrote a
 * zero-byte {@code <uuid>.flag} file as the "has played" signal. We treat
 * such a flag as {@link #hasPlayed} = true; the next increment will write
 * the new {@code .properties} form alongside it.</p>
 */
public final class PlayerPlayedMarker {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String MOD_DIR = DungeonTrain.MOD_ID;
    private static final String PLAYERS_DIR = "players_seen";
    private static final String PROPS_EXT = ".properties";
    /** Legacy flag-file extension from earlier dev iterations of this class. */
    private static final String LEGACY_FLAG_EXT = ".flag";

    private static final String KEY_NEW_WORLD = "new_world_count";
    private static final String KEY_JOINED_WORLD = "joined_world_count";
    /** Comma-joined set of seen dimension-welcome keys (see {@code StartingBookFactory.dimKey}). */
    private static final String KEY_SEEN_DIMENSION = "seen_dimension_variants";
    /** Comma-joined set of relay note ids whose cursed story this player has already read. */
    private static final String KEY_READ_CURSED_STORIES = "cursed_stories_read";
    /** Comma-joined set of top-level welcome-book basenames this player has read (see StartingBookTiers). */
    private static final String KEY_READ_WELCOME_BOOKS = "welcome_books_read";
    /** Books of flowers already handed over ({@link FlowerTributePool}). */
    private static final String KEY_FLOWER_BOOKS_TAKEN = "flower_books_taken";

    /** Perk book progress ({@link PerkWelcomeBook}); perks test worlds add {@link #TEST_SUFFIX}. */
    private static final String KEY_PERK_BOOK_READ = "perk_book_read";
    private static final String KEY_PERK_APPLES_EATEN = "perk_apples_eaten";
    private static final String TEST_SUFFIX = "_test";

    private PlayerPlayedMarker() {}

    /**
     * True when the player has been welcomed before on this installation
     * — i.e. the marker file (or the legacy flag) exists. Returns
     * {@code false} on any IO error.
     */
    public static boolean hasPlayed(UUID uuid) {
        try {
            return Files.exists(propsPath(uuid)) || Files.exists(legacyFlagPath(uuid));
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] PlayerPlayedMarker: exists() failed for {} — treating as new", uuid, e);
            return false;
        }
    }

    /**
     * Idempotently ensure the marker file exists. Safe to call every
     * welcome strike. Logs (does not throw) on IO failure.
     */
    public static void markPlayed(UUID uuid) {
        State state = read(uuid);
        write(uuid, state);
    }

    /** Current new-world counter for the player (0 when never marked). */
    public static int newWorldCount(UUID uuid) {
        return read(uuid).newWorldCount;
    }

    /** Current joined-world counter (0 when never marked). */
    public static int joinedWorldCount(UUID uuid) {
        return read(uuid).joinedWorldCount;
    }

    /**
     * Increment the new-world counter (+1). Creates the marker file if
     * missing so {@link #hasPlayed} flips to true on the next read.
     */
    public static void incrementNewWorldCount(UUID uuid) {
        State state = read(uuid);
        state.newWorldCount++;
        write(uuid, state);
    }

    /** Increment the joined-world counter (+1). Same write semantics as new. */
    public static void incrementJoinedWorldCount(UUID uuid) {
        State state = read(uuid);
        state.joinedWorldCount++;
        write(uuid, state);
    }

    /**
     * Snapshot of the dimension-welcome {@code (book, variant)} keys this
     * player has already been shown (empty when never marked). Keys are
     * produced by {@code StartingBookFactory.dimKey}. Returns a defensive
     * copy callers may use as a fast {@code contains} set.
     */
    public static Set<String> seenDimensionVariants(UUID uuid) {
        return new LinkedHashSet<>(read(uuid).seenDimensionVariants);
    }

    /**
     * Record that {@code key} (a {@code StartingBookFactory.dimKey}) has been
     * shown to this player. Idempotent — only rewrites the file when the key
     * was not already present; creates the marker file if missing.
     */
    public static void markDimensionVariantSeen(UUID uuid, String key) {
        if (key == null || key.isEmpty()) return;
        State state = read(uuid);
        if (state.seenDimensionVariants.add(key)) {
            write(uuid, state);
        }
    }

    /**
     * Clear this player's seen dimension-welcome set so the Nether/End cycle
     * starts over (used by {@code /narrative startingbook reset}). No write
     * when the set is already empty.
     */
    public static void clearDimensionVariantsSeen(UUID uuid) {
        State state = read(uuid);
        if (!state.seenDimensionVariants.isEmpty()) {
            state.seenDimensionVariants.clear();
            write(uuid, state);
        }
    }

    /**
     * Relay note ids whose cursed story this player has already read (empty when never marked). The
     * local half of the "one story per curse" latch — the relay holds the authoritative one, but a
     * story must not be re-offered while a slow or failed report is still in the outbox.
     *
     * <p>Per-installation on purpose: in this roguelike a death starts a brand-new world, so any
     * per-world store would be orphaned the moment the author dies.</p>
     */
    public static Set<String> readCursedStories(UUID uuid) {
        return new LinkedHashSet<>(read(uuid).readCursedStories);
    }

    /**
     * Record that the cursed story for relay note {@code noteId} has been read. Idempotent — only
     * rewrites the file when the id was not already present.
     */
    public static void markCursedStoryRead(UUID uuid, int noteId) {
        if (noteId <= 0) return;
        State state = read(uuid);
        if (state.readCursedStories.add(Integer.toString(noteId))) {
            write(uuid, state);
        }
    }

    /**
     * The books of flowers this player was already handed on this installation, so none comes twice while the relay
     * has yet to hear of it. Per-installation for the same reason as {@link #readCursedStories}.
     */
    public static Set<String> flowerBooksTaken(UUID uuid) {
        return new LinkedHashSet<>(read(uuid).flowerBooksTaken);
    }

    /** Record that the flower book {@code latch} was handed over. Idempotent. */
    public static void markFlowerBookTaken(UUID uuid, String latch) {
        State state = read(uuid);
        if (state.flowerBooksTaken.add(latch)) write(uuid, state);
    }

    /**
     * Basenames of the top-level welcome books this player has read on this installation (empty
     * when none). Per-installation for the same reason as {@link #readCursedStories}: every death
     * starts a new world, and the tiers must carry on across them.
     */
    public static Set<String> readWelcomeBooks(UUID uuid) {
        return new LinkedHashSet<>(read(uuid).readWelcomeBooks);
    }

    /** Record that welcome book {@code basename} has been read. Idempotent. */
    public static void markWelcomeBookRead(UUID uuid, String basename) {
        if (basename == null || basename.isEmpty()) return;
        State state = read(uuid);
        if (state.readWelcomeBooks.add(basename)) {
            write(uuid, state);
        }
    }

    /** Forget every welcome book this player has read, so delivery starts again at tier 1. */
    public static void clearWelcomeBooksRead(UUID uuid) {
        State state = read(uuid);
        if (!state.readWelcomeBooks.isEmpty()) {
            state.readWelcomeBooks.clear();
            write(uuid, state);
        }
    }

    /** This player's perk book progress, real or the perks test worlds' own. */
    public static PerkWelcomeBook.Progress perkBookProgress(UUID uuid, boolean testWorld) {
        return read(uuid).perkBook(testWorld);
    }

    /** Record that the perk book has been read. Idempotent. */
    public static void markPerkBookRead(UUID uuid, boolean testWorld) {
        updatePerkBook(uuid, testWorld, PerkWelcomeBook.Progress::withRead);
    }

    /** Count {@code apples} more Cosmic Apples eaten (writes nothing once enough are counted). */
    public static void addPerkApplesEaten(UUID uuid, boolean testWorld, int apples) {
        updatePerkBook(uuid, testWorld, p -> p.withApples(apples));
    }

    /** Forget the perk book's progress, as if it had never been read and no apple eaten. */
    public static void clearPerkBookProgress(UUID uuid, boolean testWorld) {
        updatePerkBook(uuid, testWorld, p -> PerkWelcomeBook.Progress.NONE);
    }

    private static void updatePerkBook(UUID uuid, boolean testWorld,
                                       UnaryOperator<PerkWelcomeBook.Progress> change) {
        State state = read(uuid);
        PerkWelcomeBook.Progress before = state.perkBook(testWorld);
        PerkWelcomeBook.Progress after = change.apply(before);
        if (after.equals(before)) return;
        state.setPerkBook(testWorld, after);
        write(uuid, state);
    }

    /** Visible for tests. */
    public static Path propsPath(UUID uuid) {
        return FMLPaths.GAMEDIR.get()
            .resolve(MOD_DIR)
            .resolve(PLAYERS_DIR)
            .resolve(uuid.toString() + PROPS_EXT);
    }

    /**
     * Forget the player entirely — both the {@code .properties} marker and the legacy {@code .flag}
     * — so {@link #hasPlayed} reads false again and the next world welcomes them as a new player.
     * Used by the Video Tools profile reset.
     *
     * @return {@code true} when at least one file was removed.
     */
    public static boolean deleteFor(UUID uuid) throws IOException {
        boolean props = Files.deleteIfExists(propsPath(uuid));
        boolean legacy = Files.deleteIfExists(legacyFlagPath(uuid));
        return props || legacy;
    }

    private static Path legacyFlagPath(UUID uuid) {
        return FMLPaths.GAMEDIR.get()
            .resolve(MOD_DIR)
            .resolve(PLAYERS_DIR)
            .resolve(uuid.toString() + LEGACY_FLAG_EXT);
    }

    /** Plain mutable holder for read-modify-write. */
    static final class State {
        int newWorldCount;
        int joinedWorldCount;
        Set<String> seenDimensionVariants = new LinkedHashSet<>();
        Set<String> readCursedStories = new LinkedHashSet<>();
        Set<String> readWelcomeBooks = new LinkedHashSet<>();
        Set<String> flowerBooksTaken = new LinkedHashSet<>();
        private PerkWelcomeBook.Progress perkBook = PerkWelcomeBook.Progress.NONE;
        private PerkWelcomeBook.Progress perkBookTest = PerkWelcomeBook.Progress.NONE;

        PerkWelcomeBook.Progress perkBook(boolean testWorld) {
            return testWorld ? perkBookTest : perkBook;
        }

        void setPerkBook(boolean testWorld, PerkWelcomeBook.Progress progress) {
            if (testWorld) perkBookTest = progress; else perkBook = progress;
        }
    }

    private static State read(UUID uuid) {
        Path path = propsPath(uuid);
        if (!Files.exists(path)) return new State();
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            props.load(in);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] PlayerPlayedMarker: read failed for {} ({}) — treating as zero", uuid, path, e);
            return new State();
        }
        return fromProperties(props);
    }

    /** The file's contents as state; a missing key reads as never. */
    static State fromProperties(Properties props) {
        State state = new State();
        state.newWorldCount = parseIntOrZero(props.getProperty(KEY_NEW_WORLD));
        state.joinedWorldCount = parseIntOrZero(props.getProperty(KEY_JOINED_WORLD));
        state.seenDimensionVariants = parseKeySet(props.getProperty(KEY_SEEN_DIMENSION));
        state.readCursedStories = parseKeySet(props.getProperty(KEY_READ_CURSED_STORIES));
        state.readWelcomeBooks = parseKeySet(props.getProperty(KEY_READ_WELCOME_BOOKS));
        state.flowerBooksTaken = parseKeySet(props.getProperty(KEY_FLOWER_BOOKS_TAKEN));
        state.setPerkBook(false, parsePerkBook(props, ""));
        state.setPerkBook(true, parsePerkBook(props, TEST_SUFFIX));
        return state;
    }

    private static void write(UUID uuid, State state) {
        Path path = propsPath(uuid);
        Properties props = toProperties(state);
        try {
            Files.createDirectories(path.getParent());
            try (OutputStream out = Files.newOutputStream(path)) {
                props.store(out, "DungeonTrain — per-player welcome-strike state");
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] PlayerPlayedMarker: write failed for {} at {} — {}",
                uuid, path, e.toString());
        }
    }

    /** The whole state as file contents: every field, or a later write would drop it. */
    static Properties toProperties(State state) {
        Properties props = new Properties();
        props.setProperty(KEY_NEW_WORLD, Integer.toString(state.newWorldCount));
        props.setProperty(KEY_JOINED_WORLD, Integer.toString(state.joinedWorldCount));
        props.setProperty(KEY_SEEN_DIMENSION, String.join(",", state.seenDimensionVariants));
        props.setProperty(KEY_READ_CURSED_STORIES, String.join(",", state.readCursedStories));
        props.setProperty(KEY_READ_WELCOME_BOOKS, String.join(",", state.readWelcomeBooks));
        props.setProperty(KEY_FLOWER_BOOKS_TAKEN, String.join(",", state.flowerBooksTaken));
        putPerkBook(props, "", state.perkBook(false));
        putPerkBook(props, TEST_SUFFIX, state.perkBook(true));
        return props;
    }

    private static PerkWelcomeBook.Progress parsePerkBook(Properties props, String suffix) {
        return new PerkWelcomeBook.Progress(
            Boolean.parseBoolean(props.getProperty(KEY_PERK_BOOK_READ + suffix)),
            parseIntOrZero(props.getProperty(KEY_PERK_APPLES_EATEN + suffix)));
    }

    /** Writes nothing for a player with no progress, so the file never mentions it. */
    private static void putPerkBook(Properties props, String suffix, PerkWelcomeBook.Progress progress) {
        if (progress.equals(PerkWelcomeBook.Progress.NONE)) return;
        props.setProperty(KEY_PERK_BOOK_READ + suffix, Boolean.toString(progress.read()));
        props.setProperty(KEY_PERK_APPLES_EATEN + suffix, Integer.toString(progress.applesEaten()));
    }

    private static int parseIntOrZero(String s) {
        if (s == null || s.isEmpty()) return 0;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Parse a comma-joined key list into an insertion-ordered set (empties skipped). */
    private static Set<String> parseKeySet(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split(",")) {
            String k = part.trim();
            if (!k.isEmpty()) out.add(k);
        }
        return out;
    }
}
