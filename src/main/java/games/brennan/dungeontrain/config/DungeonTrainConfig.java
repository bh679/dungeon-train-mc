package games.brennan.dungeontrain.config;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.train.CarriageGenerationConfig;
import games.brennan.dungeontrain.train.CarriageGenerationMode;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.apache.commons.lang3.tuple.Pair;
import org.slf4j.Logger;

/**
 * Server-scoped Forge config for Dungeon Train tunables.
 *
 * Stored in the ONE GLOBAL {@code config/dungeontrain-server.toml} — <b>not</b> per-world. The
 * per-save {@code <save>/serverconfig/} folder is an opt-in override that is empty by default, so
 * every world on an install shares these values and a setting changed in one world changes them all.
 * Two consequences worth remembering: a changed {@code DEFAULT_*} constant does NOT reach an install
 * that already has this file (see {@link #runPendingMigrations()}), and the spec is not loaded at the
 * title screen, where {@code setX} silently no-ops.
 * Registered from {@link games.brennan.dungeontrain.DungeonTrain} constructor.
 *
 * Exposes:
 *   - {@code numCarriages} — rolling-window size, [1, 50]
 *   - {@code speed} — train speed along +X in blocks/second, [0.0, 20.0]
 *   - {@code trainY} — world Y where new trains spawn, [-64, 320]
 *   - {@code generateTracks} — auto-place world-block tracks under the train
 *   - {@code generateTunnels} — auto-place stone-brick tunnels through thick rock
 *   - {@code generationMode} — how {@link games.brennan.dungeontrain.train.CarriagePlacer#typeForIndex}
 *       picks a carriage variant (RANDOM, RANDOM_GROUPED, LOOPING)
 *   - {@code groupSize} — non-flatbed run length for RANDOM_GROUPED, [1, 16]
 */
public final class DungeonTrainConfig {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final int MIN_CARRIAGES = 0;
    public static final int MAX_CARRIAGES = 50;
    public static final int DEFAULT_CARRIAGES = 0;
    /** Seed value passed to TrainAssembler.spawnTrain when config = 0 (auto). The appender retargets immediately on the first tick. */
    public static final int DEFAULT_CARRIAGES_AUTO_SEED = 15;
    /** Lower bound applied to the auto-from-render-distance computation so very low rd doesn't produce a degenerate train. */
    public static final int MIN_CARRIAGES_AUTO_FLOOR = 5;

    public static final double MIN_SPEED = 0.0;
    public static final double MAX_SPEED = 20.0;
    public static final double DEFAULT_SPEED = 2.0;

    public static final int MIN_TRAIN_Y = -64;
    public static final int MAX_TRAIN_Y = 320;
    public static final int DEFAULT_TRAIN_Y = 78;

    public static final boolean DEFAULT_GENERATE_TRACKS = true;
    public static final boolean DEFAULT_GENERATE_TUNNELS = true;

    public static final CarriageGenerationMode DEFAULT_GENERATION_MODE = CarriageGenerationMode.RANDOM_GROUPED;
    public static final int DEFAULT_GROUP_SIZE = CarriageGenerationConfig.DEFAULT_GROUP_SIZE;

    public static final boolean DEFAULT_DIFFICULTY_ENABLED = true;
    public static final int MIN_CARRIAGES_PER_TIER = 1;
    public static final int MAX_CARRIAGES_PER_TIER = 1000;
    public static final int DEFAULT_CARRIAGES_PER_TIER = 20;
    /** Max tier directly requestable via {@code /dungeontrain difficulty <tier>}. */
    public static final int MAX_REQUESTED_DIFFICULTY_TIER = 1000;
    /** Generous symmetric bound for the persisted travelled offset — it's always a computed (target - raw) difference, never set directly. */
    public static final int MIN_DIFFICULTY_TRAVELLED_OFFSET = -1_000_000;
    public static final int MAX_DIFFICULTY_TRAVELLED_OFFSET = 1_000_000;
    public static final int DEFAULT_DIFFICULTY_TRAVELLED_OFFSET = 0;
    public static final boolean DEFAULT_DIFFICULTY_AFFECTS_BABY_MOBS = false;
    /** One freshly spawned rabbit in 250 is the Killer Bunny — see {@code KillerBunnyEvents}. */
    public static final double DEFAULT_KILLER_BUNNY_CHANCE = 1.0 / 250.0;
    public static final double MIN_KILLER_BUNNY_CHANCE = 0.0;
    public static final double MAX_KILLER_BUNNY_CHANCE = 1.0;
    /**
     * One Killer Bunny in ten carries a Monty Python name — double AIN's 5% passive-mob naming roll,
     * so a named Killer Bunny leans toward the Rabbit of Caerbannog. See {@code KillerBunnyNames}.
     */
    public static final double DEFAULT_KILLER_BUNNY_NAME_CHANCE = 0.10;
    public static final double MIN_KILLER_BUNNY_NAME_CHANCE = 0.0;
    public static final double MAX_KILLER_BUNNY_NAME_CHANCE = 1.0;
    public static final int MIN_PROGRESSION_LEVEL_DELAY = 0;
    public static final int MAX_PROGRESSION_LEVEL_DELAY = 100;
    public static final int DEFAULT_PROGRESSION_LEVEL_DELAY = 1;
    public static final boolean DEFAULT_DIFFICULTY_SCALE_HOSTILE_GEAR_PAST_CAP = true;
    public static final boolean DEFAULT_MOB_EXPERIENCE_SCALING_ENABLED = true;
    /** Symmetric bounds for the three mob-XP weights — 0 disables that component, 5 makes it dominant. */
    public static final double MIN_MOB_EXPERIENCE_WEIGHT = 0.0;
    public static final double MAX_MOB_EXPERIENCE_WEIGHT = 5.0;
    public static final double DEFAULT_MOB_EXPERIENCE_PER_STAT_POINT = 0.03;
    public static final double DEFAULT_MOB_EXPERIENCE_PER_ENCHANT_LEVEL = 0.05;
    public static final double DEFAULT_MOB_EXPERIENCE_PER_EFFECT_POINT = 0.20;
    public static final double MIN_MOB_EXPERIENCE_MAX_MULTIPLIER = 1.0;
    public static final double MAX_MOB_EXPERIENCE_MAX_MULTIPLIER = 100.0;
    public static final double DEFAULT_MOB_EXPERIENCE_MAX_MULTIPLIER = 10.0;
    public static final boolean DEFAULT_VILLAGER_TRADE_SCALING_ENABLED = true;
    public static final int MIN_VILLAGER_TRADE_SCALING_MIN_CARRIAGE = 0;
    public static final int MAX_VILLAGER_TRADE_SCALING_MIN_CARRIAGE = 10_000;
    public static final int DEFAULT_VILLAGER_TRADE_SCALING_MIN_CARRIAGE = 30;
    public static final int MIN_VILLAGER_TRADE_SCALING_TIERS_PER_STEP = 1;
    public static final int MAX_VILLAGER_TRADE_SCALING_TIERS_PER_STEP = 100;
    public static final int DEFAULT_VILLAGER_TRADE_SCALING_TIERS_PER_STEP = 5;
    public static final boolean DEFAULT_FIRST_LEVEL_NO_HOSTILES = true;
    public static final boolean DEFAULT_FIRST_LEVEL_EASY_MOBS = true;
    public static final boolean DEFAULT_FIRST_LEVEL_STARTER_LOOT = true;
    /** Each vanilla difficulty is its own profile — separate Ender Chest and carried loadout. */
    public static final boolean DEFAULT_DIFFICULTY_ISOLATED_STASH = true;
    // Onboarding stage lengths in carriages of player progress (independent of carriagesPerTier).
    public static final int MIN_ONBOARDING_STAGE_CARRIAGES = 0;
    public static final int MAX_ONBOARDING_STAGE_CARRIAGES = 1000;
    public static final int DEFAULT_FIRST_LEVEL_NO_HOSTILES_CARRIAGES = 5;
    public static final int DEFAULT_FIRST_LEVEL_EASY_MOBS_CARRIAGES = 5;
    /**
     * The onboarding lengths shipped before {@link #CURRENT_CONFIG_VERSION} 4 (10 + 15 carriages).
     * Read by the v3 -> v4 step of {@link #runPendingMigrations()} to tell a stale shipped default
     * apart from a number an operator chose, and by {@code DtConfigIntegrity} to date the keys.
     */
    public static final int LEGACY_FIRST_LEVEL_NO_HOSTILES_CARRIAGES = 10;
    public static final int LEGACY_FIRST_LEVEL_EASY_MOBS_CARRIAGES = 15;
    /** Config version that shortened the onboarding stages — see {@link #runPendingMigrations()}. */
    public static final int ONBOARDING_LENGTHS_CONFIG_VERSION = 4;

    /** 1-in-N chance that a book dropped by breaking a bookshelf becomes a narrative Random Book. 0 disables. */
    public static final int MIN_RANDOM_BOOK_ONE_IN = 0;
    public static final int MAX_RANDOM_BOOK_ONE_IN = 1_000_000;
    public static final int DEFAULT_RANDOM_BOOK_ONE_IN = 100;

    public static final boolean DEFAULT_DEATH_REPORT_TO_DISCORD = true;

    public static final boolean DEFAULT_FREE_PLAY_NOTICE_TO_DISCORD = true;

    public static final boolean DEFAULT_DEV_MESSAGE_CONSENT_TO_DISCORD = true;
    public static final boolean DEFAULT_PERFORMANCE_HELP_TO_DISCORD = true;

    public static final boolean DEFAULT_ECHO_ENCOUNTER_TO_DISCORD = true;

    public static final boolean DEFAULT_WORLD_JOIN_REPORT_TO_DISCORD = true;

    /** Default for POSTing per-join world-info telemetry (world/train seeds + regen inputs + mods) to the relay. */
    public static final boolean DEFAULT_WORLD_INFO_TO_RELAY = true;

    /** Default for letting retired leaderboard eras (past versions, past years) roll as loot books. */
    public static final boolean DEFAULT_RETIRED_LEADERBOARD_BOOKS = true;

    /** Default master for the community "share books" contribution half (uploading signed books). */
    public static final boolean DEFAULT_SHARE_BOOKS_ENABLED = true;

    /** Default master for the community "shared books" discovery half (found in chest loot). */
    public static final boolean DEFAULT_DISCOVER_SHARED_BOOKS_ENABLED = true;

    /** Default master for the "Death Note" curse book mechanic (local sign/burn + relay sync). */
    public static final boolean DEFAULT_DEATH_NOTES_ENABLED = true;

    /** Default master for the "Love Note" book mechanic — the Death Note's mirror. */
    public static final boolean DEFAULT_LOVE_NOTES_ENABLED = true;

    /** Default master for player-written "lectern letters" (sign a book & quill on a lectern → per-life relay series). */
    public static final boolean DEFAULT_LETTERS_ENABLED = true;

    /**
     * STARTING max chance a rolled chest book comes from the shared community pool. The effective
     * chance scales from 0% (no hardcoded random books read) up to this max (100% of them read), so
     * community books surface only as a world exhausts the hand-authored pool. This max is not fixed:
     * it tapers down from the configured value toward the community pool's fair share {@code P/(P+V)}
     * as the world reads more community books, so late-game loot settles at an even distribution across
     * all books instead of staying community-heavy. Default 0.75.
     */
    public static final double DEFAULT_SHARED_BOOK_LOOT_MAX_CHANCE = 0.75;
    public static final double MIN_SHARED_BOOK_LOOT_CHANCE = 0.0;
    public static final double MAX_SHARED_BOOK_LOOT_CHANCE = 1.0;

    /**
     * Default master for the shared-carriage feature (relay-sourced carriages that travel between worlds).
     *
     * <p>On since the feature's moderation pipeline was proven in play. Like every SERVER value here it
     * lives in the ONE GLOBAL {@code config/dungeontrain-server.toml} (see the class doc) — NOT per-world
     * — so a changed default reaches only installs without that file, and existing ones are reached by
     * {@link #runPendingMigrations()} instead.</p>
     */
    public static final boolean DEFAULT_SHARED_CARRIAGES_ENABLED = true;
    /**
     * Community carriages are now SERVED as well as collected — leasing ships on.
     *
     * <p>It shipped off while the two halves of the feature were not ready at the same time: uploading
     * costs a world's players nothing, while placing someone else's build puts unreviewed geometry into
     * a stranger's run. What has changed is <em>which</em> builds the pool can serve. The relay leases
     * only rows it recorded as {@code source='play'} — carriages captured off a running train, screened
     * and {@code approved} — and never a Train Builder build. Builder builds are a separate system the
     * relay withholds from every lease ({@code LEASE_BUILDER_BUILDS}, off), so opening them later is an
     * ops switch on the relay rather than another mod release: every version already in players' hands
     * follows it too. Community builds circulating between runs is the feature; builder builds joining
     * them is the part still waiting.</p>
     *
     * <p>Paired with a config migration ({@link #runPendingMigrations()} v2→v3): every install that has
     * launched since this key shipped holds a stored {@code false}, which is the old shipped default
     * rather than an operator's decision, so flipping the constant alone would reach new installs only.</p>
     */
    public static final boolean DEFAULT_SHARED_CARRIAGE_LEASING_ENABLED = true;
    /**
     * Train Builder profiles ship ON.
     *
     * <p>They shipped OFF originally, on the reasoning that a builder save is deliberate authored work
     * rather than incidental play capture, so the server should opt in before the first one leaves the
     * machine. In practice no server ever did: the switch was never surfaced anywhere a player or
     * operator would meet it, so "My Builds" told every player their world had the feature off and no
     * build was ever uploaded by anyone.</p>
     *
     * <p>The protection was redundant anyway. Uploading is independently gated on the player's own
     * network consent ({@code NetworkConsentMirror}), which they own, can see, and can revoke at any
     * time — and a build stays private to its author until they deliberately submit it. That is the
     * consent that was doing the real work; this switch only ever added a second lock with nobody
     * holding the key. It stays as an operator override for servers that want profiles off.</p>
     */
    public static final boolean DEFAULT_BUILDER_PROFILE_ENABLED = true;
    /**
     * A shared-carriage slot splits three ways: a relay build by anyone (pool), a relay build by a
     * player in this world (own), and a fresh unbuilt template (the remainder). Defaults are
     * 65% / 30% / 5% — most slots show the community's work, a healthy share hands players their own
     * back, and a steady trickle of blank canvases keeps entering the pool.
     */
    /** One Bedrock dimensional carriage in five drifts; the rest are the plain template. */
    public static final double DEFAULT_SHARED_ROOM_CHANCE = 0.20;
    /**
     * The room drift chance shipped before {@link #CURRENT_CONFIG_VERSION} 6 (one in fifteen). Read by the
     * v5 -> v6 step of {@link #runPendingMigrations()} to tell a stale shipped default from an operator's pick.
     */
    public static final double LEGACY_SHARED_ROOM_CHANCE = 1.0 / 15.0;
    public static final double MIN_SHARED_ROOM_CHANCE = 0.0;
    public static final double MAX_SHARED_ROOM_CHANCE = 1.0;
    /** One Group carriage in ten drifts — one group-long build travelling the relay whole. */
    public static final double DEFAULT_SHARED_GROUP_CHANCE = 0.10;
    /**
     * The Group drift chance shipped before {@link #CURRENT_CONFIG_VERSION} 5 (one in fifty). Read by the
     * v4 -> v5 step of {@link #runPendingMigrations()} to tell a stale shipped default from an operator's pick.
     */
    public static final double LEGACY_SHARED_GROUP_CHANCE = 0.02;
    public static final double MIN_SHARED_GROUP_CHANCE = 0.0;
    public static final double MAX_SHARED_GROUP_CHANCE = 1.0;
    public static final double DEFAULT_SHARED_CARRIAGE_POOL_CHANCE = 0.65;
    public static final double MIN_SHARED_CARRIAGE_POOL_CHANCE = 0.0;
    public static final double MAX_SHARED_CARRIAGE_POOL_CHANCE = 1.0;
    /** Default probability a shared-carriage slot places a build authored by a player in this world. */
    public static final int DEFAULT_SHARED_CARRIAGE_MAX_ENTITIES = 64;
    public static final int MIN_SHARED_CARRIAGE_MAX_ENTITIES = 0;
    public static final int MAX_SHARED_CARRIAGE_MAX_ENTITIES = 512;
    public static final double DEFAULT_SHARED_CARRIAGE_OWN_CHANCE = 0.30;
    public static final double MIN_SHARED_CARRIAGE_OWN_CHANCE = 0.0;
    public static final double MAX_SHARED_CARRIAGE_OWN_CHANCE = 1.0;

    /**
     * How many whole CARRIAGE GROUPS a book's loot carriage must scroll behind before the shared-book
     * loot selector treats it as "unloaded" and may serve an already-served-but-unread community book
     * again in the same life. Below that distance a book served this life is never repeated.
     *
     * <p>Expressed in groups rather than raw carriages so the rule tracks the train's real structure —
     * a group is {@link #getGroupSize()} carriages, the run between flatbed separators — instead of an
     * arbitrary carriage count that means different things at different group sizes. Resolved to
     * carriages by {@link #getSharedBookRepeatCarriages()}.</p>
     *
     * <p>Default 2. One group was tried first and proved too permissive at the boundary: a player riding
     * a moving train can clear a single group BETWEEN two pickups, so once the servable pool was nearly
     * exhausted the escape would re-admit a book they had just been handed (observed as back-to-back
     * repeats in play). Two groups keeps the escape generous without allowing that.</p>
     */
    public static final int DEFAULT_SHARED_BOOK_REPEAT_GROUPS = 2;
    public static final int MIN_SHARED_BOOK_REPEAT_GROUPS = 1;
    public static final int MAX_SHARED_BOOK_REPEAT_GROUPS = 64;

    /**
     * How many approved books an author must have written for a portal room to lock to them.
     *
     * <p>A room wants a catalogue, not a shelf. Locking to somebody with two books hands those two out
     * over and over, so the Random Player and Random Signature settings draw only from authors above
     * this bar. The Current Player setting has no bar — finding your OWN two books in a room is the
     * point of it — and rotates to a random author for a player who has written nothing.</p>
     *
     * <p>Strictly more than, not at least: 10 means an author needs an eleventh book to qualify.</p>
     */
    public static final int DEFAULT_PORTAL_ROOM_AUTHOR_MIN_BOOKS = 10;
    public static final int MIN_PORTAL_ROOM_AUTHOR_MIN_BOOKS = 0;
    public static final int MAX_PORTAL_ROOM_AUTHOR_MIN_BOOKS = 1000;

    /** Default master for portal rooms whose template asks to stand under a sky of its own. */
    public static final boolean DEFAULT_PORTAL_ROOM_DAYLIGHT = true;

    /**
     * How heavily "a library of the rider's own books" weighs in the dimensional-carriage lottery,
     * against what the authored weights alone would give it — see
     * {@link games.brennan.dungeontrain.portal.PortalOwnShelves}.
     *
     * <p>Two values because the answer depends on the run: below 1 ordinarily, so a player who has
     * written nothing lately is not handed their own shelves over and over, and well above 1 once
     * they have signed a book this run, when finding it on a shelf is the reward. 1 on both is the
     * lottery exactly as authored.</p>
     */
    public static final double DEFAULT_OWN_LIBRARY_CHANCE_SCALE = 0.5;
    public static final double DEFAULT_OWN_LIBRARY_CHANCE_WRITTEN_SCALE = 3.0;
    public static final double MIN_OWN_LIBRARY_CHANCE_SCALE = 0.0;
    public static final double MAX_OWN_LIBRARY_CHANCE_SCALE = 10.0;

    /** Default master for serving approved player-written narrative series back on narrative lecterns. */
    public static final boolean DEFAULT_DISCOVER_NARRATIVES_ENABLED = true;

    /**
     * Fraction of the hand-authored (mod) lectern letters a world must read before player-written
     * narratives start appearing on lecterns at all. Below this the chance is exactly 0; above it the
     * chance ramps up and settles at the pool-size fair share {@code P/(P+V)} (player letters vs mod
     * letters). Default 0.5 — player stories stay hidden until half the built-in content is read.
     */
    public static final double DEFAULT_NARRATIVE_DISCOVERY_RAMP_THRESHOLD = 0.5;
    public static final double MIN_NARRATIVE_DISCOVERY_RAMP_THRESHOLD = 0.0;
    public static final double MAX_NARRATIVE_DISCOVERY_RAMP_THRESHOLD = 1.0;

    public static final boolean DEFAULT_DIFFICULTY_LEVEL_NOTICE_TO_DISCORD = true;

    /** Play the fly-up spawn cinematic the first time each player enters a world. */
    public static final boolean DEFAULT_INTRO_CINEMATIC_ENABLED = true;
    public static final int MIN_INTRO_DURATION_TICKS = 20;
    public static final int MAX_INTRO_DURATION_TICKS = 600;
    public static final int DEFAULT_INTRO_DURATION_TICKS = 120;

    /** Hold the join intro cinematic behind a loading screen until nearby chunks stream in. */
    public static final boolean DEFAULT_INTRO_CINEMATIC_CHUNK_PRELOAD_ENABLED = true;
    /**
     * Off: the spawn/camera-start search only looks at chunks that are already loaded. On: it
     * force-generates each candidate's chunk on the server thread as it did before 0.1004 — which
     * held one player's server for 61 s at join on hilly terrain. Kept as an escape hatch.
     */
    public static final boolean DEFAULT_SPAWN_SEARCH_SYNC_GEN = false;

    /**
     * Schema version of the on-disk config, bumped whenever a shipped default change must reach
     * installs that already have a {@code dungeontrain-server.toml}.
     *
     * <p>NeoForge only writes a default for a key the file is <b>missing</b>; an existing valid value
     * always wins, so changing a {@code DEFAULT_*} constant alone reaches new installs only. This
     * counter is how a default change is actually delivered: {@link #runPendingMigrations()} applies
     * every step above the file's recorded version, then stamps the current one, so each migration
     * runs exactly once per install and a player's later choice is never overwritten.</p>
     *
     * <p>0 = pre-versioning (any file written before this mechanism existed).</p>
     */
    public static final int CURRENT_CONFIG_VERSION = 6;
    public static final int DEFAULT_CONFIG_VERSION = 0;
    public static final int MIN_CONFIG_VERSION = 0;
    public static final int MAX_CONFIG_VERSION = 1_000_000;

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue CONFIG_VERSION;
    public static final ModConfigSpec.IntValue NUM_CARRIAGES;
    public static final ModConfigSpec.DoubleValue SPEED;
    public static final ModConfigSpec.IntValue TRAIN_Y;
    public static final ModConfigSpec.BooleanValue GENERATE_TRACKS;
    public static final ModConfigSpec.BooleanValue GENERATE_TUNNELS;
    public static final ModConfigSpec.EnumValue<CarriageGenerationMode> GENERATION_MODE;
    public static final ModConfigSpec.IntValue GROUP_SIZE;
    public static final ModConfigSpec.BooleanValue DIFFICULTY_ENABLED;
    public static final ModConfigSpec.IntValue CARRIAGES_PER_TIER;
    public static final ModConfigSpec.IntValue DIFFICULTY_TRAVELLED_OFFSET;
    public static final ModConfigSpec.BooleanValue DIFFICULTY_AFFECTS_BABY_MOBS;
    public static final ModConfigSpec.IntValue PROGRESSION_LEVEL_DELAY;
    public static final ModConfigSpec.BooleanValue DIFFICULTY_SCALE_HOSTILE_GEAR_PAST_CAP;
    public static final ModConfigSpec.BooleanValue MOB_EXPERIENCE_SCALING_ENABLED;
    public static final ModConfigSpec.DoubleValue MOB_EXPERIENCE_PER_STAT_POINT;
    public static final ModConfigSpec.DoubleValue MOB_EXPERIENCE_PER_ENCHANT_LEVEL;
    public static final ModConfigSpec.DoubleValue MOB_EXPERIENCE_PER_EFFECT_POINT;
    public static final ModConfigSpec.DoubleValue MOB_EXPERIENCE_MAX_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue VILLAGER_TRADE_SCALING_ENABLED;
    public static final ModConfigSpec.IntValue VILLAGER_TRADE_SCALING_MIN_CARRIAGE;
    public static final ModConfigSpec.IntValue VILLAGER_TRADE_SCALING_TIERS_PER_STEP;
    public static final ModConfigSpec.BooleanValue FIRST_LEVEL_NO_HOSTILES;
    public static final ModConfigSpec.IntValue FIRST_LEVEL_NO_HOSTILES_CARRIAGES;
    public static final ModConfigSpec.BooleanValue FIRST_LEVEL_EASY_MOBS;
    public static final ModConfigSpec.IntValue FIRST_LEVEL_EASY_MOBS_CARRIAGES;
    public static final ModConfigSpec.BooleanValue FIRST_LEVEL_STARTER_LOOT;
    public static final ModConfigSpec.BooleanValue DIFFICULTY_ISOLATED_STASH;
    public static final ModConfigSpec.IntValue RANDOM_BOOK_FROM_BOOKSHELF_ONE_IN;
    public static final ModConfigSpec.BooleanValue DEATH_REPORT_TO_DISCORD;
    public static final ModConfigSpec.BooleanValue FREE_PLAY_NOTICE_TO_DISCORD;
    public static final ModConfigSpec.BooleanValue DEV_MESSAGE_CONSENT_TO_DISCORD;
    public static final ModConfigSpec.BooleanValue PERFORMANCE_HELP_TO_DISCORD;
    public static final ModConfigSpec.BooleanValue ECHO_ENCOUNTER_TO_DISCORD;
    public static final ModConfigSpec.BooleanValue WORLD_JOIN_REPORT_TO_DISCORD;
    public static final ModConfigSpec.BooleanValue WORLD_INFO_TO_RELAY;
    public static final ModConfigSpec.BooleanValue RETIRED_LEADERBOARD_BOOKS;
    public static final ModConfigSpec.BooleanValue SHARE_BOOKS_ENABLED;
    public static final ModConfigSpec.BooleanValue DISCOVER_SHARED_BOOKS_ENABLED;
    public static final ModConfigSpec.BooleanValue DEATH_NOTES_ENABLED;
    public static final ModConfigSpec.BooleanValue LOVE_NOTES_ENABLED;
    public static final ModConfigSpec.BooleanValue LETTERS_ENABLED;
    public static final ModConfigSpec.DoubleValue SHARED_BOOK_LOOT_MAX_CHANCE;
    public static final ModConfigSpec.IntValue SHARED_BOOK_REPEAT_GROUPS;
    public static final ModConfigSpec.IntValue PORTAL_ROOM_AUTHOR_MIN_BOOKS;
    public static final ModConfigSpec.BooleanValue PORTAL_ROOM_DAYLIGHT;
    public static final ModConfigSpec.DoubleValue OWN_LIBRARY_CHANCE_SCALE;
    public static final ModConfigSpec.DoubleValue OWN_LIBRARY_CHANCE_WRITTEN_SCALE;
    public static final ModConfigSpec.BooleanValue SHARED_CARRIAGES_ENABLED;
    public static final ModConfigSpec.BooleanValue SHARED_CARRIAGE_LEASING_ENABLED;
    public static final ModConfigSpec.BooleanValue BUILDER_PROFILE_ENABLED;
    public static final ModConfigSpec.DoubleValue SHARED_CARRIAGE_POOL_CHANCE;
    public static final ModConfigSpec.DoubleValue SHARED_ROOM_CHANCE;
    public static final ModConfigSpec.DoubleValue SHARED_GROUP_CHANCE;
    public static final ModConfigSpec.DoubleValue KILLER_BUNNY_CHANCE;
    public static final ModConfigSpec.DoubleValue KILLER_BUNNY_NAME_CHANCE;
    public static final ModConfigSpec.DoubleValue SHARED_CARRIAGE_OWN_CHANCE;
    public static final ModConfigSpec.IntValue SHARED_CARRIAGE_MAX_ENTITIES;
    public static final ModConfigSpec.BooleanValue DISCOVER_NARRATIVES_ENABLED;
    public static final ModConfigSpec.DoubleValue NARRATIVE_DISCOVERY_RAMP_THRESHOLD;
    public static final ModConfigSpec.BooleanValue DIFFICULTY_LEVEL_NOTICE_TO_DISCORD;
    public static final ModConfigSpec.BooleanValue INTRO_CINEMATIC_ENABLED;
    public static final ModConfigSpec.IntValue INTRO_CINEMATIC_DURATION_TICKS;
    public static final ModConfigSpec.BooleanValue INTRO_CINEMATIC_CHUNK_PRELOAD_ENABLED;
    public static final ModConfigSpec.BooleanValue SPAWN_SEARCH_SYNC_GEN;

    static {
        Pair<Holder, ModConfigSpec> pair = new ModConfigSpec.Builder()
                .configure(DungeonTrainConfig::build);
        SPEC = pair.getRight();
        CONFIG_VERSION = pair.getLeft().configVersion;
        NUM_CARRIAGES = pair.getLeft().numCarriages;
        SPEED = pair.getLeft().speed;
        TRAIN_Y = pair.getLeft().trainY;
        GENERATE_TRACKS = pair.getLeft().generateTracks;
        GENERATE_TUNNELS = pair.getLeft().generateTunnels;
        GENERATION_MODE = pair.getLeft().generationMode;
        GROUP_SIZE = pair.getLeft().groupSize;
        DIFFICULTY_ENABLED = pair.getLeft().difficultyEnabled;
        CARRIAGES_PER_TIER = pair.getLeft().carriagesPerTier;
        DIFFICULTY_TRAVELLED_OFFSET = pair.getLeft().difficultyTravelledOffset;
        DIFFICULTY_AFFECTS_BABY_MOBS = pair.getLeft().difficultyAffectsBabyMobs;
        PROGRESSION_LEVEL_DELAY = pair.getLeft().progressionLevelDelay;
        DIFFICULTY_SCALE_HOSTILE_GEAR_PAST_CAP = pair.getLeft().difficultyScaleHostileGearPastCap;
        MOB_EXPERIENCE_SCALING_ENABLED = pair.getLeft().mobExperienceScalingEnabled;
        MOB_EXPERIENCE_PER_STAT_POINT = pair.getLeft().mobExperiencePerStatPoint;
        MOB_EXPERIENCE_PER_ENCHANT_LEVEL = pair.getLeft().mobExperiencePerEnchantLevel;
        MOB_EXPERIENCE_PER_EFFECT_POINT = pair.getLeft().mobExperiencePerEffectPoint;
        MOB_EXPERIENCE_MAX_MULTIPLIER = pair.getLeft().mobExperienceMaxMultiplier;
        VILLAGER_TRADE_SCALING_ENABLED = pair.getLeft().villagerTradeScalingEnabled;
        VILLAGER_TRADE_SCALING_MIN_CARRIAGE = pair.getLeft().villagerTradeScalingMinCarriage;
        VILLAGER_TRADE_SCALING_TIERS_PER_STEP = pair.getLeft().villagerTradeScalingTiersPerStep;
        FIRST_LEVEL_NO_HOSTILES = pair.getLeft().firstLevelNoHostiles;
        FIRST_LEVEL_NO_HOSTILES_CARRIAGES = pair.getLeft().firstLevelNoHostilesCarriages;
        FIRST_LEVEL_EASY_MOBS = pair.getLeft().firstLevelEasyMobs;
        FIRST_LEVEL_EASY_MOBS_CARRIAGES = pair.getLeft().firstLevelEasyMobsCarriages;
        FIRST_LEVEL_STARTER_LOOT = pair.getLeft().firstLevelStarterLoot;
        DIFFICULTY_ISOLATED_STASH = pair.getLeft().difficultyIsolatedStash;
        RANDOM_BOOK_FROM_BOOKSHELF_ONE_IN = pair.getLeft().randomBookFromBookshelfOneIn;
        DEATH_REPORT_TO_DISCORD = pair.getLeft().deathReportToDiscord;
        FREE_PLAY_NOTICE_TO_DISCORD = pair.getLeft().freePlayNoticeToDiscord;
        DEV_MESSAGE_CONSENT_TO_DISCORD = pair.getLeft().devMessageConsentToDiscord;
        PERFORMANCE_HELP_TO_DISCORD = pair.getLeft().performanceHelpToDiscord;
        ECHO_ENCOUNTER_TO_DISCORD = pair.getLeft().echoEncounterToDiscord;
        WORLD_JOIN_REPORT_TO_DISCORD = pair.getLeft().worldJoinReportToDiscord;
        WORLD_INFO_TO_RELAY = pair.getLeft().worldInfoToRelay;
        RETIRED_LEADERBOARD_BOOKS = pair.getLeft().retiredLeaderboardBooks;
        SHARE_BOOKS_ENABLED = pair.getLeft().shareBooksEnabled;
        DISCOVER_SHARED_BOOKS_ENABLED = pair.getLeft().discoverSharedBooksEnabled;
        DEATH_NOTES_ENABLED = pair.getLeft().deathNotesEnabled;
        LOVE_NOTES_ENABLED = pair.getLeft().loveNotesEnabled;
        LETTERS_ENABLED = pair.getLeft().lettersEnabled;
        SHARED_BOOK_LOOT_MAX_CHANCE = pair.getLeft().sharedBookLootMaxChance;
        SHARED_BOOK_REPEAT_GROUPS = pair.getLeft().sharedBookRepeatGroups;
        PORTAL_ROOM_AUTHOR_MIN_BOOKS = pair.getLeft().portalRoomAuthorMinBooks;
        PORTAL_ROOM_DAYLIGHT = pair.getLeft().portalRoomDaylight;
        OWN_LIBRARY_CHANCE_SCALE = pair.getLeft().ownLibraryChanceScale;
        OWN_LIBRARY_CHANCE_WRITTEN_SCALE = pair.getLeft().ownLibraryChanceWrittenScale;
        SHARED_CARRIAGES_ENABLED = pair.getLeft().sharedCarriagesEnabled;
        SHARED_CARRIAGE_LEASING_ENABLED = pair.getLeft().sharedCarriageLeasingEnabled;
        BUILDER_PROFILE_ENABLED = pair.getLeft().builderProfileEnabled;
        SHARED_CARRIAGE_POOL_CHANCE = pair.getLeft().sharedCarriagePoolChance;
        SHARED_ROOM_CHANCE = pair.getLeft().sharedRoomChance;
        SHARED_GROUP_CHANCE = pair.getLeft().sharedGroupChance;
        KILLER_BUNNY_CHANCE = pair.getLeft().killerBunnyChance;
        KILLER_BUNNY_NAME_CHANCE = pair.getLeft().killerBunnyNameChance;
        SHARED_CARRIAGE_OWN_CHANCE = pair.getLeft().sharedCarriageOwnChance;
        SHARED_CARRIAGE_MAX_ENTITIES = pair.getLeft().sharedCarriageMaxEntities;
        DISCOVER_NARRATIVES_ENABLED = pair.getLeft().discoverNarrativesEnabled;
        NARRATIVE_DISCOVERY_RAMP_THRESHOLD = pair.getLeft().narrativeDiscoveryRampThreshold;
        DIFFICULTY_LEVEL_NOTICE_TO_DISCORD = pair.getLeft().difficultyLevelNoticeToDiscord;
        INTRO_CINEMATIC_ENABLED = pair.getLeft().introCinematicEnabled;
        INTRO_CINEMATIC_DURATION_TICKS = pair.getLeft().introCinematicDurationTicks;
        INTRO_CINEMATIC_CHUNK_PRELOAD_ENABLED = pair.getLeft().introCinematicChunkPreloadEnabled;
        SPAWN_SEARCH_SYNC_GEN = pair.getLeft().spawnSearchSyncGen;
    }

    private DungeonTrainConfig() {}

    private static Holder build(ModConfigSpec.Builder b) {
        ModConfigSpec.IntValue configVersion = b
                .comment("Internal bookkeeping — do not edit. Records which one-time config migrations have already",
                        "been applied to this file, so a changed default can reach an install that already has a",
                        "config written. Lowering it re-runs those migrations and may overwrite your settings.")
                .defineInRange("configVersion", DEFAULT_CONFIG_VERSION, MIN_CONFIG_VERSION, MAX_CONFIG_VERSION);
        b.push("train");
        ModConfigSpec.IntValue numCarriages = b
                .comment("Carriages visible in the rolling window around each player. Set to 0 to auto-scale to each player's render distance (recommended). Positive values pin the count; e.g. 15 = 5 groups at the default groupSize of 3.")
                .defineInRange("numCarriages", DEFAULT_CARRIAGES, MIN_CARRIAGES, MAX_CARRIAGES);
        ModConfigSpec.DoubleValue speed = b
                .comment("Train speed along +X in blocks per second.")
                .defineInRange("speed", DEFAULT_SPEED, MIN_SPEED, MAX_SPEED);
        ModConfigSpec.IntValue trainY = b
                .comment("World Y coordinate where new trains spawn. Applies to the next spawn only; existing trains keep their current Y.")
                .defineInRange("trainY", DEFAULT_TRAIN_Y, MIN_TRAIN_Y, MAX_TRAIN_Y);
        ModConfigSpec.BooleanValue generateTracks = b
                .comment("Auto-generate stone-brick tracks, rails, and bridge pillars under every active train.")
                .define("generateTracks", DEFAULT_GENERATE_TRACKS);
        ModConfigSpec.BooleanValue generateTunnels = b
                .comment("Auto-generate stone-brick tunnels with stepped portal entrances where the train runs through thick underground rock.")
                .define("generateTunnels", DEFAULT_GENERATE_TUNNELS);
        ModConfigSpec.EnumValue<CarriageGenerationMode> generationMode = b
                .comment("How carriage variants are chosen. RANDOM = each index picks one of the built-in types at random (seeded per-world for determinism). RANDOM_GROUPED = groups of N random non-flatbed carriages separated by a flatbed. LOOPING = original cycle (STANDARD → WINDOWED → FLATBED).")
                .defineEnum("generationMode", DEFAULT_GENERATION_MODE);
        ModConfigSpec.IntValue groupSize = b
                .comment("Non-flatbed run length for RANDOM_GROUPED: every Nth carriage becomes a flatbed separator. Ignored by RANDOM and LOOPING modes.")
                .defineInRange("groupSize", DEFAULT_GROUP_SIZE,
                        CarriageGenerationConfig.MIN_GROUP_SIZE,
                        CarriageGenerationConfig.MAX_GROUP_SIZE);
        b.pop();
        b.push("difficulty");
        ModConfigSpec.BooleanValue difficultyEnabled = b
                .comment("Enable carriage-index-based difficulty progression. When true, mobs spawned by carriage variants receive armor, weapons, potion effects, and enchantments based on their carriage's tier.")
                .define("difficultyEnabled", DEFAULT_DIFFICULTY_ENABLED);
        ModConfigSpec.IntValue carriagesPerTier = b
                .comment("Number of carriages per tier step. tierIndex = floor(abs(pIdx) / carriagesPerTier), clamped to the loaded tier list. Game default 20; set to 1 for fast-paced/testing progression.")
                .defineInRange("carriagesPerTier", DEFAULT_CARRIAGES_PER_TIER, MIN_CARRIAGES_PER_TIER, MAX_CARRIAGES_PER_TIER);
        ModConfigSpec.IntValue difficultyTravelledOffset = b
                .comment("Signed offset (in carriages) added to every player's live travelled-carriage progress for difficulty purposes: the game behaves as if each player had travelled this many extra carriages. Shifts the boarding HUD (Diff-Car + Diff-Level), the onboarding stages (no-hostiles/slimes), mob gearing, villager trade caps, carriage-distance achievements, and Discord level-up posts — all together. 0 (default) = fully automatic. Set via /dungeontrain difficulty <tier>, which recomputes this as (target carriages for the requested tier - current raw progress) so the effective tier becomes exactly what was requested at that moment; the offset then stays fixed while real travel keeps moving the effective value, until the next command invocation re-anchors it. /dungeontrain difficulty auto resets this to 0. This entry is a MIRROR of per-world state (stored in the world's dungeontrain_world.dat): it is re-read from the world you load, so an offset set in one world never carries into another, and it is cleared when a new run starts (respawn after death, when you're the only player online). Does NOT affect the deterministic per-carriage world-gen tier (that keys off carriage position, not player progress).")
                .defineInRange("difficultyTravelledOffset", DEFAULT_DIFFICULTY_TRAVELLED_OFFSET, MIN_DIFFICULTY_TRAVELLED_OFFSET, MAX_DIFFICULTY_TRAVELLED_OFFSET);
        ModConfigSpec.BooleanValue difficultyAffectsBabyMobs = b
                .comment("When true, baby mobs (zombies, piglins, etc.) also receive difficulty gear and effects. Default false to avoid silly visuals (baby zombies in netherite).")
                .define("difficultyAffectsBabyMobs", DEFAULT_DIFFICULTY_AFFECTS_BABY_MOBS);
        ModConfigSpec.DoubleValue killerBunnyChance = b
                .comment("The probability a freshly spawned rabbit — on the train or anywhere in the world — is the Killer Bunny:",
                        "the vanilla hostile rabbit variant that hunts players and wolves. Rolled once per rabbit when it first",
                        "spawns; never on Peaceful or during the opening no-hostiles stretch. Default 1/250 (0.004). 0 disables it.")
                .defineInRange("killerBunnyChance", DEFAULT_KILLER_BUNNY_CHANCE,
                        MIN_KILLER_BUNNY_CHANCE, MAX_KILLER_BUNNY_CHANCE);
        ModConfigSpec.DoubleValue killerBunnyNameChance = b
                .comment("The probability a Killer Bunny spawns carrying a name from Monty Python and the Holy Grail (Rabbit of",
                        "Caerbannog, Tim's Pet, Run Away, ...). Rolled once when the rabbit turns killer. On a miss the rabbit",
                        "keeps whatever name Adventure Item Names already gave it, or vanilla's plain 'The Killer Bunny'.",
                        "Default 0.1, twice AIN's passive-mob naming rate. 0 never names it, 1 always does.")
                .defineInRange("killerBunnyNameChance", DEFAULT_KILLER_BUNNY_NAME_CHANCE,
                        MIN_KILLER_BUNNY_NAME_CHANCE, MAX_KILLER_BUNNY_NAME_CHANCE);
        ModConfigSpec.IntValue progressionLevelDelay = b
                .comment("Delay difficulty progression by this many levels (tiers). The effective Diff-Level driving mob gear, potion effects, villager trade caps, and the boarding HUD becomes max(0, rawTier - this), where rawTier = floor(abs(travelled) / carriagesPerTier). Default 1 = the whole difficulty curve arrives one level later. 0 = no delay (original curve).")
                .defineInRange("progressionLevelDelay", DEFAULT_PROGRESSION_LEVEL_DELAY, MIN_PROGRESSION_LEVEL_DELAY, MAX_PROGRESSION_LEVEL_DELAY);
        ModConfigSpec.BooleanValue difficultyScaleHostileGearPastCap = b
                .comment("When true, hostile carriage mobs keep gaining gear strength after their armor/weapon material caps at netherite (difficulty level 50): each rolled equipment piece gets a flat per-tier primary-stat bonus (attack damage on weapons, armor on armor) scaled by how far the tier is past the cap, so difficulty keeps climbing beyond ~level 50 instead of plateauing. Tiers 50 and below are unchanged. Reuses the same AIS stat-scaling PlayerMobs already receive. A bow or crossbow a mob spawns holding has no material to improve, so it scales from level 1. Default true; set false to restore the original behavior where hostile gear stops improving at netherite and held bows stay a plain roll.")
                .define("difficultyScaleHostileGearPastCap", DEFAULT_DIFFICULTY_SCALE_HOSTILE_GEAR_PAST_CAP);
        ModConfigSpec.BooleanValue mobExperienceScalingEnabled = b
                .comment("When true, a monster drops more experience the more dangerous it actually is: its worn gear and active buffs are scored at death and the drop is multiplied by (1 + weighted score), capped at mobExperienceMaxMultiplier. Rewards exactly what difficulty progression hands out — high-level armor and weapons, deep enchantments, and stacked beneficial potion effects — so late-train kills pay for the fight instead of dropping the same handful of XP as a naked mob. Scored off the live mob, so it also covers a naturally-armoured vanilla mob and survives a progress reset. Set false for vanilla experience drops.")
                .define("mobExperienceScalingEnabled", DEFAULT_MOB_EXPERIENCE_SCALING_ENABLED);
        ModConfigSpec.DoubleValue mobExperiencePerStatPoint = b
                .comment("Experience multiplier added per point of the mob's gear stat total (each equipped item contributes its attack damage, or its armor if it has no attack damage; bows and crossbows count 4). Includes the AIS stat bonuses difficulty scaling applies past the netherite cap, so gear keeps paying out beyond level 50. Default 0.03 — a vanilla full-iron zombie totals 15 points, so x1.45. 0 disables the gear-stat component.")
                .defineInRange("mobExperiencePerStatPoint", DEFAULT_MOB_EXPERIENCE_PER_STAT_POINT, MIN_MOB_EXPERIENCE_WEIGHT, MAX_MOB_EXPERIENCE_WEIGHT);
        ModConfigSpec.DoubleValue mobExperiencePerEnchantLevel = b
                .comment("Experience multiplier added per enchantment level across all of the mob's equipment (Sharpness V + Unbreaking III on one sword = 8 levels). Counts levels past the vanilla cap that enchantLevelCap allows at high tiers. Default 0.05. 0 disables the enchantment component.")
                .defineInRange("mobExperiencePerEnchantLevel", DEFAULT_MOB_EXPERIENCE_PER_ENCHANT_LEVEL, MIN_MOB_EXPERIENCE_WEIGHT, MAX_MOB_EXPERIENCE_WEIGHT);
        ModConfigSpec.DoubleValue mobExperiencePerEffectPoint = b
                .comment("Experience multiplier added per level of each BENEFICIAL potion effect active on the mob (Speed I = 1 point, Strength III = 3). Harmful and neutral effects score nothing, so a mob the player has debuffed with Weakness never pays a bonus. Weighted highest of the three because the tiered buffs from difficulty progression are the hardest part of a late-train fight. Default 0.20. 0 disables the effect component.")
                .defineInRange("mobExperiencePerEffectPoint", DEFAULT_MOB_EXPERIENCE_PER_EFFECT_POINT, MIN_MOB_EXPERIENCE_WEIGHT, MAX_MOB_EXPERIENCE_WEIGHT);
        ModConfigSpec.DoubleValue mobExperienceMaxMultiplier = b
                .comment("Hard ceiling on the mob experience multiplier, however well-geared the monster is. Default 10.0 — a zombie tops out at 50 XP. Bounds the throughput of an XP farm on the late train, and stops a single absurdly-statted item from producing an unbounded drop. 1.0 caps every mob at its vanilla experience.")
                .defineInRange("mobExperienceMaxMultiplier", DEFAULT_MOB_EXPERIENCE_MAX_MULTIPLIER, MIN_MOB_EXPERIENCE_MAX_MULTIPLIER, MAX_MOB_EXPERIENCE_MAX_MULTIPLIER);
        ModConfigSpec.BooleanValue difficultyIsolatedStash = b
                .comment("When true, each vanilla difficulty (Peaceful/Easy/Normal/Hard) is its own self-contained profile: it has its own Ender Chest, and — with keepInventory on — its own carried inventory + XP, so gear farmed on an easy run can't be brought to a hard one. Changing difficulty in-game swaps both (the old difficulty's are stored, the new difficulty's are loaded) and tells the player in chat. Normal keeps using the existing un-suffixed storage, so no current stash moves or disappears; the other three difficulties start empty. Companion to the echo partition in PlayerMob (reincarnationDifficultyIsolation), which keeps each difficulty's echoes to itself. Set false to share one stash and one loadout across all difficulties, as builds before this did.")
                .define("difficultyIsolatedStash", DEFAULT_DIFFICULTY_ISOLATED_STASH);
        ModConfigSpec.BooleanValue villagerTradeScalingEnabled = b
                .comment("When true, items SOLD by train villagers scale with the villager's own carriage position: sold gear is (re-)enchanted with power that steps up every villagerTradeScalingTiersPerStep difficulty tiers once the carriage is at least villagerTradeScalingMinCarriage from spawn, receives AIS stat bonuses matching the carriage's difficulty tier (same scaling as mob gear and chest loot), and emerald costs grow with the enchant value (2^(level-1) emeralds per enchant, paid in emerald blocks past 64). Trades bought FROM players and non-emerald costs are unaffected.")
                .define("villagerTradeScalingEnabled", DEFAULT_VILLAGER_TRADE_SCALING_ENABLED);
        ModConfigSpec.IntValue villagerTradeScalingMinCarriage = b
                .comment("Minimum absolute carriage index before villager-sold gear starts getting scaled enchants. Below this, sold items keep their vanilla listing enchants (AIS stats still apply from tier 1). Default 30.")
                .defineInRange("villagerTradeScalingMinCarriage", DEFAULT_VILLAGER_TRADE_SCALING_MIN_CARRIAGE, MIN_VILLAGER_TRADE_SCALING_MIN_CARRIAGE, MAX_VILLAGER_TRADE_SCALING_MIN_CARRIAGE);
        ModConfigSpec.IntValue villagerTradeScalingTiersPerStep = b
                .comment("Difficulty tiers per enchant-power step for villager-sold gear. Enchant power = min(60, 5 + 10 * (1 + positionTier / this)). Default 5 (one step per 5 tiers = every ~100 carriages at default carriagesPerTier).")
                .defineInRange("villagerTradeScalingTiersPerStep", DEFAULT_VILLAGER_TRADE_SCALING_TIERS_PER_STEP, MIN_VILLAGER_TRADE_SCALING_TIERS_PER_STEP, MAX_VILLAGER_TRADE_SCALING_TIERS_PER_STEP);
        ModConfigSpec.BooleanValue firstLevelNoHostiles = b
                .comment("First onboarding stage. When true, hostile (Enemy) mobs authored into carriage interiors do not spawn at all while the lead player is within the first firstLevelNoHostilesCarriages carriages of progress, for a combat-free opening stretch. Passive/neutral carriage mobs (villagers, traders, animals, PlayerMobs) are unaffected. Keys off raw travelled carriages (independent of progressionLevelDelay).")
                .define("firstLevelNoHostiles", DEFAULT_FIRST_LEVEL_NO_HOSTILES);
        ModConfigSpec.IntValue firstLevelNoHostilesCarriages = b
                .comment("Length, in carriages of player progress, of the no-hostiles opening stage (see firstLevelNoHostiles). Default 5. Independent of carriagesPerTier; 0 disables the stage.")
                .defineInRange("firstLevelNoHostilesCarriages", DEFAULT_FIRST_LEVEL_NO_HOSTILES_CARRIAGES, MIN_ONBOARDING_STAGE_CARRIAGES, MAX_ONBOARDING_STAGE_CARRIAGES);
        ModConfigSpec.BooleanValue firstLevelEasyMobs = b
                .comment("Second onboarding stage. When true, hostile (Enemy) mobs authored into carriage interiors are replaced with small slimes (or small magma cubes for nether/raider mobs, per the dungeontrain:first_band_magma_mobs entity-type tag; piglins/piglin brutes in dungeontrain:first_band_nether_only_mobs only become magma cubes in the Nether and otherwise spawn as authored; mobs in dungeontrain:first_band_no_substitute_mobs, e.g. zombified piglins, are never substituted) while the lead player is within the slimes stage — the firstLevelEasyMobsCarriages carriages that follow the no-hostiles stage — giving an easy combat intro. Passive/neutral carriage mobs (villagers, animals, PlayerMobs) are unaffected. Keys off raw travelled carriages (independent of progressionLevelDelay).")
                .define("firstLevelEasyMobs", DEFAULT_FIRST_LEVEL_EASY_MOBS);
        ModConfigSpec.IntValue firstLevelEasyMobsCarriages = b
                .comment("Length, in carriages of player progress, of the slimes stage (see firstLevelEasyMobs), starting after the no-hostiles stage. Default 5. Independent of carriagesPerTier; 0 disables the stage.")
                .defineInRange("firstLevelEasyMobsCarriages", DEFAULT_FIRST_LEVEL_EASY_MOBS_CARRIAGES, MIN_ONBOARDING_STAGE_CARRIAGES, MAX_ONBOARDING_STAGE_CARRIAGES);
        ModConfigSpec.BooleanValue firstLevelStarterLoot = b
                .comment("When true, carriage-interior chests linked to the rich 'loot' or 'loot_irongold' loot prefabs instead roll the 'starter' prefab while the lead player is still within the gentle opening window (the firstLevelNoHostilesCarriages + firstLevelEasyMobsCarriages carriages spanning both the no-hostiles and slimes stages), so the easy intro hands out starter-tier loot. Other loot prefabs (wood, stone, mining, villager, etc.) are unaffected. Keys off raw travelled carriages (independent of progressionLevelDelay).")
                .define("firstLevelStarterLoot", DEFAULT_FIRST_LEVEL_STARTER_LOOT);
        b.pop();
        b.push("narrative");
        ModConfigSpec.IntValue randomBookFromBookshelfOneIn = b
                .comment("1-in-N chance that each book dropped by breaking a vanilla bookshelf is replaced with a narrative Random Book (from data/dungeontrain/narratives/random_books). Total drop count is unchanged. Default 100 (~1%). Set to 0 to disable.")
                .defineInRange("randomBookFromBookshelfOneIn", DEFAULT_RANDOM_BOOK_ONE_IN, MIN_RANDOM_BOOK_ONE_IN, MAX_RANDOM_BOOK_ONE_IN);
        ModConfigSpec.BooleanValue shareBooksEnabled = b
                .comment("Community shared books — CONTRIBUTION half. When true, signing a book & quill uploads its text to",
                        "the Dungeon Train relay (fire-and-forget) and burns the book away in your hand instead of keeping",
                        "the written copy; approved uploads may later appear in other players' chests. Uploading also",
                        "requires the player's client to have granted network consent (Discord Presence's 'use the",
                        "internet?' prompt). False disables uploading entirely — signing behaves like vanilla.")
                .define("shareBooksEnabled", DEFAULT_SHARE_BOOKS_ENABLED);
        ModConfigSpec.BooleanValue discoverSharedBooksEnabled = b
                .comment("Community shared books — DISCOVERY half. When true, some written books rolled into dungeon chests",
                        "are approved community submissions fetched from the relay, credited to their author, instead of the",
                        "local narrative random-book pool. Server-wide opt-in (not per-player). False keeps chest books",
                        "entirely local. See sharedBookLootMaxChance for the mix.")
                .define("discoverSharedBooksEnabled", DEFAULT_DISCOVER_SHARED_BOOKS_ENABLED);
        ModConfigSpec.BooleanValue deathNotesEnabled = b
                .comment("The \"Death Note\" curse book. When true, signing a book titled \"Death Note\" (any caps/spacing)",
                        "consumes it (burning it away with soul-fire) and marks the player named on its first page: after the",
                        "author later dies, the next time that target reaches the carriage the author died at, a hostile echo of",
                        "the author spawns to hunt them. Syncing the curse across players uses the relay and additionally",
                        "requires network consent (Discord Presence's 'use the internet?' prompt). False disables the mechanic",
                        "entirely — a \"Death Note\" signs like any other book.")
                .define("deathNotesEnabled", DEFAULT_DEATH_NOTES_ENABLED);
        ModConfigSpec.BooleanValue loveNotesEnabled = b
                .comment("The \"Love Note\" book — the Death Note's mirror. When true, signing a book titled \"Love Note\"",
                        "(any caps/spacing) consumes it (burning it away in pink flame) and marks the player named on its",
                        "first page: after the author later dies, the next time that target reaches the carriage the author",
                        "died at, an echo of the author spawns beside them with the highest possible regard — it greets",
                        "rather than attacks, gives them items, and defends them. Syncing uses the relay and additionally",
                        "requires network consent (Discord Presence's 'use the internet?' prompt). False disables the",
                        "mechanic entirely — a \"Love Note\" signs like any other book.")
                .define("loveNotesEnabled", DEFAULT_LOVE_NOTES_ENABLED);
        ModConfigSpec.BooleanValue lettersEnabled = b
                .comment("Player-written lectern letters. When true, right-clicking a lectern with a book & quill opens",
                        "the sign screen; signing it uploads the letter to the Dungeon Train relay as the next entry in your",
                        "current life's narrative series (a new life starts a new series) and burns the book away at the",
                        "lectern. Closing without signing leaves the book & quill on the lectern, unchanged, as an unsigned",
                        "draft — right-click it empty-handed to pick it back up and finish it. Uploading also requires the",
                        "player's client to have granted network consent",
                        "(Discord Presence's 'use the internet?' prompt). False disables the feature — a book & quill placed",
                        "on a lectern behaves like vanilla.")
                .define("lettersEnabled", DEFAULT_LETTERS_ENABLED);
        ModConfigSpec.DoubleValue sharedBookLootMaxChance = b
                .comment("The STARTING maximum per-roll chance that a chest book comes from the shared community pool instead",
                        "of the local narrative pool. The effective chance SCALES with progress: 0% when none of the hardcoded",
                        "random books have been read, rising toward this max once 100% of them have been read — so community",
                        "books surface only as a world exhausts the hand-authored pool. This max also TAPERS over time: as the",
                        "world reads more community books it eases from the configured value toward the pool's fair share",
                        "(community books / all books), so late-game loot settles at an even distribution rather than staying",
                        "community-heavy. Default 0.75 (max 75%). Set 0.0 to disable shared books in loot. If the shared pool",
                        "is empty or the relay is unreachable, the roll silently falls back to the local pool regardless.")
                .defineInRange("sharedBookLootMaxChance", DEFAULT_SHARED_BOOK_LOOT_MAX_CHANCE,
                        MIN_SHARED_BOOK_LOOT_CHANCE, MAX_SHARED_BOOK_LOOT_CHANCE);
        ModConfigSpec.IntValue sharedBookRepeatGroups = b
                .comment("How far behind (in whole CARRIAGE GROUPS) a community book's loot carriage must scroll before",
                        "the same book can appear again for a player in the same life. The shared-book loot selector never",
                        "hands a player a book it already gave them this life UNLESS the book is still unread AND its",
                        "carriage is at least this many groups behind their current position. A group is `groupSize`",
                        "carriages (the run between flatbed separators), so this tracks the train's real structure rather",
                        "than a fixed carriage count. Higher = books repeat less often within a life. Default 2 — 1 was",
                        "tried and proved too permissive: a player on a moving train can clear a single group between two",
                        "pickups, so a nearly-exhausted pool could hand back a book they had just received.")
                .defineInRange("sharedBookRepeatGroups", DEFAULT_SHARED_BOOK_REPEAT_GROUPS,
                        MIN_SHARED_BOOK_REPEAT_GROUPS, MAX_SHARED_BOOK_REPEAT_GROUPS);
        ModConfigSpec.IntValue portalRoomAuthorMinBooks = b
                .comment("How many approved community books an author must have written before a dimensional carriage whose Books",
                        "setting is `player` or `signature` will lock to them. Strictly MORE than this, so 10 means an",
                        "eleventh book is needed to qualify. A room wants a catalogue rather than a shelf: locking to",
                        "somebody with two books hands those two out over and over. The `self` setting ignores this — finding",
                        "your own books in a room is the point of it — and falls back to a random qualifying author for the",
                        "many players who have written nothing. Lower this on a small or private server where nobody has",
                        "written ten books yet; 0 lets any author with a single book fill a room.")
                .defineInRange("portalRoomAuthorMinBooks", DEFAULT_PORTAL_ROOM_AUTHOR_MIN_BOOKS,
                        MIN_PORTAL_ROOM_AUTHOR_MIN_BOOKS, MAX_PORTAL_ROOM_AUTHOR_MIN_BOOKS);
        ModConfigSpec.BooleanValue portalRoomDaylight = b
                .comment("Light dimensional carriages whose template asks for a sky. Only templates that opt in are affected",
                        "(the Sky segment of their `mode` tag); every other room is lit exactly as before. Each player's",
                        "own lightmap is lifted toward that sky while they are inside the room, and eased back as they",
                        "leave — no block is changed, no light is stored, and no game logic (mob spawns, the clock) is",
                        "affected. Set false to turn the whole mechanism off, which also switches off the vanilla",
                        "lighting hook it installs — worth trying first if another lighting mod misbehaves.",
                        "Default true.")
                .define("portalRoomDaylight", DEFAULT_PORTAL_ROOM_DAYLIGHT);
        ModConfigSpec.DoubleValue ownLibraryChanceScale = b
                .comment("How often a dimensional carriage turns out to be a library of the rider's OWN books, against what",
                        "the room weights alone would give. Applies while the rider has NOT written a book this run. 0.5",
                        "halves that outcome's weight in the lottery and every other dimension takes up the difference in",
                        "proportion; 1 leaves the lottery exactly as authored; 0 means never. Default 0.5.")
                .defineInRange("ownLibraryChanceScale", DEFAULT_OWN_LIBRARY_CHANCE_SCALE,
                        MIN_OWN_LIBRARY_CHANCE_SCALE, MAX_OWN_LIBRARY_CHANCE_SCALE);
        ModConfigSpec.DoubleValue ownLibraryChanceWrittenScale = b
                .comment("The same weight once the rider HAS written a book this run — finding it on a shelf is the reward.",
                        "3 triples the own-books library's weight in the lottery, at the cost of every other dimension in",
                        "proportion. It lasts until they walk into a library of their own books, then drops back to",
                        "ownLibraryChanceScale until they write another. A carriage rolled while this applied keeps its",
                        "room. Default 3.")
                .defineInRange("ownLibraryChanceWrittenScale", DEFAULT_OWN_LIBRARY_CHANCE_WRITTEN_SCALE,
                        MIN_OWN_LIBRARY_CHANCE_SCALE, MAX_OWN_LIBRARY_CHANCE_SCALE);
        ModConfigSpec.BooleanValue discoverNarrativesEnabled = b
                .comment("Serve approved player-written narrative series back on narrative lecterns. When true, a lectern",
                        "may (weighted + tapered like shared-book loot, at LETTER granularity) lock to a player's narrative",
                        "instead of a hand-authored mod story, advancing through its letters world-wide as they are read.",
                        "Discovery is server-wide with no per-player consent — served narratives are already approved/public.",
                        "False disables it — lecterns serve only the hand-authored mod stories, exactly as before.")
                .define("discoverNarrativesEnabled", DEFAULT_DISCOVER_NARRATIVES_ENABLED);
        ModConfigSpec.DoubleValue narrativeDiscoveryRampThreshold = b
                .comment("How much of the hand-authored (mod) lectern content a world must read before player-written",
                        "narratives start appearing on lecterns at all. Measured as mod-story LETTERS read / total mod letters.",
                        "Below this fraction the chance is exactly 0; above it the chance ramps up and settles at the pool-size",
                        "fair share P/(P+V) (approved player letters vs mod letters). Default 0.5 — player stories stay hidden",
                        "until half the built-in content is read. 0.0 = ramp from the very first lectern.")
                .defineInRange("narrativeDiscoveryRampThreshold", DEFAULT_NARRATIVE_DISCOVERY_RAMP_THRESHOLD,
                        MIN_NARRATIVE_DISCOVERY_RAMP_THRESHOLD, MAX_NARRATIVE_DISCOVERY_RAMP_THRESHOLD);
        b.pop();
        b.push("carriage");
        ModConfigSpec.BooleanValue sharedCarriagesEnabled = b
                .comment("Shared carriages — relay-sourced carriage builds that travel between worlds. When true, a carriage",
                        "variant flagged in shared-carriages.json either LEASES an existing build from the Dungeon Train relay",
                        "(locked to your world until you leave it or go idle ~1h) or, placed fresh, is UPLOADED to the pool the",
                        "first time a player actually changes it — looting a chest or breaking a loot container does NOT count as",
                        "a change. Uploading also requires the player's client to have granted network consent. Default",
                        "true. Set it false to opt a world out entirely: it then neither leases community builds nor",
                        "uploads its own. NOTE: leasing additionally requires sharedCarriageLeasingEnabled below. Only",
                        "carriages captured off a running train are served; Train Builder builds are a separate system",
                        "the relay withholds from every lease, so submitting one puts it in the queue rather than in a run.",
                        "Bedrock dimensional carriages drift on the same switch: one a player edits is uploaded, and a",
                        "pair planning that same room may be handed another world's copy instead. Authors can keep a room",
                        "out of it with its Drift setting (/dt editor portals <room> drift off).")
                .define("sharedCarriagesEnabled", DEFAULT_SHARED_CARRIAGES_ENABLED);
        ModConfigSpec.BooleanValue sharedCarriageLeasingEnabled = b
                .comment("Whether this world may LEASE community carriages from the relay and place them on its trains.",
                        "Separate from sharedCarriagesEnabled, which governs the other half of the feature: uploading.",
                        "Default true — a shared slot may place a carriage another world built, screened and approved by",
                        "the relay. Set it false to ride only this world's own carriages while still contributing yours.",
                        "With sharedCarriagesEnabled false it does nothing, since the master switch opts the world out of",
                        "the feature entirely. Also gates leasing drifted dimensional carriages (Bedrock rooms).")
                .define("sharedCarriageLeasingEnabled", DEFAULT_SHARED_CARRIAGE_LEASING_ENABLED);
        ModConfigSpec.DoubleValue sharedCarriagePoolChance = b
                .comment("When a shared-carriage slot spawns, the probability it LEASES an existing build by ANY author from",
                        "the relay pool. Together with sharedCarriageOwnChance this splits the slot three ways; whatever is",
                        "left over places a fresh local 'shared' template. Rolled deterministically per carriage so walking",
                        "back over the same stretch of track re-decides identically. Default 0.65. If the pool is empty or the",
                        "relay is unreachable, the slot silently falls back — to an own build if one is ready, else fresh.")
                .defineInRange("sharedCarriagePoolChance", DEFAULT_SHARED_CARRIAGE_POOL_CHANCE,
                        MIN_SHARED_CARRIAGE_POOL_CHANCE, MAX_SHARED_CARRIAGE_POOL_CHANCE);
        ModConfigSpec.DoubleValue sharedRoomChance = b
                .comment("The probability a Bedrock dimensional carriage DRIFTS at all — takes part in the shared pool",
                        "the way a shared carriage slot does. A drifting one uploads when a player edits it and rolls the",
                        "pool/own/fresh split above for whether it arrives as another world's copy; the rest are the plain",
                        "template and never touch the relay. Rolled deterministically per pair. Default 0.20.",
                        "Authors can still veto a room outright with its Drift setting.")
                .defineInRange("sharedRoomChance", DEFAULT_SHARED_ROOM_CHANCE,
                        MIN_SHARED_ROOM_CHANCE, MAX_SHARED_ROOM_CHANCE);
        ModConfigSpec.DoubleValue sharedGroupChance = b
                .comment("The probability a Group carriage (one carriage spanning the whole group) DRIFTS — travels the relay",
                        "as one group-long build. A drifting one uploads whole when a player edits it and rolls the",
                        "pool/own/fresh split above for whether it arrives as another world's copy; the rest are the plain",
                        "Group template and never touch the relay. Rolled deterministically per group. Default 0.10.")
                .defineInRange("sharedGroupChance", DEFAULT_SHARED_GROUP_CHANCE,
                        MIN_SHARED_GROUP_CHANCE, MAX_SHARED_GROUP_CHANCE);
        ModConfigSpec.IntValue sharedCarriageMaxEntities = b
                .comment("How many free ENTITIES (armor stands, item frames, paintings, mobs) a shared carriage may carry",
                        "into the community pool. They are captured with the build, drawn in the web preview, and spawned",
                        "back when another world leases it. The cap bounds both the upload size and what a single build can",
                        "release into someone else's world; anything past it is left behind with a warning. Default 64.",
                        "0 disables entity capture entirely — shared builds then travel as bare blocks, as they did before.")
                .defineInRange("sharedCarriageMaxEntities", DEFAULT_SHARED_CARRIAGE_MAX_ENTITIES,
                        MIN_SHARED_CARRIAGE_MAX_ENTITIES, MAX_SHARED_CARRIAGE_MAX_ENTITIES);
        ModConfigSpec.DoubleValue sharedCarriageOwnChance = b
                .comment("The probability a shared-carriage slot leases back a build authored by a player currently in this",
                        "world — so you meet the rooms you made, rather than losing them into a pool of thousands. A build is",
                        "only reused if nobody else holds it and this world hasn't already placed it. Default 0.30; with the",
                        "0.65 pool default that leaves 5% of slots as fresh unbuilt canvases. If pool + own exceed 1.0 the own",
                        "share is trimmed to fit, and no slot is ever left without something to place.")
                .defineInRange("sharedCarriageOwnChance", DEFAULT_SHARED_CARRIAGE_OWN_CHANCE,
                        MIN_SHARED_CARRIAGE_OWN_CHANCE, MAX_SHARED_CARRIAGE_OWN_CHANCE);
        ModConfigSpec.BooleanValue builderProfileEnabled = b
                .comment("Build profiles \u2014 when true, saving in the Train Builder OR the Train Editor also uploads the",
                        "build to the Dungeon Train relay under the player's name, so their builds follow them between",
                        "worlds and can be submitted for review. Every kind either tool authors is uploaded",
                        "(carriages, rooms, parts, track, tunnels, portal rooms), but only a whole carriage can be submitted",
                        "\u2014 the rest simply live in the player's profile. The editor uploads only templates the",
                        "player authored, never the ones that ship with the mod. Uploading also requires the player's client",
                        "to have granted network consent, and a build stays private to its author until they submit it.",
                        "Default true.")
                .define("builderProfileEnabled", DEFAULT_BUILDER_PROFILE_ENABLED);
        b.pop();
        b.push("discord");
        ModConfigSpec.BooleanValue deathReportToDiscord = b
                .comment("Post a run-summary embed to Discord when a player dies — distance, time, carts, mobs,",
                        "loot, books, plus an image of the most-used weapon and worn armor — mirroring the in-game",
                        "death screen. Requires the bundled Discord Presence mod with a webhookUrl configured in",
                        "config/discordpresence-server.toml. To avoid a duplicate post, also set autoDeathReport=false",
                        "there (this richer report replaces Discord Presence's basic vanilla one).")
                .define("deathReportToDiscord", DEFAULT_DEATH_REPORT_TO_DISCORD);
        ModConfigSpec.BooleanValue freePlayNoticeToDiscord = b
                .comment("Post a short embed to Discord when a player's run first enters Free Play — i.e. they",
                        "switch to creative/spectator, run a non-allowlisted cheat command, or join a world already",
                        "in creative. Posts into that player's Discord thread, naming what tripped Free Play. Fires",
                        "once per run/world. Requires the bundled Discord Presence mod with a webhookUrl configured in",
                        "config/discordpresence-server.toml.")
                .define("freePlayNoticeToDiscord", DEFAULT_FREE_PLAY_NOTICE_TO_DISCORD);
        ModConfigSpec.BooleanValue devMessageConsentToDiscord = b
                .comment("Post a short embed to Discord for the Developer-message consent handshake: one when the",
                        "in-game consent prompt is shown to a player (the Developer has a message waiting), and one",
                        "when the player accepts (types @Dev). Both post into that player's Discord thread. Requires",
                        "the bundled Discord Presence mod with a webhookUrl configured in config/discordpresence-server.toml.")
                .define("devMessageConsentToDiscord", DEFAULT_DEV_MESSAGE_CONSENT_TO_DISCORD);
        ModConfigSpec.BooleanValue performanceHelpToDiscord = b
                .comment("After a player is shown performance advice, post to their Discord thread that it was shown, which",
                        "performance settings they changed after it, and how the game ran before and since. The same goes on",
                        "their lag bug report. Only setting values and frame/tick times are sent, and only for players who",
                        "allow internet use. Requires the bundled Discord Presence mod.")
                .define("performanceHelpToDiscord", DEFAULT_PERFORMANCE_HELP_TO_DISCORD);
        ModConfigSpec.BooleanValue echoEncounterToDiscord = b
                .comment("Post a short 'encounter story' to Discord when a player's run with a REMOTE echo ends — a",
                        "PlayerMob embodying a player who died in another world (requires PlayerMob + Discord Presence's",
                        "cross-world reincarnation bridge). The story names who the echo was and recounts how the player",
                        "interacted with it (met, traded, fought, shoved off the train, killed…). Posts top-level under the",
                        "player's name; requires a webhookUrl in config/discordpresence-server.toml. Local echoes never post.")
                .define("echoEncounterToDiscord", DEFAULT_ECHO_ENCOUNTER_TO_DISCORD);
        ModConfigSpec.BooleanValue worldJoinReportToDiscord = b
                .comment("Append a one-time world-info block to the player-join Discord message: the Dungeon Train",
                        "version, the train generation seed plus the data needed to regenerate the same train, and a",
                        "collapsed (spoiler) list of installed mods + versions. Fires once per world, into the joining",
                        "player's Discord thread — useful for reproducing and debugging a player's run. Requires the",
                        "bundled Discord Presence mod with a webhookUrl configured in config/discordpresence-server.toml.")
                .define("worldJoinReportToDiscord", DEFAULT_WORLD_JOIN_REPORT_TO_DISCORD);
        ModConfigSpec.BooleanValue worldInfoToRelay = b
                .comment("Send a small per-join 'world info' telemetry record to the Dungeon Train relay so the",
                        "private data explorer's Mods and Seeds cards can populate: the world seed, the train",
                        "generation seed plus the inputs needed to regenerate the same train (mode, group size,",
                        "carriage dims, train Y, starting dimension), the Dungeon Train version, the launcher, and",
                        "the list of installed mods + versions and of data packs added to the world. Fires on",
                        "every join (the relay dedupes identical",
                        "records); carries no chat, location, or personal data beyond the Minecraft UUID + name",
                        "already sent to Discord. Independent of worldJoinReportToDiscord.")
                .define("worldInfoToRelay", DEFAULT_WORLD_INFO_TO_RELAY);
        ModConfigSpec.BooleanValue retiredLeaderboardBooks = b
                .comment("Let The Tallyman's loot books also be about RETIRED leaderboards: the one-life boards",
                        "of past game versions (each balancing release retires the current one) and of past",
                        "years. Retired boards are kept forever on the relay; this only decides whether they",
                        "circulate as books here. About one loot book in forty is an Ancient Records book when",
                        "on, and the Stat Room shelves one Ancient Records book per retired era beside the",
                        "current boards.")
                .define("retiredLeaderboardBooks", DEFAULT_RETIRED_LEADERBOARD_BOOKS);
        ModConfigSpec.BooleanValue difficultyLevelNoticeToDiscord = b
                .comment("Post a short embed to Discord each time a player's difficulty tier increases — i.e. they",
                        "have advanced far enough through carriages to reach the next Difficulty Level. Fires once per",
                        "tier per life (tier resets to 0 on death). Posts into the player's Discord thread. Requires",
                        "the bundled Discord Presence mod with a webhookUrl configured in config/discordpresence-server.toml.")
                .define("difficultyLevelNoticeToDiscord", DEFAULT_DIFFICULTY_LEVEL_NOTICE_TO_DISCORD);
        b.pop();
        b.push("intro");
        ModConfigSpec.BooleanValue introCinematicEnabled = b
                .comment("Play a fly-up camera cinematic the first time each player spawns into a world. The player spawns",
                        "standing on a flatbed deck of the moving train; the camera starts at the old ground spawn position,",
                        "rises and eases back while tracking the player. Press Space in-game to skip.")
                .define("introCinematicEnabled", DEFAULT_INTRO_CINEMATIC_ENABLED);
        ModConfigSpec.IntValue introCinematicDurationTicks = b
                .comment("Intro cinematic duration in ticks (20 ticks = 1 second).")
                .defineInRange("introCinematicDurationTicks", DEFAULT_INTRO_DURATION_TICKS,
                        MIN_INTRO_DURATION_TICKS, MAX_INTRO_DURATION_TICKS);
        ModConfigSpec.BooleanValue introCinematicChunkPreloadEnabled = b
                .comment("Before the intro cinematic starts, show a short loading screen and wait for the terrain around",
                        "the shot to finish streaming in, so the fly-up reveals a fully-rendered world instead of chunks",
                        "popping in. Only affects the join intro (not the /dungeontrain cinematic replay). Disable to",
                        "start the cinematic immediately on spawn as before.")
                .define("introCinematicChunkPreloadEnabled", DEFAULT_INTRO_CINEMATIC_CHUNK_PRELOAD_ENABLED);
        ModConfigSpec.BooleanValue spawnSearchSyncGen = b
                .comment("When placing a player's spawn camera beside the track, force-generate each candidate chunk",
                        "on the server thread (pre-0.1004 behaviour). Off (default): only already-loaded chunks are",
                        "searched and the search is time-boxed, so joining never freezes the server. Turn on only if",
                        "you need the wider search and accept multi-second freezes at join on slow worldgen.")
                .define("spawnSearchSyncGen", DEFAULT_SPAWN_SEARCH_SYNC_GEN);
        b.pop();
        return new Holder(configVersion, numCarriages, speed, trainY, generateTracks, generateTunnels, generationMode, groupSize,
                difficultyEnabled, carriagesPerTier, difficultyTravelledOffset, difficultyAffectsBabyMobs, progressionLevelDelay,
                difficultyScaleHostileGearPastCap, difficultyIsolatedStash,
                mobExperienceScalingEnabled, mobExperiencePerStatPoint, mobExperiencePerEnchantLevel,
                mobExperiencePerEffectPoint, mobExperienceMaxMultiplier,
                villagerTradeScalingEnabled, villagerTradeScalingMinCarriage, villagerTradeScalingTiersPerStep,
                firstLevelNoHostiles, firstLevelNoHostilesCarriages, firstLevelEasyMobs, firstLevelEasyMobsCarriages,
                firstLevelStarterLoot, randomBookFromBookshelfOneIn, deathReportToDiscord,
                freePlayNoticeToDiscord, devMessageConsentToDiscord, performanceHelpToDiscord, echoEncounterToDiscord, worldJoinReportToDiscord,
                worldInfoToRelay, retiredLeaderboardBooks, shareBooksEnabled, discoverSharedBooksEnabled, deathNotesEnabled,
                loveNotesEnabled, lettersEnabled,
                sharedBookLootMaxChance, sharedBookRepeatGroups, portalRoomAuthorMinBooks, portalRoomDaylight,
                ownLibraryChanceScale, ownLibraryChanceWrittenScale,
                discoverNarrativesEnabled, narrativeDiscoveryRampThreshold,
                difficultyLevelNoticeToDiscord, introCinematicEnabled, introCinematicDurationTicks,
                introCinematicChunkPreloadEnabled, spawnSearchSyncGen, sharedCarriagesEnabled, sharedCarriageLeasingEnabled,
                sharedCarriagePoolChance,
                sharedCarriageOwnChance, sharedCarriageMaxEntities, builderProfileEnabled, sharedRoomChance,
                sharedGroupChance, killerBunnyChance, killerBunnyNameChance);
    }

    /**
     * SERVER config is loaded per-world, so outside an active world (e.g. the
     * title-screen Mods → Config menu) these values aren't available yet.
     * Call this before reading or writing to avoid IllegalStateException.
     */
    public static boolean isLoaded() {
        return SPEC.isLoaded();
    }

    /** Master toggle for the shared-carriage feature (relay-sourced carriages). */
    public static boolean isSharedCarriagesEnabled() {
        return isLoaded() ? SHARED_CARRIAGES_ENABLED.get() : DEFAULT_SHARED_CARRIAGES_ENABLED;
    }

    /**
     * Whether this world may lease relay carriages onto its trains. Read through
     * {@code SharedCarriageGate.canLease()}, never on its own — leasing also needs the master switch.
     */
    public static boolean isSharedCarriageLeasingEnabled() {
        return isLoaded() ? SHARED_CARRIAGE_LEASING_ENABLED.get() : DEFAULT_SHARED_CARRIAGE_LEASING_ENABLED;
    }

    /** Whether a Train Builder or Train Editor save also uploads the build to the player's relay profile. */
    public static boolean isBuilderProfileEnabled() {
        return isLoaded() ? BUILDER_PROFILE_ENABLED.get() : DEFAULT_BUILDER_PROFILE_ENABLED;
    }


    /** Probability a Bedrock dimensional carriage drifts at all — see {@code PortalRoomDriftPlanner}. */
    public static double getSharedRoomChance() {
        double v = isLoaded() ? SHARED_ROOM_CHANCE.get() : DEFAULT_SHARED_ROOM_CHANCE;
        return Math.max(MIN_SHARED_ROOM_CHANCE, Math.min(MAX_SHARED_ROOM_CHANCE, v));
    }

    /** Probability a Group carriage drifts as one group-long build — see {@code SharedGroupDrift}. */
    public static double getSharedGroupChance() {
        double v = isLoaded() ? SHARED_GROUP_CHANCE.get() : DEFAULT_SHARED_GROUP_CHANCE;
        return Math.max(MIN_SHARED_GROUP_CHANCE, Math.min(MAX_SHARED_GROUP_CHANCE, v));
    }

    /** Probability a freshly spawned rabbit is the Killer Bunny — see {@code KillerBunnyEvents}. */
    public static double getKillerBunnyChance() {
        double v = isLoaded() ? KILLER_BUNNY_CHANCE.get() : DEFAULT_KILLER_BUNNY_CHANCE;
        return Math.max(MIN_KILLER_BUNNY_CHANCE, Math.min(MAX_KILLER_BUNNY_CHANCE, v));
    }

    /** Probability a Killer Bunny carries a Monty Python name — see {@code KillerBunnyEvents}. */
    public static double getKillerBunnyNameChance() {
        double v = isLoaded() ? KILLER_BUNNY_NAME_CHANCE.get() : DEFAULT_KILLER_BUNNY_NAME_CHANCE;
        return Math.max(MIN_KILLER_BUNNY_NAME_CHANCE, Math.min(MAX_KILLER_BUNNY_NAME_CHANCE, v));
    }

    /** Probability a shared-carriage slot leases a build by any author from the relay pool. */
    public static double getSharedCarriagePoolChance() {
        double v = isLoaded() ? SHARED_CARRIAGE_POOL_CHANCE.get() : DEFAULT_SHARED_CARRIAGE_POOL_CHANCE;
        return Math.max(MIN_SHARED_CARRIAGE_POOL_CHANCE, Math.min(MAX_SHARED_CARRIAGE_POOL_CHANCE, v));
    }

    /**
     * Probability a shared-carriage slot leases back a build authored by a player in this world.
     * Trimmed so pool + own never exceeds 1.0 — an operator who over-sets both loses own share first,
     * because the community pool is the feature's floor and the fresh remainder is what refills it.
     */
    public static double getSharedCarriageOwnChance() {
        double v = isLoaded() ? SHARED_CARRIAGE_OWN_CHANCE.get() : DEFAULT_SHARED_CARRIAGE_OWN_CHANCE;
        double own = Math.max(MIN_SHARED_CARRIAGE_OWN_CHANCE, Math.min(MAX_SHARED_CARRIAGE_OWN_CHANCE, v));
        return Math.min(own, 1.0 - getSharedCarriagePoolChance());
    }

    /** How many entities a shared carriage may carry into (and out of) the community pool. */
    public static int getSharedCarriageMaxEntities() {
        return isLoaded() ? SHARED_CARRIAGE_MAX_ENTITIES.get() : DEFAULT_SHARED_CARRIAGE_MAX_ENTITIES;
    }

    public static int getNumCarriages() {
        return isLoaded() ? NUM_CARRIAGES.get() : DEFAULT_CARRIAGES;
    }

    public static double getSpeed() {
        return isLoaded() ? SPEED.get() : DEFAULT_SPEED;
    }

    public static int getTrainY() {
        return isLoaded() ? TRAIN_Y.get() : DEFAULT_TRAIN_Y;
    }

    public static boolean getGenerateTracks() {
        return isLoaded() ? GENERATE_TRACKS.get() : DEFAULT_GENERATE_TRACKS;
    }

    public static boolean getGenerateTunnels() {
        return isLoaded() ? GENERATE_TUNNELS.get() : DEFAULT_GENERATE_TUNNELS;
    }

    public static CarriageGenerationMode getGenerationMode() {
        return isLoaded() ? GENERATION_MODE.get() : DEFAULT_GENERATION_MODE;
    }

    public static int getGroupSize() {
        return isLoaded() ? GROUP_SIZE.get() : DEFAULT_GROUP_SIZE;
    }

    public static boolean getDifficultyEnabled() {
        return isLoaded() ? DIFFICULTY_ENABLED.get() : DEFAULT_DIFFICULTY_ENABLED;
    }

    public static int getCarriagesPerTier() {
        return isLoaded() ? CARRIAGES_PER_TIER.get() : DEFAULT_CARRIAGES_PER_TIER;
    }

    /**
     * Signed offset (in carriages) added to every player's live travelled-carriage
     * progress for difficulty purposes — the game behaves as if each player had
     * travelled this many extra carriages (shifts HUD, onboarding, mob gear, trades,
     * achievements, Discord). 0 (default) = no adjustment. Re-anchored by
     * {@code /dungeontrain difficulty <tier>}; cleared to 0 by
     * {@code /dungeontrain difficulty auto}.
     *
     * <p>This global config entry is a <strong>mirror</strong> of per-world state — the
     * authoritative copy lives in {@code DungeonTrainWorldData}. Write it through
     * {@code DifficultyOffset.set}, never this class directly, so the two stay in step;
     * {@code DifficultyOffsetLifecycle} re-mirrors it on world load and clears it on
     * respawn.</p>
     */
    public static int getDifficultyTravelledOffset() {
        return isLoaded() ? DIFFICULTY_TRAVELLED_OFFSET.get() : DEFAULT_DIFFICULTY_TRAVELLED_OFFSET;
    }

    public static boolean getDifficultyAffectsBabyMobs() {
        return isLoaded() ? DIFFICULTY_AFFECTS_BABY_MOBS.get() : DEFAULT_DIFFICULTY_AFFECTS_BABY_MOBS;
    }

    /** Difficulty levels (tiers) by which the whole progression curve is delayed; 0 = no delay. */
    public static int getProgressionLevelDelay() {
        return isLoaded() ? PROGRESSION_LEVEL_DELAY.get() : DEFAULT_PROGRESSION_LEVEL_DELAY;
    }

    /** When true, hostile carriage mob gear keeps gaining per-tier stat bonuses past the netherite material cap (difficulty level 50). */
    public static boolean getVillagerTradeScalingEnabled() {
        return isLoaded() ? VILLAGER_TRADE_SCALING_ENABLED.get() : DEFAULT_VILLAGER_TRADE_SCALING_ENABLED;
    }

    public static int getVillagerTradeScalingMinCarriage() {
        return isLoaded() ? VILLAGER_TRADE_SCALING_MIN_CARRIAGE.get() : DEFAULT_VILLAGER_TRADE_SCALING_MIN_CARRIAGE;
    }

    public static int getVillagerTradeScalingTiersPerStep() {
        return isLoaded() ? VILLAGER_TRADE_SCALING_TIERS_PER_STEP.get() : DEFAULT_VILLAGER_TRADE_SCALING_TIERS_PER_STEP;
    }

    public static boolean getDifficultyScaleHostileGearPastCap() {
        return isLoaded() ? DIFFICULTY_SCALE_HOSTILE_GEAR_PAST_CAP.get() : DEFAULT_DIFFICULTY_SCALE_HOSTILE_GEAR_PAST_CAP;
    }

    /** When true, a monster's experience drop scales with its gear and active beneficial effects. */
    public static boolean getMobExperienceScalingEnabled() {
        return isLoaded() ? MOB_EXPERIENCE_SCALING_ENABLED.get() : DEFAULT_MOB_EXPERIENCE_SCALING_ENABLED;
    }

    public static double getMobExperiencePerStatPoint() {
        return isLoaded() ? MOB_EXPERIENCE_PER_STAT_POINT.get() : DEFAULT_MOB_EXPERIENCE_PER_STAT_POINT;
    }

    public static double getMobExperiencePerEnchantLevel() {
        return isLoaded() ? MOB_EXPERIENCE_PER_ENCHANT_LEVEL.get() : DEFAULT_MOB_EXPERIENCE_PER_ENCHANT_LEVEL;
    }

    public static double getMobExperiencePerEffectPoint() {
        return isLoaded() ? MOB_EXPERIENCE_PER_EFFECT_POINT.get() : DEFAULT_MOB_EXPERIENCE_PER_EFFECT_POINT;
    }

    public static double getMobExperienceMaxMultiplier() {
        return isLoaded() ? MOB_EXPERIENCE_MAX_MULTIPLIER.get() : DEFAULT_MOB_EXPERIENCE_MAX_MULTIPLIER;
    }

    /** When true, authored hostile carriage mobs do not spawn during the no-hostiles opening stage. */
    public static boolean getFirstLevelNoHostiles() {
        return isLoaded() ? FIRST_LEVEL_NO_HOSTILES.get() : DEFAULT_FIRST_LEVEL_NO_HOSTILES;
    }

    /** Length (carriages of player progress) of the no-hostiles opening stage. */
    public static int getFirstLevelNoHostilesCarriages() {
        return isLoaded() ? FIRST_LEVEL_NO_HOSTILES_CARRIAGES.get() : DEFAULT_FIRST_LEVEL_NO_HOSTILES_CARRIAGES;
    }

    /** When true, authored hostile carriage mobs are replaced with small slimes/magma cubes during the slimes stage. */
    public static boolean getFirstLevelEasyMobs() {
        return isLoaded() ? FIRST_LEVEL_EASY_MOBS.get() : DEFAULT_FIRST_LEVEL_EASY_MOBS;
    }

    /** Length (carriages of player progress) of the slimes stage, following the no-hostiles stage. */
    public static int getFirstLevelEasyMobsCarriages() {
        return isLoaded() ? FIRST_LEVEL_EASY_MOBS_CARRIAGES.get() : DEFAULT_FIRST_LEVEL_EASY_MOBS_CARRIAGES;
    }

    /**
     * When true, each vanilla difficulty gets its own Ender Chest and its own carried loadout — see
     * {@code DifficultyPartition}. Normal keeps the pre-partition storage keys.
     */
    public static boolean getDifficultyIsolatedStash() {
        return isLoaded() ? DIFFICULTY_ISOLATED_STASH.get() : DEFAULT_DIFFICULTY_ISOLATED_STASH;
    }

    /** When true, rich loot/loot_irongold carriage chests roll the starter prefab during the gentle opening window. */
    public static boolean getFirstLevelStarterLoot() {
        return isLoaded() ? FIRST_LEVEL_STARTER_LOOT.get() : DEFAULT_FIRST_LEVEL_STARTER_LOOT;
    }

    /** 1-in-N chance a book dropped by breaking a bookshelf becomes a narrative Random Book; 0 disables. */
    public static int getRandomBookFromBookshelfOneIn() {
        return isLoaded() ? RANDOM_BOOK_FROM_BOOKSHELF_ONE_IN.get() : DEFAULT_RANDOM_BOOK_ONE_IN;
    }

    /** Whether to post the death-screen run summary to Discord (via the bundled Discord Presence mod). */
    public static boolean isDeathReportToDiscord() {
        return isLoaded() ? DEATH_REPORT_TO_DISCORD.get() : DEFAULT_DEATH_REPORT_TO_DISCORD;
    }

    /** Whether to post a notice to Discord when a player's run enters Free Play (via the bundled Discord Presence mod). */
    public static boolean isFreePlayNoticeToDiscord() {
        return isLoaded() ? FREE_PLAY_NOTICE_TO_DISCORD.get() : DEFAULT_FREE_PLAY_NOTICE_TO_DISCORD;
    }

    /** Whether to post the Developer-message consent notices (requested / accepted) to Discord. */
    public static boolean isDevMessageConsentToDiscord() {
        return isLoaded() ? DEV_MESSAGE_CONSENT_TO_DISCORD.get() : DEFAULT_DEV_MESSAGE_CONSENT_TO_DISCORD;
    }

    /** Whether performance advice, what a player changed after it and the result go to Discord and the relay. */
    public static boolean isPerformanceHelpToDiscord() {
        return isLoaded() ? PERFORMANCE_HELP_TO_DISCORD.get() : DEFAULT_PERFORMANCE_HELP_TO_DISCORD;
    }

    /** Whether to post a remote-echo encounter story to Discord when such an encounter ends. */
    public static boolean isEchoEncounterToDiscord() {
        return isLoaded() ? ECHO_ENCOUNTER_TO_DISCORD.get() : DEFAULT_ECHO_ENCOUNTER_TO_DISCORD;
    }

    /** Whether to append the world-info block (DT version + train seed + mods) to the player-join Discord message. */
    public static boolean isWorldJoinReportToDiscord() {
        return isLoaded() ? WORLD_JOIN_REPORT_TO_DISCORD.get() : DEFAULT_WORLD_JOIN_REPORT_TO_DISCORD;
    }

    /** Whether to POST per-join world-info telemetry (world/train seeds + regen inputs + mods) to the relay. */
    public static boolean isWorldInfoToRelay() {
        // Test mode (a perks test world) and Server Test are off the record: none of their telemetry,
        // claims or leaderboard traffic reaches the relay, whatever the config says.
        if (games.brennan.dungeontrain.cheat.OffRecordWorld.isApart()) return false;
        return isLoaded() ? WORLD_INFO_TO_RELAY.get() : DEFAULT_WORLD_INFO_TO_RELAY;
    }

    /** Whether retired leaderboard eras (past versions, past years) may roll as loot books. */
    public static boolean isRetiredLeaderboardBooks() {
        return isLoaded() ? RETIRED_LEADERBOARD_BOOKS.get() : DEFAULT_RETIRED_LEADERBOARD_BOOKS;
    }

    /** Master for the community shared-books CONTRIBUTION half (upload + burn on sign). */
    public static boolean isShareBooksEnabled() {
        return isLoaded() ? SHARE_BOOKS_ENABLED.get() : DEFAULT_SHARE_BOOKS_ENABLED;
    }

    /** Master for the community shared-books DISCOVERY half (approved books in chest loot). */
    public static boolean isDiscoverSharedBooksEnabled() {
        return isLoaded() ? DISCOVER_SHARED_BOOKS_ENABLED.get() : DEFAULT_DISCOVER_SHARED_BOOKS_ENABLED;
    }

    /** Master for the "Death Note" curse book mechanic (local sign/burn + relay sync). */
    public static boolean isDeathNotesEnabled() {
        return isLoaded() ? DEATH_NOTES_ENABLED.get() : DEFAULT_DEATH_NOTES_ENABLED;
    }

    /** Master for the "Love Note" book mechanic — the Death Note's mirror (local sign/burn + relay sync). */
    public static boolean isLoveNotesEnabled() {
        return isLoaded() ? LOVE_NOTES_ENABLED.get() : DEFAULT_LOVE_NOTES_ENABLED;
    }

    /** Master for player-written lectern letters (sign a book & quill on a lectern → per-life relay series). */
    public static boolean isLettersEnabled() {
        return isLoaded() ? LETTERS_ENABLED.get() : DEFAULT_LETTERS_ENABLED;
    }

    /** MAX shared-pool chance (reached at 100% hardcoded random books read); scaled by read fraction. Clamped [0,1]. */
    public static double getSharedBookLootMaxChance() {
        double v = isLoaded() ? SHARED_BOOK_LOOT_MAX_CHANCE.get() : DEFAULT_SHARED_BOOK_LOOT_MAX_CHANCE;
        return Math.max(MIN_SHARED_BOOK_LOOT_CHANCE, Math.min(MAX_SHARED_BOOK_LOOT_CHANCE, v));
    }

    /** Whole carriage-GROUPS a book's carriage must scroll behind before it may repeat (while unread) this life. */
    public static int getSharedBookRepeatGroups() {
        int v = isLoaded() ? SHARED_BOOK_REPEAT_GROUPS.get() : DEFAULT_SHARED_BOOK_REPEAT_GROUPS;
        return Math.max(MIN_SHARED_BOOK_REPEAT_GROUPS, Math.min(MAX_SHARED_BOOK_REPEAT_GROUPS, v));
    }

    /** Approved books an author needs before a Random Player / Random Signature room will lock to them. */
    public static int getPortalRoomAuthorMinBooks() {
        int v = isLoaded() ? PORTAL_ROOM_AUTHOR_MIN_BOOKS.get() : DEFAULT_PORTAL_ROOM_AUTHOR_MIN_BOOKS;
        return Math.max(MIN_PORTAL_ROOM_AUTHOR_MIN_BOOKS, Math.min(MAX_PORTAL_ROOM_AUTHOR_MIN_BOOKS, v));
    }

    /** Whether portal rooms that ask for a sky get one; falls back to the hardcoded default pre-load. */
    public static boolean isPortalRoomDaylight() {
        return isLoaded() ? PORTAL_ROOM_DAYLIGHT.get() : DEFAULT_PORTAL_ROOM_DAYLIGHT;
    }

    /**
     * The own-books library's weight in the dimension lottery, for a rider who has or has not
     * written a book this run — see {@link #DEFAULT_OWN_LIBRARY_CHANCE_SCALE}.
     */
    public static double getOwnLibraryChanceScale(boolean wroteThisRun) {
        double fallback = wroteThisRun
            ? DEFAULT_OWN_LIBRARY_CHANCE_WRITTEN_SCALE : DEFAULT_OWN_LIBRARY_CHANCE_SCALE;
        double v = !isLoaded() ? fallback
            : wroteThisRun ? OWN_LIBRARY_CHANCE_WRITTEN_SCALE.get() : OWN_LIBRARY_CHANCE_SCALE.get();
        return Math.max(MIN_OWN_LIBRARY_CHANCE_SCALE, Math.min(MAX_OWN_LIBRARY_CHANCE_SCALE, v));
    }

    /**
     * The repeat threshold in CARRIAGES — {@link #getSharedBookRepeatGroups()} × {@link #getGroupSize()}.
     * The selector compares raw carriage indices, so the group-based setting is resolved here rather than
     * teaching the selector about train structure. Floored at 1 so the escape always requires SOME travel.
     */
    public static int getSharedBookRepeatCarriages() {
        return Math.max(1, getSharedBookRepeatGroups() * getGroupSize());
    }

    /** Master for serving approved player-written narrative series back on narrative lecterns. */
    public static boolean isDiscoverNarrativesEnabled() {
        return isLoaded() ? DISCOVER_NARRATIVES_ENABLED.get() : DEFAULT_DISCOVER_NARRATIVES_ENABLED;
    }

    /** Fraction of mod lectern letters read before player narratives start appearing on lecterns. Clamped [0,1]. */
    public static double getNarrativeDiscoveryRampThreshold() {
        double v = isLoaded() ? NARRATIVE_DISCOVERY_RAMP_THRESHOLD.get() : DEFAULT_NARRATIVE_DISCOVERY_RAMP_THRESHOLD;
        return Math.max(MIN_NARRATIVE_DISCOVERY_RAMP_THRESHOLD, Math.min(MAX_NARRATIVE_DISCOVERY_RAMP_THRESHOLD, v));
    }

    /** Whether to post a notice to Discord each time a player's difficulty tier increases. */
    public static boolean isDifficultyLevelNoticeToDiscord() {
        return isLoaded() ? DIFFICULTY_LEVEL_NOTICE_TO_DISCORD.get() : DEFAULT_DIFFICULTY_LEVEL_NOTICE_TO_DISCORD;
    }

    /** Whether the fly-up spawn cinematic plays the first time a player enters a world. */
    public static boolean isIntroCinematicEnabled() {
        return isLoaded() ? INTRO_CINEMATIC_ENABLED.get() : DEFAULT_INTRO_CINEMATIC_ENABLED;
    }

    /** Intro cinematic length in ticks (20 = 1s). */
    public static int getIntroCinematicDurationTicks() {
        return isLoaded() ? INTRO_CINEMATIC_DURATION_TICKS.get() : DEFAULT_INTRO_DURATION_TICKS;
    }

    /** Whether the join intro cinematic waits behind a loading screen for nearby chunks to stream in. */
    public static boolean isIntroCinematicChunkPreloadEnabled() {
        return isLoaded() ? INTRO_CINEMATIC_CHUNK_PRELOAD_ENABLED.get() : DEFAULT_INTRO_CINEMATIC_CHUNK_PRELOAD_ENABLED;
    }

    /** Whether the spawn-camera search may force-generate chunks on the server thread (see {@link #DEFAULT_SPAWN_SEARCH_SYNC_GEN}). */
    public static boolean isSpawnSearchSyncGenEnabled() {
        return isLoaded() ? SPAWN_SEARCH_SYNC_GEN.get() : DEFAULT_SPAWN_SEARCH_SYNC_GEN;
    }

    /**
     * Apply every one-time config migration this install has not seen yet, then stamp the file with
     * {@link #CURRENT_CONFIG_VERSION}. Idempotent and safe to call on every config load.
     *
     * <p>Why this exists: a shipped {@code DEFAULT_*} constant is only ever written for a key the
     * on-disk file does not already have. Shared carriages shipped with their master switch defaulted
     * off, so every install that has launched since then holds {@code sharedCarriagesEnabled = false},
     * and simply flipping the constant would have reached new installs only — the feature would have
     * stayed dead for the entire existing player base, silently, exactly as it already had been.</p>
     *
     * <p>Builder profiles were the identical story a version later, and are migrated the same way.</p>
     *
     * <p>Migrations run once. Once the file records a version, a player who later switches a migrated
     * setting back keeps their choice permanently: the step that set it never runs again.</p>
     */
    public static void runPendingMigrations() {
        if (!isLoaded()) return;
        int from = CONFIG_VERSION.get();
        if (from >= CURRENT_CONFIG_VERSION) return;

        // v0 → v1: adopt the shared-carriage master switch's new default. The feature had never once
        // executed on any install, so a stored `false` is the old default rather than a player's
        // decision — there is no opt-out here to preserve.
        if (from < 1 && !SHARED_CARRIAGES_ENABLED.get()) {
            SHARED_CARRIAGES_ENABLED.set(true);
            LOGGER.info("[DungeonTrain] Config migration v{}→v{}: enabled shared carriages.",
                    from, CURRENT_CONFIG_VERSION);
        }

        // v1 → v2: adopt the builder-profile master switch's new default, for exactly the same reason
        // as the step above. Profiles had never executed on any install either — every "My Builds"
        // screen ever opened said the feature was off — so a stored `false` is the old shipped default
        // rather than an operator's decision, and there is no opt-out here to preserve. An operator who
        // turns it back off after this keeps that choice: this step never runs a second time.
        if (from < 2 && !BUILDER_PROFILE_ENABLED.get()) {
            BUILDER_PROFILE_ENABLED.set(true);
            LOGGER.info("[DungeonTrain] Config migration v{}→v{}: enabled builder profiles.",
                    from, CURRENT_CONFIG_VERSION);
        }

        // v2 → v3: adopt the leasing default. The switch shipped off because placing someone else's
        // build was the half that wasn't ready; what made it ready is the relay serving `source='play'`
        // rows only, so a run is filled from carriages play made rather than from unreviewed builder
        // work. A stored `false` here is that shipped default — leasing has never run on any install —
        // not an operator saying no, and an operator who turns it back off afterwards keeps that choice.
        if (from < 3 && !SHARED_CARRIAGE_LEASING_ENABLED.get()) {
            SHARED_CARRIAGE_LEASING_ENABLED.set(true);
            LOGGER.info("[DungeonTrain] Config migration v{}→v{}: enabled shared carriage leasing.",
                    from, CURRENT_CONFIG_VERSION);
        }

        // v3 -> v4: adopt the shortened onboarding stages (10 + 15 carriages -> 5 + 5). Unlike the
        // three steps above, these keys are GOVERNED by DtConfigIntegrity: a file still holding the
        // old lengths reads as a deviation and puts the session into Free Play, so without this step
        // every existing install would be tainted by a default change it never made. Each length moves
        // only if it still holds the old shipped value — an operator who picked their own number keeps
        // it, and keeps it permanently, since this step never runs a second time.
        if (from < 4) {
            if (FIRST_LEVEL_NO_HOSTILES_CARRIAGES.get() == LEGACY_FIRST_LEVEL_NO_HOSTILES_CARRIAGES) {
                FIRST_LEVEL_NO_HOSTILES_CARRIAGES.set(DEFAULT_FIRST_LEVEL_NO_HOSTILES_CARRIAGES);
            }
            if (FIRST_LEVEL_EASY_MOBS_CARRIAGES.get() == LEGACY_FIRST_LEVEL_EASY_MOBS_CARRIAGES) {
                FIRST_LEVEL_EASY_MOBS_CARRIAGES.set(DEFAULT_FIRST_LEVEL_EASY_MOBS_CARRIAGES);
            }
            LOGGER.info("[DungeonTrain] Config migration v{}->v{}: onboarding stages now {} + {} carriages.",
                    from, CURRENT_CONFIG_VERSION,
                    FIRST_LEVEL_NO_HOSTILES_CARRIAGES.get(), FIRST_LEVEL_EASY_MOBS_CARRIAGES.get());
        }

        // v4 -> v5: Group carriages drift one in ten instead of one in fifty. Every install that has
        // launched holds the old 0.02 on disk, so the new default would otherwise reach fresh installs
        // only. Moves only a value still at the old shipped default — an operator's own pick is kept.
        if (from < 5 && Math.abs(SHARED_GROUP_CHANCE.get() - LEGACY_SHARED_GROUP_CHANCE) < 1e-9) {
            SHARED_GROUP_CHANCE.set(DEFAULT_SHARED_GROUP_CHANCE);
            LOGGER.info("[DungeonTrain] Config migration v{}->v{}: Group carriage drift chance now {}.",
                    from, CURRENT_CONFIG_VERSION, DEFAULT_SHARED_GROUP_CHANCE);
        }

        // v5 -> v6: Bedrock dimensional carriages drift one in five instead of one in fifteen, for the
        // same reason as the step above: the old value is on disk everywhere. An operator's pick is kept.
        if (from < 6 && Math.abs(SHARED_ROOM_CHANCE.get() - LEGACY_SHARED_ROOM_CHANCE) < 1e-9) {
            SHARED_ROOM_CHANCE.set(DEFAULT_SHARED_ROOM_CHANCE);
            LOGGER.info("[DungeonTrain] Config migration v{}->v{}: dimensional carriage drift chance now {}.",
                    from, CURRENT_CONFIG_VERSION, DEFAULT_SHARED_ROOM_CHANCE);
        }

        CONFIG_VERSION.set(CURRENT_CONFIG_VERSION);
        CONFIG_VERSION.save();
    }

    public static void setNumCarriages(int value) {
        if (!isLoaded()) return;
        int clamped = Math.max(MIN_CARRIAGES, Math.min(MAX_CARRIAGES, value));
        NUM_CARRIAGES.set(clamped);
        NUM_CARRIAGES.save();
    }

    public static void setSpeed(double value) {
        if (!isLoaded()) return;
        double clamped = Math.max(MIN_SPEED, Math.min(MAX_SPEED, value));
        SPEED.set(clamped);
        SPEED.save();
    }

    public static void setTrainY(int value) {
        if (!isLoaded()) return;
        int clamped = Math.max(MIN_TRAIN_Y, Math.min(MAX_TRAIN_Y, value));
        TRAIN_Y.set(clamped);
        TRAIN_Y.save();
    }

    public static void setGenerateTracks(boolean value) {
        if (!isLoaded()) return;
        GENERATE_TRACKS.set(value);
        GENERATE_TRACKS.save();
    }

    public static void setGenerateTunnels(boolean value) {
        if (!isLoaded()) return;
        GENERATE_TUNNELS.set(value);
        GENERATE_TUNNELS.save();
    }

    public static void setGenerationMode(CarriageGenerationMode value) {
        if (!isLoaded() || value == null) return;
        GENERATION_MODE.set(value);
        GENERATION_MODE.save();
    }

    public static void setGroupSize(int value) {
        if (!isLoaded()) return;
        int clamped = Math.max(CarriageGenerationConfig.MIN_GROUP_SIZE,
                Math.min(CarriageGenerationConfig.MAX_GROUP_SIZE, value));
        GROUP_SIZE.set(clamped);
        GROUP_SIZE.save();
    }

    public static void setDifficultyEnabled(boolean value) {
        if (!isLoaded()) return;
        DIFFICULTY_ENABLED.set(value);
        DIFFICULTY_ENABLED.save();
    }

    public static void setCarriagesPerTier(int value) {
        if (!isLoaded()) return;
        int clamped = Math.max(MIN_CARRIAGES_PER_TIER, Math.min(MAX_CARRIAGES_PER_TIER, value));
        CARRIAGES_PER_TIER.set(clamped);
        CARRIAGES_PER_TIER.save();
    }

    /** Sets the difficulty travelled-carriage offset directly; pass 0 to clear it (fully automatic). */
    public static void setDifficultyTravelledOffset(int value) {
        if (!isLoaded()) return;
        int clamped = Math.max(MIN_DIFFICULTY_TRAVELLED_OFFSET, Math.min(MAX_DIFFICULTY_TRAVELLED_OFFSET, value));
        DIFFICULTY_TRAVELLED_OFFSET.set(clamped);
        DIFFICULTY_TRAVELLED_OFFSET.save();
    }

    public static void setDifficultyAffectsBabyMobs(boolean value) {
        if (!isLoaded()) return;
        DIFFICULTY_AFFECTS_BABY_MOBS.set(value);
        DIFFICULTY_AFFECTS_BABY_MOBS.save();
    }

    private record Holder(
            ModConfigSpec.IntValue configVersion,
            ModConfigSpec.IntValue numCarriages,
            ModConfigSpec.DoubleValue speed,
            ModConfigSpec.IntValue trainY,
            ModConfigSpec.BooleanValue generateTracks,
            ModConfigSpec.BooleanValue generateTunnels,
            ModConfigSpec.EnumValue<CarriageGenerationMode> generationMode,
            ModConfigSpec.IntValue groupSize,
            ModConfigSpec.BooleanValue difficultyEnabled,
            ModConfigSpec.IntValue carriagesPerTier,
            ModConfigSpec.IntValue difficultyTravelledOffset,
            ModConfigSpec.BooleanValue difficultyAffectsBabyMobs,
            ModConfigSpec.IntValue progressionLevelDelay,
            ModConfigSpec.BooleanValue difficultyScaleHostileGearPastCap,
            ModConfigSpec.BooleanValue difficultyIsolatedStash,
            ModConfigSpec.BooleanValue mobExperienceScalingEnabled,
            ModConfigSpec.DoubleValue mobExperiencePerStatPoint,
            ModConfigSpec.DoubleValue mobExperiencePerEnchantLevel,
            ModConfigSpec.DoubleValue mobExperiencePerEffectPoint,
            ModConfigSpec.DoubleValue mobExperienceMaxMultiplier,
            ModConfigSpec.BooleanValue villagerTradeScalingEnabled,
            ModConfigSpec.IntValue villagerTradeScalingMinCarriage,
            ModConfigSpec.IntValue villagerTradeScalingTiersPerStep,
            ModConfigSpec.BooleanValue firstLevelNoHostiles,
            ModConfigSpec.IntValue firstLevelNoHostilesCarriages,
            ModConfigSpec.BooleanValue firstLevelEasyMobs,
            ModConfigSpec.IntValue firstLevelEasyMobsCarriages,
            ModConfigSpec.BooleanValue firstLevelStarterLoot,
            ModConfigSpec.IntValue randomBookFromBookshelfOneIn,
            ModConfigSpec.BooleanValue deathReportToDiscord,
            ModConfigSpec.BooleanValue freePlayNoticeToDiscord,
            ModConfigSpec.BooleanValue devMessageConsentToDiscord,
            ModConfigSpec.BooleanValue performanceHelpToDiscord,
            ModConfigSpec.BooleanValue echoEncounterToDiscord,
            ModConfigSpec.BooleanValue worldJoinReportToDiscord,
            ModConfigSpec.BooleanValue worldInfoToRelay,
            ModConfigSpec.BooleanValue retiredLeaderboardBooks,
            ModConfigSpec.BooleanValue shareBooksEnabled,
            ModConfigSpec.BooleanValue discoverSharedBooksEnabled,
            ModConfigSpec.BooleanValue deathNotesEnabled,
            ModConfigSpec.BooleanValue loveNotesEnabled,
            ModConfigSpec.BooleanValue lettersEnabled,
            ModConfigSpec.DoubleValue sharedBookLootMaxChance,
            ModConfigSpec.IntValue sharedBookRepeatGroups,
            ModConfigSpec.IntValue portalRoomAuthorMinBooks,
            ModConfigSpec.BooleanValue portalRoomDaylight,
            ModConfigSpec.DoubleValue ownLibraryChanceScale,
            ModConfigSpec.DoubleValue ownLibraryChanceWrittenScale,
            ModConfigSpec.BooleanValue discoverNarrativesEnabled,
            ModConfigSpec.DoubleValue narrativeDiscoveryRampThreshold,
            ModConfigSpec.BooleanValue difficultyLevelNoticeToDiscord,
            ModConfigSpec.BooleanValue introCinematicEnabled,
            ModConfigSpec.IntValue introCinematicDurationTicks,
            ModConfigSpec.BooleanValue introCinematicChunkPreloadEnabled,
            ModConfigSpec.BooleanValue spawnSearchSyncGen,
            ModConfigSpec.BooleanValue sharedCarriagesEnabled,
            ModConfigSpec.BooleanValue sharedCarriageLeasingEnabled,
            ModConfigSpec.DoubleValue sharedCarriagePoolChance,
            ModConfigSpec.DoubleValue sharedCarriageOwnChance,
            ModConfigSpec.IntValue sharedCarriageMaxEntities,
            ModConfigSpec.BooleanValue builderProfileEnabled,
            ModConfigSpec.DoubleValue sharedRoomChance,
            ModConfigSpec.DoubleValue sharedGroupChance,
            ModConfigSpec.DoubleValue killerBunnyChance,
            ModConfigSpec.DoubleValue killerBunnyNameChance
    ) {}
}
