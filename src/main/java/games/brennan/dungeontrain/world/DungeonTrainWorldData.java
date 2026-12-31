package games.brennan.dungeontrain.world;

import games.brennan.dungeontrain.builder.BuilderMirrorFlags;
import games.brennan.dungeontrain.config.DungeonTrainCommonConfig;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageGenerationConfig;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Objects;

/**
 * Per-world persistence for world-creation choices originally exposed by
 * {@link DungeonTrainConfig}: train Y, "starts with train" auto-spawn toggle,
 * carriage length/width/height, and (since v0.25) a generation seed that
 * keeps random-mode carriages deterministic across restarts. Stored at
 * {@code <world>/data/dungeontrain_world.dat} on the overworld
 * {@link ServerLevel}.
 *
 * Back-compat: when no .dat file exists yet (worlds created before this
 * feature landed), {@link #createDefault()} sources the train Y from the
 * server config TOML, defaults auto-spawn to ON, uses
 * {@link CarriageDims#DEFAULT} (9×7×7) for dims, and leaves the generation
 * seed at 0 — the first save after world load re-seeds it from the level's
 * random so legacy worlds get a real per-world seed without a migration step.
 *
 * Individual NBT tags are checked independently so a world saved with only
 * {@code trainY}/{@code startsWithTrain} (pre-dims) loads cleanly with
 * defaults filled in. Clamping happens on read so legacy values outside
 * current floors/ceilings self-heal.
 */
public final class DungeonTrainWorldData extends SavedData {

    public static final String NAME = "dungeontrain_world";

    /**
     * Reusable {@link SavedData.Factory} for {@link #get}. Both references are static, so the
     * factory holds no per-world state and is safe to share. Hoisted to a constant because
     * {@link #get} is called on the worldgen hot path (e.g. {@code DisintegrationBand.startX} /
     * {@code NetherBand.startX} per chunk); allocating a fresh factory + capturing lambda per call
     * showed up as a per-chunk allocation storm while a train crosses the Nether band.
     */
    private static final SavedData.Factory<DungeonTrainWorldData> FACTORY = new SavedData.Factory<>(
            DungeonTrainWorldData::createDefault,
            (tag, registries) -> load(tag));

    private static final String TAG_TRAIN_Y = "trainY";
    /** Package-visible for {@link DungeonTrainSave}, which reads it straight off disk before the world opens. */
    static final String TAG_STARTS_WITH_TRAIN = "startsWithTrain";
    private static final String TAG_CARRIAGE_LENGTH = "carriageLength";
    private static final String TAG_CARRIAGE_WIDTH = "carriageWidth";
    private static final String TAG_CARRIAGE_HEIGHT = "carriageHeight";
    private static final String TAG_GENERATION_SEED = "generationSeed";
    private static final String TAG_REVERSE_ORIGIN_X = "reverseOriginX";
    private static final String TAG_PLOT_READOUT_DX = "plotReadoutDx";
    private static final String TAG_PLOT_READOUT_DZ = "plotReadoutDz";
    private static final String TAG_REVERSE_REACH_X = "reverseReachX";
    private static final String TAG_REVERSE_EARNED = "reverseEarned";
    private static final String TAG_REVERSE_SLIDE = "reverseSlide";
    private static final String TAG_STARTING_DIMENSION = "startingDimension";
    private static final String TAG_PLAYER_MOB_SPAWN_OVERRIDE = "playerMobSpawnOneInOverride";
    private static final String TAG_PLAYER_MOB_BEHIND_SPAWN_OVERRIDE = "playerMobBehindSpawnPercentOverride";
    private static final String TAG_JOIN_REPORT_POSTED = "joinReportPosted";
    private static final String TAG_CARRIAGE_POOL_FREE_PLAY = "carriagePoolFreePlay";
    private static final String TAG_BREAK_BLOCKS_ON_CONTACT_OVERRIDE = "breakBlocksOnContactOverride";
    private static final String TAG_USED_CARRIAGE_IDS = "usedSharedCarriageIds";
    private static final String TAG_OWN_SHELF_PAIRS = "ownShelfPairs";
    private static final String TAG_TRIBUTE_ROOM_PICKS = "tributeRoomPicks";
    /** A pair that drew no stranger's tribute room: one of this computer's stands there, or the bare one. */
    public static final int OWN_TRIBUTE_ROOM = 0;
    private static final int MAX_TRIBUTE_ROOM_PICKS = 256;
    private static final String TAG_TRIBUTE_ROOM_OWNERS = "tributeRoomOwners";
    private static final String TAG_AUTHOR_ROOM_PICKS = "authorRoomPicks";
    private static final String TAG_VISIT_RULED_PICKS = "visitRuledRoomPicks";
    private static final String TAG_TURNED_COPY_PAIRS = "turnedCopyPairs";
    private static final String TAG_BUILDER_MODE = "builderMode";
    private static final String TAG_BUILDER_VARIANT = "builderVariant";
    private static final String TAG_BUILDER_STAGE = "builderStage";
    private static final String TAG_BUILDER_NAME = "builderName";
    private static final String TAG_BUILDER_MIRROR = "builderMirror";
    private static final String TAG_BUILDER_SUB_TYPE = "builderSubType";
    private static final String TAG_BUILDER_PART_KIND = "builderPartKind";
    private static final String TAG_BUILDER_TRACK_KIND = "builderTrackKind";
    private static final String TAG_BUILDER_CARRIAGES = "builderCarriages";
    private static final String TAG_BUILDER_STRUCTURE_MODE = "builderStructureMode";
    private static final String TAG_BUILDER_STRUCTURE_REFRESH = "builderStructureRefresh";
    private static final String TAG_BUILDER_RELAY_BUILDS = "builderRelayBuilds";
    private static final String TAG_DIFFICULTY_TRAVELLED_OFFSET = "difficultyTravelledOffset";
    private static final String TAG_CUSTOM_CONTENT_CHOICE = "customContentChoice";
    private static final String TAG_PORTAL_RATE_TUNED = "portalRateTuned";
    private static final String TAG_KEEP_INVENTORY_USED = "keepInventoryUsed";
    private static final String TAG_CUSTOM_CONTENT_PLAYED = "customContentPlayed";
    private static final String TAG_SERVER_COMMAND_FREE_PLAY = "serverCommandFreePlay";
    private static final String TAG_WORLD_SETTING_FREE_PLAY = "worldSettingFreePlay";
    private static final String TAG_FAIR_PLAY_EVENTS = "fairPlayEvents";
    private static final String TAG_FAIR_PLAY_EVENT_CAUSE = "fairPlayEventCause";
    private static final String TAG_JOURNEYMAP_RADAR_ON = "journeyMapRadarOn";
    private static final String TAG_PLAYER_FREE_PLAY = "playerFreePlay";
    private static final String TAG_PERKS_TEST = "perksTest";
    private static final String TAG_SERVER_TEST = "serverTest";
    private static final String TAG_PLAYER_FREE_PLAY_NAME = "playerFreePlayName";
    private static final String TAG_PLAYER_FREE_PLAY_CAUSE = "playerFreePlayCause";
    private static final String TAG_FREE_PLAY_BACKFILL_DONE = "freePlayBackfillDone";
    private static final String TAG_HELP_PANEL_DISMISSED = "editorHelpPanelDismissed";
    private static final String TAG_PORTAL_TEST_RESEED = "portalTestReseed";
    private static final String TAG_EDITOR_MIRROR_ON = "editorMirrorOn";
    private static final String TAG_EDITOR_WEIGHTED_PLACE = "editorWeightedPlace";
    private static final String TAG_EDITOR_FRAME_ON = "editorFrameOn";
    private static final String TAG_DEBUG_GRANTS = "DebugGrants";
    private static final String TAG_EDITOR_PLOTS_STAMPED = "editorPlotsStamped";
    private static final String TAG_EDITOR_PORTAL_PLOT_BOXES = "editorPortalPlotBoxes";
    private static final String TAG_EDITOR_WORKBENCH_PLOT_BOXES = "editorWorkbenchPlotBoxes";
    private static final String TAG_EDITOR_STAMPED_CATEGORY = "editorStampedCategory";
    private static final String TAG_EDITOR_CONTENTS_SIZE = "editorContentsSize";

    private int trainY;
    private boolean startsWithTrain;
    private CarriageDims dims;

    /**
     * Whether this world was created from a {@code dungeontrain:} world preset, or {@code null} when
     * nobody recorded it — every world saved before the marker existed, and any world created
     * without a preset being published (a dedicated server). Kept three-valued on disk too: the tag
     * is written only once known, so loading and re-saving an old world never turns "unknown" into
     * "no". Read before the world opens by {@link DungeonTrainSave}.
     */
    @javax.annotation.Nullable
    private Boolean dungeonTrainPreset;

    /**
     * Whether the sky editor has ever stamped a plot in this world. {@code EditorCategory.clearAllPlots}
     * erases every plot of every category — several hundred chunk columns at the plot height — and
     * on a world where nothing was ever stamped that is several hundred chunks generated for nothing.
     * Defaults to {@code true} (and loads as {@code true} when the tag is absent) so every save made
     * before the flag existed keeps the full clear; only {@link #createDefault()} starts it false.
     */
    private boolean editorPlotsStamped = true;
    /**
     * The {@code EditorCategory} id whose plots stand in the sky right now, or empty when none does.
     * The in-memory copy ({@code EditorStampedCategoryState}) is what every editor reads; this is
     * how it survives a restart, so the plots still standing after a reload keep answering to the
     * HUD and to {@code /dt save}. Empty on a world saved before it was recorded — those worlds
     * erase every category on the next entry instead of just the last one.
     */
    private String editorStampedCategory = "";
    /**
     * Which contents size ({@code ContentsSize} key) the Contents category has stamped — only one
     * size's plots stand at a time. Empty means Room, which is every world saved before sizes.
     */
    private String editorContentsSize = "";
    /**
     * Where each portal-room plot was last stamped, by room name: {@code [x, y, z, sx, sy, sz]}.
     *
     * <p>The layout predicts where a plot <em>should</em> be from the sizes it knows; this records
     * where one <em>is</em>. The two disagree whenever a size is learned after a stamp — a template
     * read for the first time this session, a sub-variant deeper than its parent — and a clear that
     * erases the predicted box leaves the real one standing in the sky. Persisted, because the
     * blocks are.</p>
     */
    private final java.util.Map<String, int[]> editorPortalPlotBoxes = new java.util.LinkedHashMap<>();
    /**
     * Where each Workbench build stands, by staged id — {@code [x, y, z, sx, sy, sz]}. The Workbench
     * is the one category whose plots are placed rather than laid out (see {@code WorkbenchPlacement}),
     * so this record IS the layout: a staged build with no entry has no plot until the next entry
     * gives it one, and nothing here ever moves an entry.
     */
    private final java.util.Map<String, int[]> editorWorkbenchPlotBoxes = new java.util.LinkedHashMap<>();
    private long generationSeed;
    /**
     * World X where a player first stood on the train — "spawn" for the reversed bands: distance behind
     * it is what riders earn, and the bands start their lead-gap distance behind it. {@link Long#MAX_VALUE}
     * until someone boards.
     */
    private long reverseOriginX = Long.MAX_VALUE;
    /**
     * How far the train's Sable plot sat from its real X and Z when it last spawned
     * ({@link #setPlotReadoutOffset}); {@link Long#MAX_VALUE} before any train spawned under this field.
     */
    private long plotReadoutDx = Long.MAX_VALUE;
    private long plotReadoutDz = Long.MAX_VALUE;
    /**
     * Lowest world X any counted player has reached, on the train or off it ({@code worldgen.ReverseSlide}),
     * or {@link Long#MAX_VALUE} before anyone has gone behind the origin. World space, never train-relative.
     */
    private long reverseReachX = Long.MAX_VALUE;
    /**
     * World blocks behind the origin covered by walking back along the train into new ground — the only
     * distance that brings the reversed bands closer. Flying, teleporting or walking off-train never adds.
     */
    private long reverseEarned;
    /** Blocks the reversed bands have slid back because players walked off-train past the frontier. Only grows. */
    private long reverseSlide;
    private StartingDimension startingDimension;
    /** Per-world override of the PlayerMob 1-in-N spawn rate; null = use the global COMMON default. */
    private Integer playerMobSpawnOneInOverride;
    /** Per-world override of the behind-the-player PlayerMob spawn percent chance; null = global COMMON default. */
    private Integer playerMobBehindSpawnPercentOverride;
    /**
     * Which Train Builder mode this world was created for, or null in any ordinary world.
     *
     * <p>The mode is picked on the title screen and exists nowhere else, so without persisting it
     * a reopened builder world has no way to know how much train it holds — which the client
     * needs to draw the build bounds.</p>
     */
    private String builderMode;
    /**
     * The registered carriage variant the builder world was <em>stamped from</em> — the source of
     * the blocks standing on the track. Recorded so a mode switch can re-stamp the same carriage
     * even if the registry order changes (a package reload reorders it).
     *
     * <p>Deliberately <b>not</b> the name the build will be saved as: see {@link #builderName}.
     * Conflating the two meant a named build resolved to no registered variant and saved over
     * whichever template happened to be first.</p>
     */
    private String builderVariant;
    /**
     * What the current build will be <em>saved as</em>. Empty or null means an unnamed draft — it
     * exists to build in, and nothing is written to disk until the builder names it.
     */
    private String builderName;
    /** Packed {@code BuilderMirrorFlags} for this build; 0 = no mirroring, which is the default. */
    private int builderMirror;
    /**
     * What kind of thing this build is — {@code whole_carriage}, {@code carriage_room} or
     * {@code parts}. Save needs it: a room and a part are captured from different regions and
     * written to different stores, so without it every Save could only ever write a carriage.
     */
    private String builderSubType;
    /** Which part kind, when {@link #builderSubType} is {@code parts}. */
    private String builderPartKind;
    /**
     * Which {@code TrackKind} this build is, when it is a track-side template rather than part of a
     * carriage — {@code tile}, {@code pillar_middle}, {@code tunnel_portal} and so on. Null or empty
     * for a carriage build.
     *
     * <p>The track modes have no {@link #builderSubType}, because the sub types name the parts of a
     * carriage and a rail is not one. This is the track equivalent, and it is what Save reads to
     * decide which of the eight directories the template belongs in — {@code default} exists in all
     * of them, so the name alone can't say.</p>
     */
    private String builderTrackKind;

    /**
     * How many carriages are actually parked on the track, or {@code -1} when nothing has recorded
     * it yet.
     *
     * <p>A recorded fact, not a re-derived decision, and that distinction is the point. The count
     * was briefly computed from {@link #builderMode} and {@link #builderSubType} at each of the six
     * places that needed it — but those two answer "what is this build for" and "what does it save
     * as", and neither is the same question as "how many carriages did we stamp". They diverge
     * exactly where the Open screen's carriage list does: browsing rooms from outside the train
     * opens a <em>carriage</em> template, which has to save as a whole carriage while standing
     * alone on the track.</p>
     *
     * <p>Written by every path that stamps or clears the train, so the build volumes, the dirty
     * check, the save cut, the cinematic framing and the spawn standoff all read the same number
     * the stamp used.</p>
     */
    private int builderCarriages = -1;
    /**
     * What the builder does with the structures around the build — {@code ghost}, {@code solid} or
     * {@code none}. Null/empty on a world saved before the control existed, which reads as the
     * default.
     *
     * <p>World state rather than a client preference, unlike the two-state ghost toggle it replaces:
     * {@code solid} is the difference between a wall existing and not existing, which everyone in
     * the world has to agree on. See {@code BuilderStructureMode}.</p>
     */
    private String builderStructureMode;
    /**
     * When the structures around the build re-read the template they are made of, or null when this
     * world has never been told. See {@code BuilderStructureRefresh}.
     *
     * <p>World state for the same reason the mode is: while the structures are solid, refreshing
     * them is the server rewriting blocks rather than a client redrawing a ghost.</p>
     */
    private String builderStructureRefresh;
    /**
     * The Stage the builder picked when starting this build, or null/empty when they didn't pick
     * one. Held until the build is saved, at which point the written template is linked to it —
     * without this the stage choice would only decide which blocks got copied and then evaporate.
     */
    private String builderStage;
    /** Per-world override of train-on-contact block breaking; null = use the global COMMON default. */
    private Boolean breakBlocksOnContactOverride;
    /** Per-world one-shot: true once the join-info report (DT version + train seed + mods) has been posted to Discord. */
    private boolean joinReportPosted;
    /** Per-world, never cleared: true once a Free Play player has been seen here (see SharedCarriageMode). */
    private boolean carriagePoolFreePlay;
    /**
     * Per-world admin difficulty travelled-offset (carriages) — the authoritative copy of
     * {@code DungeonTrainConfig.DIFFICULTY_TRAVELLED_OFFSET}, which is a GLOBAL server-config
     * value and would otherwise leak an offset set in one world into every other world.
     * Written through {@code DifficultyOffset.set}; mirrored back into the config on world load
     * by {@code DifficultyOffsetLifecycle}. 0 = fully automatic.
     */
    private int difficultyTravelledOffset;

    /**
     * This world's answer to the custom-Train-Editor-content prompt. Absent on every world saved
     * before the feature landed → {@link CustomContentChoice#UNSET} → the prompt fires on the next
     * join. Written through {@code EditorContentIntegrity.setWorldChoice}, which also mirrors it
     * into the static the Free Play gate reads.
     */
    private CustomContentChoice customContentChoice = CustomContentChoice.UNSET;

    /**
     * True once someone has retuned how often portals arrive in this world
     * ({@code /dungeontrain portal carriage …}).
     *
     * <p>A property of the <b>world</b>, not of whoever typed the command: the track everyone rides
     * was laid at a rate DT did not balance, so the whole world is Free Play. Read it through
     * {@code PortalTuningIntegrity} rather than here — that class caches it so the Free Play gate
     * doesn't touch SavedData on hot paths.</p>
     *
     * <p><b>One-way.</b> Setting the rate back changes nothing already generated, so there is no
     * un-tuning a world.</p>
     */
    private boolean portalRateTuned = false;

    /**
     * True once this world has been seen running with the vanilla {@code keepInventory} game rule
     * turned on.
     *
     * <p>A property of the <b>world</b> for the same reason {@link #portalRateTuned} is: the rule
     * applies to everyone on it, including players who never touched a setting. Read it through
     * {@code KeepInventoryIntegrity} rather than here — that class caches it so the Free Play gate
     * doesn't touch SavedData on hot paths.</p>
     *
     * <p><b>One-way.</b> Gear already carried through a death is in the save, so turning the rule
     * back off does not give the world its stats back.</p>
     */
    private boolean keepInventoryUsed = false;

    /**
     * Has this world been played with custom Train Editor content? Read through
     * {@code EditorContentIntegrity}, which mirrors it into a static.
     *
     * <p><b>One-way.</b> What was collected on the custom train is in the save, so turning the content off
     * or removing it does not make the world Ranked again.</p>
     */
    private boolean customContentPlayed = false;

    /**
     * The first tainting command run on this world from the <b>server side</b> (console, RCON, a
     * command block) — e.g. {@code "/give"} — or empty when there has been none. Non-empty means the
     * whole world is Free Play. Read through {@code ServerCommandIntegrity}. <b>One-way.</b>
     */
    private String serverCommandFreePlay = "";

    /**
     * The first easier-than-normal world setting this world was seen running with — a game rule
     * such as {@code fallDamage} or a {@code server.properties} field such as {@code spawn-monsters}
     * — or empty when none. Non-empty means the whole world is Free Play. Read through
     * {@code WorldSettingsIntegrity}. <b>One-way.</b>
     */
    private String worldSettingFreePlay = "";

    /**
     * True once a player on this world said yes to turning JourneyMap's entity radar on. Until then
     * DT holds the radar off ({@code compat.journeymap.JourneyMapRadarLock}); after it the world is
     * Free Play and the radar is left as the player sets it. Read through
     * {@code JourneyMapRadarIntegrity}. <b>One-way.</b>
     */
    private boolean journeyMapRadarOn = false;

    /**
     * True once any player on this world has gone Free Play for good (their {@code RUN_CHEATED}
     * attachment). Brennan's rule: one player in Free Play puts everyone on the world in Free Play,
     * since items move between players. A property of the <b>world</b> for the same reason
     * {@link #keepInventoryUsed} is, and read through {@code PlayerFreePlayIntegrity} for the same
     * hot-path reason. <b>One-way.</b>
     */
    private boolean playerFreePlay = false;

    /**
     * True for a perks test world: one started from the title screen's tester-only button, the
     * only kind of world perks are switched on in before they launch. Set once at creation, never
     * cleared. Read through {@code PerksGate}, which mirrors it into a static.
     */
    private boolean perksTest = false;

    /**
     * True once a dedicated server has run this world while servers were still being tested
     * ({@code cheat/ServerTest}). Never cleared, so the world stays Server Test wherever it is opened
     * later. Read through {@code ServerTest}, which mirrors it into a static.
     */
    private boolean serverTest = false;

    /** Who first put this world into Free Play ({@link #playerFreePlay}); empty when unknown. */
    private String playerFreePlayName = "";

    /**
     * What they did, as the cause {@code Component}'s JSON, so it is shown to other players in their
     * own language. Empty when unknown (a world backfilled from saves made before this existed).
     */
    private String playerFreePlayCauseJson = "";

    /**
     * Dedicated servers only: how many times a cheat command has put every living run on this world
     * into Free Play. A player whose own seen count is lower was alive for one of them, so their
     * run is Free Play; a run that starts later is not. Read through {@code SharedWorldFairPlay}.
     */
    private int fairPlayEvents = 0;

    /** Why the latest of those happened, as component JSON; empty when there has been none. */
    private String fairPlayEventCauseJson = "";

    /** True once the one-time scan of saved players for an existing Free Play taint has run. */
    private boolean freePlayBackfillDone = false;

    /**
     * Players who have closed the editor's world-space Welcome panel in this world, by UUID.
     *
     * <p>Per player rather than per world: the panel teaches the editor keybinds, and one builder
     * having read them says nothing about the next person to join. Per <em>world</em> rather than in
     * the client config because that is what the dismissal was asked to be — closing it in one world
     * leaves it up in the next.</p>
     *
     * <p>Absent from every world saved before the close button existed, which reads as "nobody has
     * dismissed it" — so the panel keeps showing in old worlds, which is the pre-existing behaviour.</p>
     */
    private final java.util.Set<java.util.UUID> helpPanelDismissed = new java.util.LinkedHashSet<>();

    /**
     * Whether {@code /dungeontrain portal test} rolls fresh room contents each time. World-wide, off
     * by default: a test then stamps the same roll every time, which is what it always did.
     */
    private boolean portalTestReseed = false;
    /** X menu quick toggle → Mirror. Off pauses every template's live mirroring; see {@code EditorQuickToggles}. */
    private boolean editorMirrorOn = true;
    /** X menu quick toggle / Settings → Frame. Off clears the carriage shell round Contents plots. */
    private boolean editorFrameOn = true;
    /** Settings → Place by Weight. On: Effortless Building clipboard shapes place plain blocks rolled by weight. */
    private boolean editorWeightedPlace = false;
    /**
     * The editor Settings that keep an editing value and a test value — Observers, Redstone, TNT,
     * Fluid flow, Auto fly, Mobs. See {@code EditorModeSetting}; go through
     * {@code EditorModeSettingsService.set}, which keeps the gates' copy and every client in step.
     */
    private games.brennan.dungeontrain.editor.EditorModeSettings editorModeSettings =
        games.brennan.dungeontrain.editor.EditorModeSettings.DEFAULTS;


    /**
     * Transient scheduling set of chunk keys ({@link net.minecraft.world.level.ChunkPos#toLong}) whose
     * upside-down mirror is deferred and still pending. NOT serialized — the durable truth is the
     * {@code NEEDS_UPSIDE_DOWN_MIRROR} chunk attachment; this set is only a fast-path work list, rebuilt
     * from {@code ChunkEvent.Load} enqueues (+ the reconciling scan) after a reload. A {@link LinkedHashSet}
     * so it dedups (a chunk enqueued at gen, on reload, and by the scan is only processed once) while
     * keeping insertion order as a stable tiebreak. Main-thread only (Load + level tick both run there).
     */
    private final java.util.Set<Long> pendingMirrorChunks = new java.util.LinkedHashSet<>();

    /**
     * Transient READY subset of {@link #pendingMirrorChunks}: chunks whose full 3×3 neighbourhood is
     * loaded, so their deferred mirror can actually be applied this tick. The per-tick drain iterates
     * ONLY this set, so it never re-scans the un-appliable frontier ring (chunks whose outer neighbours
     * are beyond sim-distance) that otherwise pegs the pending backlog and wastes ~1–3 ms/tick. A chunk
     * is promoted here from a {@code ChunkEvent.Load} that completes its neighbourhood (see
     * {@code WorldUpsideDownEvents.promoteNeighbourhood}) or by the low-frequency reconcile in the drain;
     * it is demoted back if the final apply-time {@code neighboursFull} guard fails (a neighbour unloaded
     * since promotion). NOT serialized — derived from {@link #pendingMirrorChunks} + the durable marker.
     * {@link LinkedHashSet} for dedup + stable insertion-order tiebreak. Main-thread only.
     */
    private final java.util.Set<Long> readyMirrorChunks = new java.util.LinkedHashSet<>();

    /**
     * Shared carriages this world has already placed. Sent to the relay as the lease exclude-list so a
     * world doesn't meet the same community build twice — the point of the feature is breadth, and a
     * repeat reads as the generator running out of ideas. Serialized as a flat int array (the identity
     * is one number).
     */
    private final games.brennan.dungeontrain.train.UsedCarriageIds usedCarriageIds =
            new games.brennan.dungeontrain.train.UsedCarriageIds();

    /**
     * Dimensional-carriage pairs whose room was rolled with the own-books library weighted up —
     * the rider had written a book that run. Kept because nothing else about that roll survives a
     * restart (the run counter and the standing structures are both in memory), and a pair that
     * re-rolled without it could come back as a different room. Serialized as a flat int array.
     */
    private final java.util.Set<Integer> ownShelfPairs = new java.util.LinkedHashSet<>();
    /** Whose tribute room each pair drew: the relay's id of a stranger's, or {@link #OWN_TRIBUTE_ROOM}. */
    private final java.util.Map<Integer, Integer> tributeRoomPicks = new java.util.LinkedHashMap<>();
    /** Whose own tribute room (dashless uuid) each pair last stood, so a room recalled after a restart is still theirs. */
    private final java.util.Map<Integer, String> tributeRoomOwners = new java.util.LinkedHashMap<>();

    /** Most author-room picks remembered; well past the pairs that can stand at once. */
    private static final int MAX_AUTHOR_ROOM_PICKS = 512;

    /**
     * Rooms rolled through a group's visit rules (ordered steps, seen again, weight after the Xth
     * visit), by pair key. Such a roll depends on who it was rolled for and what they had seen, none
     * of which survives a restart, so a pair that re-plans reads its room back from here. Bounded by
     * {@link #MAX_AUTHOR_ROOM_PICKS}, oldest first out.
     */
    private final java.util.LinkedHashMap<Integer, String> visitRuledPicks = new java.util.LinkedHashMap<>();

    /**
     * Pair key to {@code "<room>|<settings tag>"} for pairs that stand another world's room, turned,
     * in place of one of their own ({@code PortalTurnedCopies}). Such a pair never rolled a room, so
     * nothing else says what it stands after a restart. Bounded by {@link #MAX_AUTHOR_ROOM_PICKS},
     * oldest first out.
     */
    private final java.util.LinkedHashMap<Integer, String> turnedCopyPairs = new java.util.LinkedHashMap<>();

    /**
     * Pair key → {@code "<room>|<share>"} for pairs that landed on an author room. The room was fitted
     * to an author or a self count fetched from the relay, neither of which is guaranteed to read the
     * same after a restart, so the answer is kept rather than re-derived. Oldest dropped past
     * {@link #MAX_AUTHOR_ROOM_PICKS}.
     */
    private final java.util.LinkedHashMap<Integer, String> authorRoomPicks = new java.util.LinkedHashMap<>();

    /**
     * What a Train Builder world has uploaded to the relay — one record per saved template. Empty in
     * every ordinary world. Its credentials cannot be re-derived, which is why they are saved rather
     * than held in memory; see {@link games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds}.
     */
    private final games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds builderRelayBuilds =
            new games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds();

    /**
     * Who may open the F3+4 debug panel, and until when — the server's cache of what the relay last
     * said. Saved so a grant survives a restart and a relay outage; see
     * {@link games.brennan.dungeontrain.debug.DebugAccessGrants}. Empty in every world nobody has
     * been granted access in, which is nearly all of them.
     */
    private final games.brennan.dungeontrain.debug.DebugAccessGrants debugGrants =
            new games.brennan.dungeontrain.debug.DebugAccessGrants();

    private DungeonTrainWorldData(int trainY, boolean startsWithTrain, CarriageDims dims, long generationSeed, StartingDimension startingDimension) {
        this.trainY = trainY;
        this.startsWithTrain = startsWithTrain;
        this.dims = dims;
        this.generationSeed = generationSeed;
        this.startingDimension = startingDimension;
    }

    public static DungeonTrainWorldData get(ServerLevel overworld) {
        DungeonTrainWorldData data = overworld.getDataStorage().computeIfAbsent(FACTORY, NAME);
        // Fresh world (or legacy save whose NBT tag is missing → loaded as seed=0):
        // derive the per-world seed deterministically from the level seed so two
        // worlds created with the same seed bake identical band terrain/biomes.
        // Existing saves keep their persisted (nonzero) seed. Mark dirty so the
        // derived seed persists.
        if (data.generationSeed == 0L) {
            data.generationSeed = deriveGenerationSeed(overworld.getSeed());
            data.setDirty();
        }
        return data;
    }

    /**
     * Deterministic per-world generation seed: splitmix64 finalizer (same constants as
     * {@code MountainNoise.hash01}) over the level seed mixed with a mod-specific salt.
     * Pure function of the world seed — same seed, same band layout — while staying
     * decorrelated from vanilla's own seed-derived streams. Never returns {@code 0}
     * (the "unseeded" NBT sentinel).
     */
    private static long deriveGenerationSeed(long worldSeed) {
        long h = worldSeed ^ GENERATION_SEED_SALT;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h ^= (h >>> 31);
        return h != 0L ? h : GENERATION_SEED_SALT;
    }

    /** "DTrGenS1" — salt decorrelating the generation seed from the raw level seed. */
    private static final long GENERATION_SEED_SALT = 0x44547247656E5331L;

    /** Enqueue a chunk key for the deferred upside-down mirror drain (dedup; main-thread only). New keys
     *  start in WAITING (pending only) — they are promoted to READY once their neighbourhood is loaded. */
    public void enqueueMirrorChunk(long chunkKey) {
        pendingMirrorChunks.add(chunkKey);
    }

    /**
     * The live pending-mirror work set (chunk keys) — the full backlog (WAITING ∪ READY), mirroring the
     * durable marker. Drives the {@code [ud-drain] backlog=} count and the reconcile scan. Mutable +
     * main-thread only; not persisted (the chunk attachment is the durable marker).
     */
    public java.util.Set<Long> pendingMirrorChunks() {
        return pendingMirrorChunks;
    }

    /**
     * The READY subset the drain iterates (chunks whose 3×3 neighbourhood is loaded). Mutable +
     * main-thread only. See {@link #readyMirrorChunks} field doc.
     */
    public java.util.Set<Long> readyMirrorChunks() {
        return readyMirrorChunks;
    }

    /** Mark a pending chunk READY (its neighbourhood is now loaded). Idempotent; no-op if not pending. */
    public void promoteMirrorChunk(long chunkKey) {
        if (pendingMirrorChunks.contains(chunkKey)) {
            readyMirrorChunks.add(chunkKey);
        }
    }

    /** Return a pending chunk to WAITING (a neighbour unloaded before it could apply). Keeps it pending. */
    public void demoteMirrorChunk(long chunkKey) {
        readyMirrorChunks.remove(chunkKey);
    }

    /** Remove a chunk from the mirror work list entirely (applied, unloaded, or marker already cleared). */
    public void removeMirrorChunk(long chunkKey) {
        pendingMirrorChunks.remove(chunkKey);
        readyMirrorChunks.remove(chunkKey);
    }

    static DungeonTrainWorldData createDefault() {
        DungeonTrainWorldData data = new DungeonTrainWorldData(
                DungeonTrainConfig.getTrainY(),
                true,
                CarriageDims.DEFAULT,
                0L,
                StartingDimension.OVERWORLD
        );
        // A brand-new world has no plots to clear — the only case the flag may honestly be false.
        data.editorPlotsStamped = false;
        return data;
    }

    static DungeonTrainWorldData load(CompoundTag tag) {
        int y = tag.contains(TAG_TRAIN_Y)
            ? clampY(tag.getInt(TAG_TRAIN_Y))
            : DungeonTrainConfig.getTrainY();
        boolean s = !tag.contains(TAG_STARTS_WITH_TRAIN) || tag.getBoolean(TAG_STARTS_WITH_TRAIN);
        // If any dims tag is missing, fall back to DEFAULT rather than mixing
        // partial legacy values with current defaults — keeps the footprint
        // coherent for pre-0.21 world saves.
        boolean hasAllDims = tag.contains(TAG_CARRIAGE_LENGTH)
                && tag.contains(TAG_CARRIAGE_WIDTH)
                && tag.contains(TAG_CARRIAGE_HEIGHT);
        CarriageDims d = hasAllDims
                ? CarriageDims.clamp(
                        tag.getInt(TAG_CARRIAGE_LENGTH),
                        tag.getInt(TAG_CARRIAGE_WIDTH),
                        tag.getInt(TAG_CARRIAGE_HEIGHT))
                : CarriageDims.DEFAULT;
        long seed = tag.contains(TAG_GENERATION_SEED) ? tag.getLong(TAG_GENERATION_SEED) : 0L;
        StartingDimension sd = tag.contains(TAG_STARTING_DIMENSION)
                ? StartingDimension.fromNbt(tag.getString(TAG_STARTING_DIMENSION))
                : StartingDimension.OVERWORLD;
        DungeonTrainWorldData data = new DungeonTrainWorldData(y, s, d, seed, sd);
        // Optional per-world override; absent on legacy / un-overridden worlds → null → global default.
        if (tag.contains(TAG_PLAYER_MOB_SPAWN_OVERRIDE)) {
            data.playerMobSpawnOneInOverride = tag.getInt(TAG_PLAYER_MOB_SPAWN_OVERRIDE);
        }
        if (tag.contains(TAG_PLAYER_MOB_BEHIND_SPAWN_OVERRIDE)) {
            data.playerMobBehindSpawnPercentOverride = tag.getInt(TAG_PLAYER_MOB_BEHIND_SPAWN_OVERRIDE);
        }
        if (tag.contains(TAG_BREAK_BLOCKS_ON_CONTACT_OVERRIDE)) {
            data.breakBlocksOnContactOverride = tag.getBoolean(TAG_BREAK_BLOCKS_ON_CONTACT_OVERRIDE);
        }
        // Absent on worlds saved before the flag existed → true → plots are cleared as they always were.
        if (tag.contains(TAG_EDITOR_PLOTS_STAMPED)) {
            data.editorPlotsStamped = tag.getBoolean(TAG_EDITOR_PLOTS_STAMPED);
        }
        if (tag.contains(TAG_EDITOR_CONTENTS_SIZE)) {
            data.editorContentsSize = tag.getString(TAG_EDITOR_CONTENTS_SIZE);
        }
        if (tag.contains(TAG_EDITOR_STAMPED_CATEGORY)) {
            data.editorStampedCategory = tag.getString(TAG_EDITOR_STAMPED_CATEGORY);
        }
        // Absent on worlds saved before the reverse slide existed → no frontier yet, no slide.
        if (tag.contains(TAG_REVERSE_ORIGIN_X)) data.reverseOriginX = tag.getLong(TAG_REVERSE_ORIGIN_X);
        if (tag.contains(TAG_PLOT_READOUT_DX) && tag.contains(TAG_PLOT_READOUT_DZ)) {
            data.plotReadoutDx = tag.getLong(TAG_PLOT_READOUT_DX);
            data.plotReadoutDz = tag.getLong(TAG_PLOT_READOUT_DZ);
        }
        if (tag.contains(TAG_REVERSE_REACH_X)) data.reverseReachX = tag.getLong(TAG_REVERSE_REACH_X);
        if (tag.contains(TAG_REVERSE_EARNED)) data.reverseEarned = Math.max(0L, tag.getLong(TAG_REVERSE_EARNED));
        if (tag.contains(TAG_REVERSE_SLIDE)) data.reverseSlide = Math.max(0L, tag.getLong(TAG_REVERSE_SLIDE));
        // Absent on legacy worlds → false → the join-info report fires once on the next join.
        if (tag.contains(TAG_JOIN_REPORT_POSTED)) {
            data.joinReportPosted = tag.getBoolean(TAG_JOIN_REPORT_POSTED);
        }
        // Absent on worlds saved before it existed → false: they taint the next time a Free Play player is seen.
        data.carriagePoolFreePlay = tag.getBoolean(TAG_CARRIAGE_POOL_FREE_PLAY);
        // Absent on worlds saved before the offset became per-world → 0 → fully automatic,
        // which is exactly the reset those worlds should get.
        if (tag.contains(TAG_DIFFICULTY_TRAVELLED_OFFSET)) {
            data.difficultyTravelledOffset = clampDifficultyOffset(tag.getInt(TAG_DIFFICULTY_TRAVELLED_OFFSET));
        }
        // Absent on legacy worlds → UNSET → the custom-content prompt fires on the next join.
        if (tag.contains(TAG_CUSTOM_CONTENT_CHOICE)) {
            data.customContentChoice = CustomContentChoice.fromNbt(tag.getString(TAG_CUSTOM_CONTENT_CHOICE));
        }
        // Absent on every world saved before the preset was recorded → stays unknown (null).
        if (tag.contains(DungeonTrainSave.PRESET_MARKER_TAG)) {
            data.dungeonTrainPreset = tag.getBoolean(DungeonTrainSave.PRESET_MARKER_TAG);
        }
        // Absent on every world saved before the rate was settable → false, which is correct: those
        // worlds ran at the rate DT balanced.
        data.portalRateTuned = tag.getBoolean(TAG_PORTAL_RATE_TUNED);
        // Absent on every world saved before this was tracked → false. Those worlds latch on the
        // next tick anyway if the rule is still on, so nothing is missed.
        data.keepInventoryUsed = tag.getBoolean(TAG_KEEP_INVENTORY_USED);
        // Absent on every world saved before this was tracked → false: one whose content is already gone
        // keeps the Ranked run it was given back, one still running with it latches as it loads.
        data.customContentPlayed = tag.getBoolean(TAG_CUSTOM_CONTENT_PLAYED);
        // Absent on every world saved before these were tracked → "" (clean). A world still running
        // with an easier setting latches again within a second of loading.
        data.serverCommandFreePlay = tag.getString(TAG_SERVER_COMMAND_FREE_PLAY);
        data.worldSettingFreePlay = tag.getString(TAG_WORLD_SETTING_FREE_PLAY);
        data.journeyMapRadarOn = tag.getBoolean(TAG_JOURNEYMAP_RADAR_ON);
        // Absent on every world saved before Free Play went world-wide → false, and the backfill
        // flag false too, so PlayerFreePlayIntegrity scans that world's players once on load.
        data.playerFreePlay = tag.getBoolean(TAG_PLAYER_FREE_PLAY);
        data.perksTest = tag.getBoolean(TAG_PERKS_TEST);
        data.serverTest = tag.getBoolean(TAG_SERVER_TEST);
        data.playerFreePlayName = tag.getString(TAG_PLAYER_FREE_PLAY_NAME);
        data.playerFreePlayCauseJson = tag.getString(TAG_PLAYER_FREE_PLAY_CAUSE);
        data.freePlayBackfillDone = tag.getBoolean(TAG_FREE_PLAY_BACKFILL_DONE);
        data.fairPlayEvents = tag.getInt(TAG_FAIR_PLAY_EVENTS);
        data.fairPlayEventCauseJson = tag.getString(TAG_FAIR_PLAY_EVENT_CAUSE);
        // getIntArray returns an empty array for an absent key, so worlds saved before shared carriages
        // simply start having placed nothing.
        data.usedCarriageIds.loadFrom(tag.getIntArray(TAG_USED_CARRIAGE_IDS));
        // Empty for an absent key too, so a world saved before this was tracked has boosted nothing.
        for (int pairKey : tag.getIntArray(TAG_OWN_SHELF_PAIRS)) data.ownShelfPairs.add(pairKey);
        int[] tributePicks = tag.getIntArray(TAG_TRIBUTE_ROOM_PICKS);
        for (int i = 0; i + 1 < tributePicks.length; i += 2) data.tributeRoomPicks.put(tributePicks[i], tributePicks[i + 1]);
        data.tributeRoomOwners.putAll(decodeTributeRoomOwners(tag.getCompound(TAG_TRIBUTE_ROOM_OWNERS)));
        // Absent on every world saved before author rooms were rolled together → nothing remembered.
        net.minecraft.nbt.CompoundTag picks = tag.getCompound(TAG_AUTHOR_ROOM_PICKS);
        for (String key : picks.getAllKeys()) {
            try {
                data.authorRoomPicks.put(Integer.parseInt(key), picks.getString(key));
            } catch (NumberFormatException ignored) {
                // A hand-edited key that is not a pair key names no pair; skip it.
            }
        }
        // Absent on every world saved before ordered sub-variants → nothing remembered.
        // Absent on every world saved before a pair could stand another world's room.
        net.minecraft.nbt.CompoundTag turnedCopies = tag.getCompound(TAG_TURNED_COPY_PAIRS);
        for (String key : turnedCopies.getAllKeys()) {
            try {
                data.turnedCopyPairs.put(Integer.parseInt(key), turnedCopies.getString(key));
            } catch (NumberFormatException ignored) {
                // A hand-edited key that is not a pair key names no pair; skip it.
            }
        }
        net.minecraft.nbt.CompoundTag ruled = tag.getCompound(TAG_VISIT_RULED_PICKS);
        for (String key : ruled.getAllKeys()) {
            try {
                data.visitRuledPicks.put(Integer.parseInt(key), ruled.getString(key));
            } catch (NumberFormatException ignored) {
                // A hand-edited key that is not a pair key names no pair; skip it.
            }
        }
        // Absent in every world that has never uploaded a build, which is every non-builder world.
        data.builderRelayBuilds.loadFrom(
                tag.getList(TAG_BUILDER_RELAY_BUILDS, net.minecraft.nbt.Tag.TAG_COMPOUND));
        // Absent in every world nobody has been granted debug-panel access in. Lapsed entries are
        // dropped by loadFrom, so a save that outlived its grants comes back granting nothing.
        data.debugGrants.loadFrom(
                tag.getList(TAG_DEBUG_GRANTS, net.minecraft.nbt.Tag.TAG_COMPOUND));
        // Absent on every world saved before plot boxes were recorded; those clear at the predicted
        // layout, as they always did, until their next stamp records where things really are.
        if (tag.contains(TAG_EDITOR_PORTAL_PLOT_BOXES, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            CompoundTag boxes = tag.getCompound(TAG_EDITOR_PORTAL_PLOT_BOXES);
            for (String name : boxes.getAllKeys()) {
                int[] box = boxes.getIntArray(name);
                if (box.length == 6) data.editorPortalPlotBoxes.put(name, box);
            }
        }
        if (tag.contains(TAG_EDITOR_WORKBENCH_PLOT_BOXES, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            CompoundTag boxes = tag.getCompound(TAG_EDITOR_WORKBENCH_PLOT_BOXES);
            for (String id : boxes.getAllKeys()) {
                int[] box = boxes.getIntArray(id);
                if (box.length == 6) data.editorWorkbenchPlotBoxes.put(id, box);
            }
        }
        // Absent in every non-builder world (and in builder worlds saved before the stamp ran).
        if (tag.contains(TAG_BUILDER_MODE)) {
            data.builderMode = tag.getString(TAG_BUILDER_MODE);
        }
        if (tag.contains(TAG_BUILDER_VARIANT)) {
            data.builderVariant = tag.getString(TAG_BUILDER_VARIANT);
        }
        if (tag.contains(TAG_BUILDER_STAGE)) {
            data.builderStage = tag.getString(TAG_BUILDER_STAGE);
        }
        if (tag.contains(TAG_BUILDER_NAME)) {
            data.builderName = tag.getString(TAG_BUILDER_NAME);
        }
        // getInt returns 0 for an absent key, which is exactly "no mirroring".
        data.builderMirror = tag.getInt(TAG_BUILDER_MIRROR);
        if (tag.contains(TAG_BUILDER_SUB_TYPE)) {
            data.builderSubType = tag.getString(TAG_BUILDER_SUB_TYPE);
        }
        if (tag.contains(TAG_BUILDER_TRACK_KIND)) {
            data.builderTrackKind = tag.getString(TAG_BUILDER_TRACK_KIND);
        }
        if (tag.contains(TAG_BUILDER_PART_KIND)) {
            data.builderPartKind = tag.getString(TAG_BUILDER_PART_KIND);
        }
        // Absent in every builder world saved before the count was recorded. Left at -1 rather than
        // read as 0, so callers can tell "no train" from "nobody wrote it down" and fall back to
        // the mode's own count — which is what those worlds were in fact stamped with.
        if (tag.contains(TAG_BUILDER_CARRIAGES)) {
            data.builderCarriages = tag.getInt(TAG_BUILDER_CARRIAGES);
        }
        // Absent in every builder world saved before the structure control existed. Left null, which
        // BuilderStructureMode.orDefault reads as ghosts — those worlds must not come up with
        // scenery stood inside a build somebody left half-finished.
        if (tag.contains(TAG_BUILDER_STRUCTURE_MODE)) {
            data.builderStructureMode = tag.getString(TAG_BUILDER_STRUCTURE_MODE);
        }
        // Absent in every world saved before the refresh control existed. Left null, which
        // BuilderStructureRefresh.orDefault reads as instant — the room copies were live before
        // there was a control, and loading an old world must not quietly stop them being.
        if (tag.contains(TAG_BUILDER_STRUCTURE_REFRESH)) {
            data.builderStructureRefresh = tag.getString(TAG_BUILDER_STRUCTURE_REFRESH);
        }
        // Absent until somebody closes the editor Welcome panel, which is most worlds. Unparseable
        // entries are skipped rather than failing the whole load — a malformed uuid only costs that
        // one player their dismissal.
        if (tag.contains(TAG_PORTAL_TEST_RESEED)) {
            data.portalTestReseed = tag.getBoolean(TAG_PORTAL_TEST_RESEED);
        }
        data.editorModeSettings = games.brennan.dungeontrain.editor.EditorModeSettings.load(tag);
        if (tag.contains(TAG_EDITOR_MIRROR_ON)) {
            data.editorMirrorOn = tag.getBoolean(TAG_EDITOR_MIRROR_ON);
        }
        if (tag.contains(TAG_EDITOR_FRAME_ON)) {
            data.editorFrameOn = tag.getBoolean(TAG_EDITOR_FRAME_ON);
        }
        if (tag.contains(TAG_EDITOR_WEIGHTED_PLACE)) {
            data.editorWeightedPlace = tag.getBoolean(TAG_EDITOR_WEIGHTED_PLACE);
        }
        if (tag.contains(TAG_HELP_PANEL_DISMISSED)) {
            net.minecraft.nbt.ListTag dismissed =
                    tag.getList(TAG_HELP_PANEL_DISMISSED, net.minecraft.nbt.Tag.TAG_STRING);
            for (int i = 0; i < dismissed.size(); i++) {
                try {
                    data.helpPanelDismissed.add(java.util.UUID.fromString(dismissed.getString(i)));
                } catch (IllegalArgumentException ignored) {
                    // not a uuid — drop it
                }
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt(TAG_TRAIN_Y, trainY);
        tag.putBoolean(TAG_STARTS_WITH_TRAIN, startsWithTrain);
        tag.putInt(TAG_CARRIAGE_LENGTH, dims.length());
        tag.putInt(TAG_CARRIAGE_WIDTH, dims.width());
        tag.putInt(TAG_CARRIAGE_HEIGHT, dims.height());
        tag.putLong(TAG_GENERATION_SEED, generationSeed);
        if (reverseOriginX != Long.MAX_VALUE) tag.putLong(TAG_REVERSE_ORIGIN_X, reverseOriginX);
        if (hasPlotReadoutOffset()) {
            tag.putLong(TAG_PLOT_READOUT_DX, plotReadoutDx);
            tag.putLong(TAG_PLOT_READOUT_DZ, plotReadoutDz);
        }
        if (reverseReachX != Long.MAX_VALUE) tag.putLong(TAG_REVERSE_REACH_X, reverseReachX);
        if (reverseEarned > 0L) tag.putLong(TAG_REVERSE_EARNED, reverseEarned);
        if (reverseSlide > 0L) tag.putLong(TAG_REVERSE_SLIDE, reverseSlide);
        tag.putString(TAG_STARTING_DIMENSION, startingDimension.nbtId());
        // Only persist the override when set, so "unset" stays distinguishable from "0 (disabled)".
        if (playerMobSpawnOneInOverride != null) {
            tag.putInt(TAG_PLAYER_MOB_SPAWN_OVERRIDE, playerMobSpawnOneInOverride);
        }
        if (playerMobBehindSpawnPercentOverride != null) {
            tag.putInt(TAG_PLAYER_MOB_BEHIND_SPAWN_OVERRIDE, playerMobBehindSpawnPercentOverride);
        }
        if (breakBlocksOnContactOverride != null) {
            tag.putBoolean(TAG_BREAK_BLOCKS_ON_CONTACT_OVERRIDE, breakBlocksOnContactOverride);
        }
        if (dungeonTrainPreset != null) {
            tag.putBoolean(DungeonTrainSave.PRESET_MARKER_TAG, dungeonTrainPreset);
        }
        tag.putBoolean(TAG_JOIN_REPORT_POSTED, joinReportPosted);
        tag.putBoolean(TAG_CARRIAGE_POOL_FREE_PLAY, carriagePoolFreePlay);
        tag.putBoolean(TAG_EDITOR_PLOTS_STAMPED, editorPlotsStamped);
        tag.putString(TAG_EDITOR_STAMPED_CATEGORY, editorStampedCategory);
        tag.putString(TAG_EDITOR_CONTENTS_SIZE, editorContentsSize);
        tag.putInt(TAG_DIFFICULTY_TRAVELLED_OFFSET, difficultyTravelledOffset);
        tag.putString(TAG_CUSTOM_CONTENT_CHOICE, customContentChoice.nbtId());
        tag.putBoolean(TAG_PORTAL_RATE_TUNED, portalRateTuned);
        tag.putBoolean(TAG_KEEP_INVENTORY_USED, keepInventoryUsed);
        tag.putBoolean(TAG_CUSTOM_CONTENT_PLAYED, customContentPlayed);
        tag.putString(TAG_SERVER_COMMAND_FREE_PLAY, serverCommandFreePlay);
        tag.putString(TAG_WORLD_SETTING_FREE_PLAY, worldSettingFreePlay);
        tag.putBoolean(TAG_JOURNEYMAP_RADAR_ON, journeyMapRadarOn);
        tag.putBoolean(TAG_PLAYER_FREE_PLAY, playerFreePlay);
        tag.putBoolean(TAG_PERKS_TEST, perksTest);
        tag.putBoolean(TAG_SERVER_TEST, serverTest);
        tag.putString(TAG_PLAYER_FREE_PLAY_NAME, playerFreePlayName);
        tag.putString(TAG_PLAYER_FREE_PLAY_CAUSE, playerFreePlayCauseJson);
        tag.putBoolean(TAG_FREE_PLAY_BACKFILL_DONE, freePlayBackfillDone);
        if (fairPlayEvents > 0) {
            tag.putInt(TAG_FAIR_PLAY_EVENTS, fairPlayEvents);
            tag.putString(TAG_FAIR_PLAY_EVENT_CAUSE, fairPlayEventCauseJson);
        }
        tag.putIntArray(TAG_USED_CARRIAGE_IDS, usedCarriageIds.toIntArray());
        if (!ownShelfPairs.isEmpty()) {
            tag.putIntArray(TAG_OWN_SHELF_PAIRS,
                ownShelfPairs.stream().mapToInt(Integer::intValue).toArray());
        }
        if (!tributeRoomPicks.isEmpty()) {
            tag.putIntArray(TAG_TRIBUTE_ROOM_PICKS, tributeRoomPicks.entrySet().stream()
                .flatMapToInt(e -> java.util.stream.IntStream.of(e.getKey(), e.getValue())).toArray());
        }
        if (!tributeRoomOwners.isEmpty()) tag.put(TAG_TRIBUTE_ROOM_OWNERS, encodeTributeRoomOwners(tributeRoomOwners));
        if (!authorRoomPicks.isEmpty()) {
            net.minecraft.nbt.CompoundTag picks = new net.minecraft.nbt.CompoundTag();
            authorRoomPicks.forEach((pairKey, pick) -> picks.putString(Integer.toString(pairKey), pick));
            tag.put(TAG_AUTHOR_ROOM_PICKS, picks);
        }
        if (!turnedCopyPairs.isEmpty()) {
            net.minecraft.nbt.CompoundTag turnedCopies = new net.minecraft.nbt.CompoundTag();
            turnedCopyPairs.forEach((pairKey, copy) -> turnedCopies.putString(Integer.toString(pairKey), copy));
            tag.put(TAG_TURNED_COPY_PAIRS, turnedCopies);
        }
        if (!visitRuledPicks.isEmpty()) {
            net.minecraft.nbt.CompoundTag ruled = new net.minecraft.nbt.CompoundTag();
            visitRuledPicks.forEach((pairKey, room) -> ruled.putString(Integer.toString(pairKey), room));
            tag.put(TAG_VISIT_RULED_PICKS, ruled);
        }
        if (!builderRelayBuilds.isEmpty()) {
            tag.put(TAG_BUILDER_RELAY_BUILDS, builderRelayBuilds.toTag());
        }
        if (!debugGrants.isEmpty()) {
            tag.put(TAG_DEBUG_GRANTS, debugGrants.toTag());
        }
        if (!editorPortalPlotBoxes.isEmpty()) {
            CompoundTag boxes = new CompoundTag();
            for (java.util.Map.Entry<String, int[]> e : editorPortalPlotBoxes.entrySet()) {
                boxes.putIntArray(e.getKey(), e.getValue());
            }
            tag.put(TAG_EDITOR_PORTAL_PLOT_BOXES, boxes);
        }
        if (!editorWorkbenchPlotBoxes.isEmpty()) {
            CompoundTag boxes = new CompoundTag();
            for (java.util.Map.Entry<String, int[]> e : editorWorkbenchPlotBoxes.entrySet()) {
                boxes.putIntArray(e.getKey(), e.getValue());
            }
            tag.put(TAG_EDITOR_WORKBENCH_PLOT_BOXES, boxes);
        }
        if (builderMode != null) {
            tag.putString(TAG_BUILDER_MODE, builderMode);
        }
        if (builderVariant != null) {
            tag.putString(TAG_BUILDER_VARIANT, builderVariant);
        }
        if (builderStage != null) {
            tag.putString(TAG_BUILDER_STAGE, builderStage);
        }
        if (builderName != null) {
            tag.putString(TAG_BUILDER_NAME, builderName);
        }
        if (builderMirror != 0) {
            tag.putInt(TAG_BUILDER_MIRROR, builderMirror);
        }
        if (builderSubType != null) {
            tag.putString(TAG_BUILDER_SUB_TYPE, builderSubType);
        }
        if (builderTrackKind != null) {
            tag.putString(TAG_BUILDER_TRACK_KIND, builderTrackKind);
        }
        if (builderPartKind != null) {
            tag.putString(TAG_BUILDER_PART_KIND, builderPartKind);
        }
        if (builderCarriages >= 0) {
            tag.putInt(TAG_BUILDER_CARRIAGES, builderCarriages);
        }
        if (builderStructureMode != null) {
            tag.putString(TAG_BUILDER_STRUCTURE_MODE, builderStructureMode);
        }
        if (builderStructureRefresh != null) {
            tag.putString(TAG_BUILDER_STRUCTURE_REFRESH, builderStructureRefresh);
        }
        if (!helpPanelDismissed.isEmpty()) {
            net.minecraft.nbt.ListTag dismissed = new net.minecraft.nbt.ListTag();
            for (java.util.UUID id : helpPanelDismissed) {
                dismissed.add(net.minecraft.nbt.StringTag.valueOf(id.toString()));
            }
            tag.put(TAG_HELP_PANEL_DISMISSED, dismissed);
        }
        if (portalTestReseed) tag.putBoolean(TAG_PORTAL_TEST_RESEED, true);
        editorModeSettings.save(tag);
        if (!editorMirrorOn) tag.putBoolean(TAG_EDITOR_MIRROR_ON, false);
        if (!editorFrameOn) tag.putBoolean(TAG_EDITOR_FRAME_ON, false);
        if (editorWeightedPlace) tag.putBoolean(TAG_EDITOR_WEIGHTED_PLACE, true);
        return tag;
    }

    /** True when {@code playerId} has closed the editor's world-space Welcome panel in this world. */
    public boolean isHelpPanelDismissed(java.util.UUID playerId) {
        return helpPanelDismissed.contains(playerId);
    }

    /** True when each {@code portal test} should roll fresh room contents. */
    public boolean isPortalTestReseed() {
        return portalTestReseed;
    }

    /** True unless the X menu's Mirror quick toggle is Off: live mirroring runs as each template's axes say. */
    public boolean isEditorMirrorOn() {
        return editorMirrorOn;
    }

    /** X menu → Mirror On / Off. Go through {@code EditorQuickToggles.setMirror}, which tells every client. */
    public void setEditorMirrorOn(boolean on) {
        if (editorMirrorOn == on) return;
        editorMirrorOn = on;
        setDirty();
    }

    /** True unless the Frame setting is Off: Contents plots stand inside their carriage shell. */
    public boolean isEditorFrameOn() {
        return editorFrameOn;
    }

    /** X menu / Settings → Frame On / Off. Go through {@code EditorQuickToggles.setFrame}, which restamps the plots. */
    public void setEditorFrameOn(boolean on) {
        if (editorFrameOn == on) return;
        editorFrameOn = on;
        setDirty();
    }

    /** True when Settings → Place by Weight is On: Effortless Building clipboard shapes place plain blocks by weight. */
    public boolean isEditorWeightedPlace() {
        return editorWeightedPlace;
    }

    /** Settings → Place by Weight On / Off. Go through {@code EditorQuickToggles.setWeightedPlace}, which tells every client. */
    public void setEditorWeightedPlace(boolean on) {
        if (editorWeightedPlace == on) return;
        editorWeightedPlace = on;
        setDirty();
    }

    /** Every editing and test value of the per-mode editor Settings. */
    public games.brennan.dungeontrain.editor.EditorModeSettings editorModeSettings() {
        return editorModeSettings;
    }

    /** Replace them. Go through {@code EditorModeSettingsService.set}, which tells the gates and every client. */
    public void setEditorModeSettings(games.brennan.dungeontrain.editor.EditorModeSettings next) {
        if (editorModeSettings.equals(next)) return;
        editorModeSettings = next;
        setDirty();
    }

    /** Whether a train has spawned since the plot readout offset was recorded. */
    public boolean hasPlotReadoutOffset() {
        return plotReadoutDx != Long.MAX_VALUE && plotReadoutDz != Long.MAX_VALUE;
    }

    /** Plot X minus real X of the train at its last spawn; meaningful only when {@link #hasPlotReadoutOffset}. */
    public long getPlotReadoutDx() {
        return plotReadoutDx;
    }

    /** Plot Z minus real Z of the train at its last spawn; meaningful only when {@link #hasPlotReadoutOffset}. */
    public long getPlotReadoutDz() {
        return plotReadoutDz;
    }

    /**
     * Record how far the train's Sable plot sits from where it really is, at the moment it spawns. A
     * readout of a block on a carriage takes this off its X and Z, so it reads near where the train
     * started instead of some 20 million blocks out. Overwritten by every spawn. Saved when it changes.
     */
    public void setPlotReadoutOffset(long dx, long dz) {
        if (dx == Long.MAX_VALUE || dz == Long.MAX_VALUE) return;
        if (dx == plotReadoutDx && dz == plotReadoutDz) return;
        plotReadoutDx = dx;
        plotReadoutDz = dz;
        setDirty();
    }

    /** World X of the first boarding, or {@link Long#MAX_VALUE} before anyone has boarded. */
    public long getReverseOriginX() {
        return reverseOriginX;
    }

    /** Lowest world X any counted player has reached, or {@link Long#MAX_VALUE} before anyone has. */
    public long getReverseReachX() {
        return reverseReachX;
    }

    /** World blocks behind the origin earned on the train. */
    public long getReverseEarned() {
        return reverseEarned;
    }

    /** Blocks the reversed bands behind spawn have slid back (see {@code worldgen.ReverseSlide}). */
    public long getReverseSlide() {
        return reverseSlide;
    }

    /**
     * Record the first-boarding origin (set once), the reach, earned distance and slide; reach, earned
     * and slide only ever move one way. Saved when anything changes.
     */
    public void setReverseSlideState(long originX, long reachX, long earned, long slide) {
        long o = reverseOriginX == Long.MAX_VALUE ? originX : reverseOriginX;
        long r = Math.min(reachX, reverseReachX);
        long e = Math.max(earned, reverseEarned);
        long sl = Math.max(slide, reverseSlide);
        if (o == reverseOriginX && r == reverseReachX && e == reverseEarned && sl == reverseSlide) return;
        reverseOriginX = o;
        reverseReachX = r;
        reverseEarned = e;
        reverseSlide = sl;
        setDirty();
    }

    /** Set whether {@code portal test} reseeds its room each time. */
    public void setPortalTestReseed(boolean reseed) {
        if (portalTestReseed == reseed) return;
        portalTestReseed = reseed;
        setDirty();
    }

    /** Record (or clear) {@code playerId}'s dismissal of the editor Welcome panel. */
    public void setHelpPanelDismissed(java.util.UUID playerId, boolean dismissed) {
        boolean changed = dismissed
                ? helpPanelDismissed.add(playerId)
                : helpPanelDismissed.remove(playerId);
        if (changed) setDirty();
    }

    /** Train Builder mode id, or null in an ordinary world. See {@code BuilderMode#fromId}. */
    public String builderMode() {
        return builderMode;
    }

    public void setBuilderMode(String modeId) {
        this.builderMode = modeId;
        setDirty();
    }

    /** Registered variant id the builder world was stamped from, or null outside a builder world. */
    public String builderVariant() {
        return builderVariant;
    }

    public void setBuilderVariant(String variantId) {
        this.builderVariant = variantId;
        setDirty();
    }

    /** What the current build saves as; null/empty for an unnamed draft. */
    public String builderName() {
        return builderName;
    }

    public void setBuilderName(String name) {
        this.builderName = name;
        setDirty();
    }

    /** Mirror setting for the current build. See {@code BuilderMirrorFlags} for why it lives here. */
    public BuilderMirrorFlags builderMirror() {
        return BuilderMirrorFlags.unpack(builderMirror);
    }

    public void setBuilderMirror(BuilderMirrorFlags flags) {
        this.builderMirror = flags == null ? 0 : flags.pack();
        setDirty();
    }

    /** What kind of template this build becomes on Save; null outside a builder world. */
    public String builderSubType() {
        return builderSubType;
    }

    /** Part kind for a parts build, or null/empty when this build isn't a part. */
    public String builderPartKind() {
        return builderPartKind;
    }

    /** Record what kind of carriage template this build is. Clears any track kind — see the twin below. */
    public void setBuilderSubType(String subTypeId, String partKindId) {
        this.builderSubType = subTypeId;
        this.builderPartKind = partKindId;
        if (subTypeId != null && !subTypeId.isEmpty()) {
            this.builderTrackKind = "";
        }
        setDirty();
    }

    /** Track kind for a track build, or null/empty when this build is part of a carriage. */
    public String builderTrackKind() {
        return builderTrackKind;
    }

    /**
     * Record which track kind is on the plot.
     *
     * <p>Clears the carriage sub type at the same time, because the two are alternatives and a build
     * that is both would be read as whichever the caller asked about first — the exact ambiguity
     * that would have Save write a tunnel into the carriage store.</p>
     */
    public void setBuilderTrackKind(String trackKindId) {
        this.builderTrackKind = trackKindId;
        if (trackKindId != null && !trackKindId.isEmpty()) {
            this.builderSubType = "";
            this.builderPartKind = "";
        }
        setDirty();
    }

    /** Carriages parked on the track, or {@code -1} when no stamp has recorded a count yet. */
    public int builderCarriages() {
        return builderCarriages;
    }

    /** Record what was just stamped. Callers pass the count they actually laid down, including 0. */
    public void setBuilderCarriages(int carriages) {
        this.builderCarriages = Math.max(0, carriages);
        setDirty();
    }

    /**
     * What this world does with the structures around the build, or null/empty when it has never
     * been told. See {@code BuilderStructureMode#orDefault}, which is what every reader goes through.
     */
    public String builderStructureMode() {
        return builderStructureMode;
    }

    public void setBuilderStructureMode(String modeId) {
        this.builderStructureMode = modeId;
        setDirty();
    }

    /**
     * When the structures re-read their template, or null/empty when never told. See
     * {@code BuilderStructureRefresh#orDefault}, which is what every reader goes through.
     */
    public String builderStructureRefresh() {
        return builderStructureRefresh;
    }

    public void setBuilderStructureRefresh(String refreshId) {
        this.builderStructureRefresh = refreshId;
        setDirty();
    }

    /** Stage the current build was started for, or null/empty when none was picked. */
    public String builderStage() {
        return builderStage;
    }

    public void setBuilderStage(String stageId) {
        this.builderStage = stageId;
        setDirty();
    }

    public int getTrainY() {
        return trainY;
    }

    public boolean startsWithTrain() {
        return startsWithTrain;
    }

    /** Whether any editor plot has ever been stamped here — false only on a world made since the flag existed and never edited. */
    public boolean editorPlotsStamped() {
        return editorPlotsStamped;
    }

    /** Where {@code name}'s portal-room plot was last stamped, or null when nothing records one. */
    public int[] portalPlotBox(String name) {
        int[] box = editorPortalPlotBoxes.get(name);
        return box == null ? null : box.clone();
    }

    /** Every recorded portal-room plot box, by name. A copy — write through the methods below. */
    public java.util.Map<String, int[]> portalPlotBoxes() {
        java.util.Map<String, int[]> out = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, int[]> e : editorPortalPlotBoxes.entrySet()) {
            out.put(e.getKey(), e.getValue().clone());
        }
        return out;
    }

    /** {@code name}'s plot now stands at this box. */
    public void recordPortalPlotBox(String name, int x, int y, int z, int sx, int sy, int sz) {
        if (name == null || name.isEmpty()) return;
        int[] box = {x, y, z, sx, sy, sz};
        int[] was = editorPortalPlotBoxes.put(name, box);
        if (was == null || !java.util.Arrays.equals(was, box)) setDirty();
    }

    /** {@code name}'s plot has been erased — or was never there. */
    public void forgetPortalPlotBox(String name) {
        if (name != null && editorPortalPlotBoxes.remove(name) != null) setDirty();
    }

    /** Where the Workbench build {@code stagedId} stands, or null when it has no plot. */
    public int[] workbenchPlotBox(String stagedId) {
        int[] box = editorWorkbenchPlotBoxes.get(stagedId);
        return box == null ? null : box.clone();
    }

    /**
     * Every Workbench plot box, by staged id, as a read-only view over the live record — for the
     * per-tick lookups (which plot holds a position, which boxes are taken). Never mutate the arrays;
     * a caller that changes the record while iterating takes the copy {@link #workbenchPlotBoxes()}.
     */
    public java.util.Map<String, int[]> workbenchPlotBoxesView() {
        return java.util.Collections.unmodifiableMap(editorWorkbenchPlotBoxes);
    }

    /** Every Workbench plot box, by staged id. A copy — write through the methods below. */
    public java.util.Map<String, int[]> workbenchPlotBoxes() {
        java.util.Map<String, int[]> out = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, int[]> e : editorWorkbenchPlotBoxes.entrySet()) {
            out.put(e.getKey(), e.getValue().clone());
        }
        return out;
    }

    /** The Workbench build {@code stagedId} stands at this box from now on. */
    public void recordWorkbenchPlotBox(String stagedId, int[] box) {
        if (stagedId == null || stagedId.isEmpty() || box == null || box.length != 6) return;
        int[] was = editorWorkbenchPlotBoxes.put(stagedId, box.clone());
        if (was == null || !java.util.Arrays.equals(was, box)) setDirty();
    }

    /** The Workbench build {@code stagedId} has left the Workbench. */
    public void forgetWorkbenchPlotBox(String stagedId) {
        if (stagedId != null && editorWorkbenchPlotBoxes.remove(stagedId) != null) setDirty();
    }

    /** The id of the category whose plots are stamped, or empty — see {@link #setEditorStampedCategory}. */
    public String editorStampedCategory() {
        return editorStampedCategory;
    }

    /** The contents size whose plots are stamped ({@code ""} = room) — see {@code ContentsResidentSize}. */
    public String editorContentsSize() {
        return editorContentsSize;
    }

    public void setEditorContentsSize(String key) {
        String next = key == null ? "" : key;
        if (next.equals(editorContentsSize)) return;
        editorContentsSize = next;
        setDirty();
    }

    /** Record which category's plots stand in the sky ({@code ""} for none). */
    public void setEditorStampedCategory(String id) {
        String next = id == null ? "" : id;
        if (next.equals(editorStampedCategory)) return;
        editorStampedCategory = next;
        setDirty();
    }

    /** Record that plots may now hold blocks; from here on every clear has to actually erase them. */
    public void markEditorPlotsStamped() {
        if (editorPlotsStamped) return;
        editorPlotsStamped = true;
        setDirty();
    }

    public CarriageDims dims() {
        return dims;
    }

    public long getGenerationSeed() {
        return generationSeed;
    }

    public StartingDimension startingDimension() {
        return startingDimension;
    }

    /**
     * This world's answer to the custom-content prompt. Read it through
     * {@code EditorContentIntegrity} rather than here — that class caches it so the Free Play
     * gate doesn't touch SavedData on hot paths.
     */
    public CustomContentChoice customContentChoice() {
        return customContentChoice;
    }

    /**
     * Does a saved {@code data} compound of this SavedData carry any of the world's permanent Free Play
     * flags? Read from disk when the world itself isn't open (crash recovery), so the keys and their
     * types stay here, next to {@link #save}. Two of the six are labels: set means non-empty.
     */
    public static boolean isFreePlayFlagged(CompoundTag data) {
        return data.getBoolean(TAG_PORTAL_RATE_TUNED)
            || data.getBoolean(TAG_KEEP_INVENTORY_USED)
            || data.getBoolean(TAG_CUSTOM_CONTENT_PLAYED)
            || !data.getString(TAG_SERVER_COMMAND_FREE_PLAY).isEmpty()
            || !data.getString(TAG_WORLD_SETTING_FREE_PLAY).isEmpty()
            || data.getBoolean(TAG_PLAYER_FREE_PLAY);
    }

    /** True once this world's portal rate has been retuned — see {@link #portalRateTuned}. */
    public boolean isPortalRateTuned() {
        return portalRateTuned;
    }

    /** Record the retuning. One-way: there is no path back to false. */
    public void markPortalRateTuned() {
        if (portalRateTuned) return;
        portalRateTuned = true;
        setDirty();
    }

    /** True once this world has run with {@code keepInventory} on — see {@link #keepInventoryUsed}. */
    public boolean isKeepInventoryUsed() {
        return keepInventoryUsed;
    }

    /** Record that the rule was seen on. One-way: there is no path back to false. */
    public void markKeepInventoryUsed() {
        if (keepInventoryUsed) return;
        keepInventoryUsed = true;
        setDirty();
    }

    /** True once this world has been played with custom content — see {@link #customContentPlayed}. */
    public boolean isCustomContentPlayed() {
        return customContentPlayed;
    }

    /** Record that custom content was in play. One-way: there is no path back to false. */
    public void markCustomContentPlayed() {
        if (customContentPlayed) return;
        customContentPlayed = true;
        setDirty();
    }

    /** The first server-side tainting command, or empty — see {@link #serverCommandFreePlay}. */
    public String serverCommandFreePlay() {
        return serverCommandFreePlay;
    }

    /** Record the first server-side tainting command. One-way: later calls keep the first label. */
    public void markServerCommandFreePlay(String label) {
        if (!serverCommandFreePlay.isEmpty() || label == null || label.isEmpty()) return;
        serverCommandFreePlay = label;
        setDirty();
    }

    /** The first easier world setting seen, or empty — see {@link #worldSettingFreePlay}. */
    public String worldSettingFreePlay() {
        return worldSettingFreePlay;
    }

    /** Record the first easier world setting seen. One-way: later calls keep the first label. */
    public void markWorldSettingFreePlay(String label) {
        if (!worldSettingFreePlay.isEmpty() || label == null || label.isEmpty()) return;
        worldSettingFreePlay = label;
        setDirty();
    }

    /** True once JourneyMap's entity radar was turned on here — see {@link #journeyMapRadarOn}. */
    public boolean isJourneyMapRadarOn() {
        return journeyMapRadarOn;
    }

    /** Record the yes. One-way: there is no path back to false. */
    public void markJourneyMapRadarOn() {
        if (journeyMapRadarOn) return;
        journeyMapRadarOn = true;
        setDirty();
    }

    /** True for a perks test world — see {@link #perksTest}. */
    public boolean isPerksTest() {
        return perksTest;
    }

    /** Make this world a perks test world. One-way. */
    public void markPerksTest() {
        if (perksTest) return;
        perksTest = true;
        setDirty();
    }

    /** True for a Server Test world: see {@link #serverTest}. */
    public boolean isServerTest() {
        return serverTest;
    }

    /** Make this world a Server Test world. One-way. */
    public void markServerTest() {
        if (serverTest) return;
        serverTest = true;
        setDirty();
    }

    /** True once a player put this world into Free Play — see {@link #playerFreePlay}. */
    public boolean isPlayerFreePlay() {
        return playerFreePlay;
    }

    /** Who first put this world into Free Play; empty when unknown. */
    public String playerFreePlayName() {
        return playerFreePlayName;
    }

    /** The cause's JSON; empty when unknown. */
    public String playerFreePlayCauseJson() {
        return playerFreePlayCauseJson;
    }

    /**
     * Record that a player put this world into Free Play. One-way, and the first answer is kept: a
     * later player going Free Play on an already Free Play world doesn't rename the cause.
     */
    public void markPlayerFreePlay(String name, String causeJson) {
        if (playerFreePlay) return;
        playerFreePlay = true;
        playerFreePlayName = name == null ? "" : name;
        playerFreePlayCauseJson = causeJson == null ? "" : causeJson;
        setDirty();
    }

    /** See {@link #fairPlayEvents}. */
    public int fairPlayEvents() {
        return fairPlayEvents;
    }

    /** See {@link #fairPlayEventCauseJson}. */
    public String fairPlayEventCauseJson() {
        return fairPlayEventCauseJson;
    }

    /** Count one more such event and keep its cause; returns the new count. */
    public int addFairPlayEvent(String causeJson) {
        fairPlayEvents++;
        fairPlayEventCauseJson = causeJson == null ? "" : causeJson;
        setDirty();
        return fairPlayEvents;
    }

    /** True once the saved players have been scanned for an earlier Free Play taint. */
    public boolean isFreePlayBackfillDone() {
        return freePlayBackfillDone;
    }

    /** Record that the one-time scan has run. */
    public void markFreePlayBackfillDone() {
        if (freePlayBackfillDone) return;
        freePlayBackfillDone = true;
        setDirty();
    }

    /** Record the player's answer. Called from {@code EditorContentIntegrity.setWorldChoice}. */
    public void setCustomContentChoice(CustomContentChoice choice) {
        if (choice == null || this.customContentChoice == choice) return;
        this.customContentChoice = choice;
        setDirty();
    }

    public void setStartingDimension(StartingDimension d) {
        if (d == null || this.startingDimension == d) return;
        this.startingDimension = d;
        setDirty();
    }

    /**
     * This world's admin difficulty travelled-offset in carriages; 0 = fully automatic.
     * Mirrored into the global server config on world load — read it through
     * {@code DungeonTrainConfig.getDifficultyTravelledOffset()} everywhere else.
     */
    public int getDifficultyTravelledOffset() {
        return difficultyTravelledOffset;
    }

    /** Store the world's difficulty travelled-offset (clamped to the config's range). */
    public void setDifficultyTravelledOffset(int value) {
        int clamped = clampDifficultyOffset(value);
        if (this.difficultyTravelledOffset == clamped) return;
        this.difficultyTravelledOffset = clamped;
        setDirty();
    }

    private static int clampDifficultyOffset(int value) {
        return Math.max(DungeonTrainConfig.MIN_DIFFICULTY_TRAVELLED_OFFSET,
                Math.min(DungeonTrainConfig.MAX_DIFFICULTY_TRAVELLED_OFFSET, value));
    }

    /** This world's PlayerMob 1-in-N override, or null when the world follows the global default. */
    public Integer getPlayerMobSpawnOneInOverride() {
        return playerMobSpawnOneInOverride;
    }

    /**
     * Effective 1-in-N PlayerMob spawn rate for this world: the per-world
     * override if one has been set in-game, otherwise the global default from
     * {@link DungeonTrainCommonConfig}. Read live by
     * {@link games.brennan.dungeontrain.train.PlayerMobGroupSpawner}.
     */
    public int getEffectivePlayerMobSpawnOneIn() {
        return playerMobSpawnOneInOverride != null
                ? playerMobSpawnOneInOverride
                : DungeonTrainCommonConfig.getDefaultPlayerMobSpawnOneIn();
    }

    /**
     * Set (non-null) or clear (null) this world's PlayerMob spawn-rate override.
     * A non-null value is clamped to the COMMON config's legal range.
     */
    public void setPlayerMobSpawnOneInOverride(Integer value) {
        Integer next = value == null ? null : Math.max(
                DungeonTrainCommonConfig.MIN_PLAYER_MOB_SPAWN_ONE_IN,
                Math.min(DungeonTrainCommonConfig.MAX_PLAYER_MOB_SPAWN_ONE_IN, value));
        if (Objects.equals(next, playerMobSpawnOneInOverride)) return;
        playerMobSpawnOneInOverride = next;
        setDirty();
    }

    /** This world's block-breaking override, or null when the world follows the global default. */
    public Boolean getBreakBlocksOnContactOverride() {
        return breakBlocksOnContactOverride;
    }

    /**
     * Whether a moving carriage breaks the world blocks it passes through in this world: the per-world
     * override if one has been set in-game, otherwise the global default from
     * {@link DungeonTrainCommonConfig}. Read live (once per sweep, never per cell) by
     * {@link games.brennan.dungeontrain.event.TrainTickEvents}.
     */
    public boolean getEffectiveBreakBlocksOnContact() {
        return breakBlocksOnContactOverride != null
                ? breakBlocksOnContactOverride
                : DungeonTrainCommonConfig.getDefaultBreakBlocksOnContact();
    }

    /** Set (non-null) or clear (null) this world's block-breaking override. */
    public void setBreakBlocksOnContactOverride(Boolean value) {
        if (Objects.equals(value, breakBlocksOnContactOverride)) return;
        breakBlocksOnContactOverride = value;
        setDirty();
    }

    /** This world's behind-spawn percent override, or null when the world follows the global default. */
    public Integer getPlayerMobBehindSpawnPercentOverride() {
        return playerMobBehindSpawnPercentOverride;
    }

    /**
     * Effective behind-spawn percent chance for this world: the per-world override if one has been
     * set in-game, otherwise the global default from {@link DungeonTrainCommonConfig}. Read live by
     * {@link games.brennan.dungeontrain.train.PlayerMobBehindSpawner}.
     */
    public int getEffectivePlayerMobBehindSpawnPercent() {
        return playerMobBehindSpawnPercentOverride != null
                ? playerMobBehindSpawnPercentOverride
                : DungeonTrainCommonConfig.getDefaultPlayerMobBehindSpawnPercent();
    }

    /**
     * Set (non-null) or clear (null) this world's behind-spawn percent override.
     * A non-null value is clamped to the COMMON config's legal percent range.
     */
    public void setPlayerMobBehindSpawnPercentOverride(Integer value) {
        Integer next = value == null ? null : Math.max(
                DungeonTrainCommonConfig.MIN_PLAYER_MOB_BEHIND_SPAWN_PERCENT,
                Math.min(DungeonTrainCommonConfig.MAX_PLAYER_MOB_BEHIND_SPAWN_PERCENT, value));
        if (Objects.equals(next, playerMobBehindSpawnPercentOverride)) return;
        playerMobBehindSpawnPercentOverride = next;
        setDirty();
    }

    /**
     * Build a complete {@link CarriageGenerationConfig} by pairing the
     * per-world seed stored here with the mode + groupSize read live from
     * {@link DungeonTrainConfig}. Called from {@code TrainAssembler} (once at
     * spawn) and {@code TrainWindowManager} (once per tick).
     */
    public CarriageGenerationConfig getGenerationConfig() {
        return new CarriageGenerationConfig(
                DungeonTrainConfig.getGenerationMode(),
                DungeonTrainConfig.getGroupSize(),
                generationSeed);
    }

    public void apply(int trainY, boolean startsWithTrain, CarriageDims dims) {
        this.trainY = clampY(trainY);
        this.startsWithTrain = startsWithTrain;
        this.dims = dims;
        setDirty();
    }

    /** Whether this world came from a {@code dungeontrain:} preset; {@code null} when never recorded. */
    @javax.annotation.Nullable
    public Boolean dungeonTrainPreset() {
        return dungeonTrainPreset;
    }

    /**
     * Record, once, at world creation, whether the world came from a {@code dungeontrain:} preset.
     * A world that already carries an answer keeps it.
     */
    public void recordDungeonTrainPreset(boolean fromDungeonTrainPreset) {
        if (dungeonTrainPreset != null) return;
        dungeonTrainPreset = fromDungeonTrainPreset;
        setDirty();
    }

    /**
     * True once the per-world join-info report (Dungeon Train version + train regeneration data +
     * installed-mods list) has been appended to a player-join Discord message for this world.
     * One-shot per world so the data — which never changes for a world's lifetime — posts only once.
     */
    public boolean joinReportPosted() {
        return joinReportPosted;
    }

    /** Mark the per-world join-info report as posted so it never fires again for this world. */
    public void markJoinReportPosted() {
        if (joinReportPosted) return;
        joinReportPosted = true;
        setDirty();
    }

    /**
     * True once a Free Play player has been in this world: from then on it draws from and contributes to
     * the Free Play shared-carriage pool for good, even after that player leaves (see SharedCarriageMode).
     */
    public boolean carriagePoolFreePlay() {
        return carriagePoolFreePlay;
    }

    /** Taint this world's shared-carriage pool for good. Never cleared. */
    public void markCarriagePoolFreePlay() {
        if (carriagePoolFreePlay) return;
        carriagePoolFreePlay = true;
        setDirty();
    }

    /**
     * Record that this world has placed the shared carriage with relay id {@code id}, so it is never
     * placed here again.
     *
     * @return true if this was a new id (a repeat is a no-op and leaves the save clean)
     */
    public boolean markCarriageUsed(int id) {
        if (!usedCarriageIds.add(id)) return false;
        setDirty();
        return true;
    }

    /** Whether {@code pairKey}'s room was rolled with the own-books library weighted up. */
    public boolean isOwnShelfPair(int pairKey) {
        return ownShelfPairs.contains(pairKey);
    }

    /** Remember that {@code pairKey}'s room was rolled with the own-books library weighted up. */
    public void markOwnShelfPair(int pairKey) {
        if (ownShelfPairs.add(pairKey)) setDirty();
    }

    /** Whose tribute room each pair drew ({@link #OWN_TRIBUTE_ROOM} or a relay id), by pair key. Read only. */
    public java.util.Map<Integer, Integer> tributeRoomPicks() {
        return java.util.Collections.unmodifiableMap(tributeRoomPicks);
    }

    /** Remember whose tribute room {@code pairKey} drew. The oldest are forgotten first: the train is long past them. */
    public void rememberTributeRoomPick(int pairKey, int id) {
        Integer before = tributeRoomPicks.put(pairKey, id);
        if (before != null && before == id) return;
        while (tributeRoomPicks.size() > MAX_TRIBUTE_ROOM_PICKS) {
            tributeRoomPicks.remove(tributeRoomPicks.keySet().iterator().next());
        }
        setDirty();
    }

    /** Whose own tribute room {@code pairKey} last stood (dashless uuid), or null when none was recorded. */
    @org.jetbrains.annotations.Nullable
    public String tributeRoomOwner(int pairKey) {
        return tributeRoomOwners.get(pairKey);
    }

    /** Remember whose own tribute room {@code pairKey} stands. The oldest are forgotten first: the train is long past them. */
    public void rememberTributeRoomOwner(int pairKey, String owner) {
        if (owner == null || owner.isEmpty() || owner.equals(tributeRoomOwners.put(pairKey, owner))) return;
        while (tributeRoomOwners.size() > MAX_TRIBUTE_ROOM_PICKS) {
            tributeRoomOwners.remove(tributeRoomOwners.keySet().iterator().next());
        }
        setDirty();
    }

    /** Pure: the owners map as saved, pair key to dashless uuid. */
    static net.minecraft.nbt.CompoundTag encodeTributeRoomOwners(java.util.Map<Integer, String> owners) {
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        owners.forEach((pairKey, owner) -> tag.putString(Integer.toString(pairKey), owner));
        return tag;
    }

    /** Pure: the reverse of {@link #encodeTributeRoomOwners}; entries that are not a pair key and an owner are skipped. */
    static java.util.Map<Integer, String> decodeTributeRoomOwners(net.minecraft.nbt.CompoundTag tag) {
        java.util.Map<Integer, String> owners = new java.util.LinkedHashMap<>();
        for (String name : tag.getAllKeys()) {
            String owner = tag.getString(name);
            if (owner.isEmpty()) continue;
            try {
                owners.put(Integer.parseInt(name), owner);
            } catch (NumberFormatException e) {
                // Not one of ours: a hand-edited or damaged entry is dropped, the rest still load.
            }
        }
        return owners;
    }

    /** {@code pairKey} draws its tribute room afresh next time. */
    public void forgetTributeRoomPick(int pairKey) {
        if (tributeRoomPicks.remove(pairKey) != null) setDirty();
    }

    /** {@code "<room>|<settings tag>"} of the turned copy {@code pairKey} stands, or null. */
    public String turnedCopyPair(int pairKey) {
        return turnedCopyPairs.get(pairKey);
    }

    /** Remember that {@code pairKey} stands a turned copy, as {@code "<room>|<settings tag>"}. */
    public void rememberTurnedCopyPair(int pairKey, String copy) {
        if (copy == null || copy.equals(turnedCopyPairs.get(pairKey))) return;
        turnedCopyPairs.remove(pairKey);
        turnedCopyPairs.put(pairKey, copy);
        while (turnedCopyPairs.size() > MAX_AUTHOR_ROOM_PICKS) {
            turnedCopyPairs.remove(turnedCopyPairs.keySet().iterator().next());
        }
        setDirty();
    }

    /** {@code pairKey} no longer stands a turned copy. */
    public void forgetTurnedCopyPair(int pairKey) {
        if (turnedCopyPairs.remove(pairKey) != null) setDirty();
    }

    /** The room {@code pairKey} rolled through a group's visit rules, or null. */
    public String visitRuledPick(int pairKey) {
        return visitRuledPicks.get(pairKey);
    }

    /** Remember the room {@code pairKey} rolled through a group's visit rules. */
    public void rememberVisitRuledPick(int pairKey, String room) {
        if (room == null || room.equals(visitRuledPicks.get(pairKey))) return;
        visitRuledPicks.remove(pairKey);
        visitRuledPicks.put(pairKey, room);
        while (visitRuledPicks.size() > MAX_AUTHOR_ROOM_PICKS) {
            visitRuledPicks.remove(visitRuledPicks.keySet().iterator().next());
        }
        setDirty();
    }

    /** {@code pairKey}'s remembered author-room pick as {@code "<room>|<share>"}, or null. */
    public String authorRoomPick(int pairKey) {
        return authorRoomPicks.get(pairKey);
    }

    /** Remember the author room {@code pairKey} landed on and whose books it holds. */
    public void rememberAuthorRoomPick(int pairKey, String pick) {
        if (pick == null || pick.equals(authorRoomPicks.get(pairKey))) return;
        authorRoomPicks.put(pairKey, pick);
        while (authorRoomPicks.size() > MAX_AUTHOR_ROOM_PICKS) {
            authorRoomPicks.remove(authorRoomPicks.keySet().iterator().next());
        }
        setDirty();
    }

    /** Relay ids this world has already placed, newest first and capped at {@code limit}. */
    public java.util.List<Integer> recentUsedCarriageIds(int limit) {
        return usedCarriageIds.recent(limit);
    }

    /**
     * This builder world's relay uploads. Handed out live rather than copied, because every caller
     * that reads it is about to change it — callers must {@link #markBuilderRelayBuildsDirty()} after
     * a write, which is the same contract {@code readyMirrorChunks} has.
     */
    public games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds builderRelayBuilds() {
        return builderRelayBuilds;
    }

    /** Persist a change made through {@link #builderRelayBuilds()}. */
    public void markBuilderRelayBuildsDirty() {
        setDirty();
    }

    /**
     * The debug-panel access grants cached for this world. Handed out live, like
     * {@link #builderRelayBuilds()} — callers that change it must
     * {@link #markDebugGrantsDirty()} afterwards.
     */
    public games.brennan.dungeontrain.debug.DebugAccessGrants debugGrants() {
        return debugGrants;
    }

    /** Persist a change made through {@link #debugGrants()}. */
    public void markDebugGrantsDirty() {
        setDirty();
    }

    /**
     * Forget every already-placed shared carriage, so the whole relay pool is eligible again. Called
     * when an operator resets the train with {@code /dt spawn}.
     *
     * @return how many ids were forgotten (a no-op on an empty list leaves the save clean)
     */
    public int clearUsedCarriageIds() {
        int cleared = usedCarriageIds.clear();
        if (cleared > 0) setDirty();
        return cleared;
    }

    private static int clampY(int y) {
        return Math.max(DungeonTrainConfig.MIN_TRAIN_Y, Math.min(DungeonTrainConfig.MAX_TRAIN_Y, y));
    }
}
