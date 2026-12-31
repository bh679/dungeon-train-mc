package games.brennan.dungeontrain.config;

import games.brennan.dungeontrain.narrative.ReadingLanguages;
import games.brennan.dungeonperks.perks.PerkEffectsView;
import games.brennan.dungeontrain.client.BookAuthorChatSyncClient;
import games.brennan.dungeontrain.client.moty.ModOfTheYear;
import games.brennan.dungeontrain.client.PetProtectionSyncClient;
import games.brennan.dungeontrain.client.TrainCrawlSyncClient;
import games.brennan.dungeontrain.client.dhperf.DhPerformanceMode;
import games.brennan.dungeontrain.client.FramerateThrottle;
import games.brennan.dungeontrain.ship.sable.TrainCrawlMode;
import net.minecraft.world.Difficulty;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.apache.commons.lang3.tuple.Pair;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Client-scoped Forge config for purely cosmetic per-player display
 * preferences. Persists at {@code <minecraft>/config/dungeontrain-client.toml}
 * and is registered alongside {@link DungeonTrainConfig} from
 * {@link games.brennan.dungeontrain.DungeonTrain}.
 *
 * <p>Held separately from {@code DungeonTrainConfig} because that config is
 * {@code ModConfig.Type.SERVER} (per-world, server-loaded) — display scale is
 * a client-only visual choice that should follow the player across worlds.</p>
 *
 * <p>Three independent stored values:
 *   <ul>
 *     <li>{@code allScale} — master multiplier applied on top of every other
 *         display channel. Lets the player nudge everything together without
 *         touching the per-channel sliders.</li>
 *     <li>{@code worldspaceChannel} — base scale for world-space (3D) UI:
 *         X menu, editor menus, and debug labels.</li>
 *     <li>{@code hudChannel} — base scale for 2D HUD overlays (top-left
 *         version line, top-centre editor status bar).</li>
 *   </ul>
 *   Renderers consume the *effective* scales {@link #getWorldspaceScale()}
 *   and {@link #getHudScale()} which already fold {@code allScale} in.
 *   The Options menu reads/writes the raw stored values via the
 *   {@code Channel}/{@code AllScale} accessors so its three sliders behave
 *   independently — adjusting HUD does not move the All slider.</p>
 */
public final class ClientDisplayConfig {

    public static final double MIN_SCALE = 0.2;
    public static final double MAX_SCALE = 2.0;
    /** Master multiplier default — {@code 1.0} means "leave per-channel values untouched". */
    public static final double DEFAULT_ALL_SCALE = 1.0;
    /** Worldspace channel default — {@code 0.7} ships a slightly compact in-world UI; the slider lets players tune from there. */
    public static final double DEFAULT_WORLDSPACE_CHANNEL = 0.7;
    /** HUD channel default — {@code 0.4} ships a compact HUD; the slider lets players bump up if 0.4 reads too tight at their GUI scale. */
    public static final double DEFAULT_HUD_CHANNEL = 0.4;
    /** Step applied per click of the menu's {@code [-]} / {@code [+]} buttons. */
    public static final double STEP = 0.10;

    // ----- Editor world-space menu render distance -----

    /**
     * Default cap on how far the editor's world-space menus draw, in blocks.
     *
     * <p>A hundred and twenty-eight is generous on purpose — half the range, and past the point
     * where a panel is readable anyway — so the setting ships as a backstop against the far end of
     * a big build area rather than as something you immediately have to loosen. Auto's own
     * in-template rule is far tighter (see {@link #AUTO_TEMPLATE_DISTANCE_BLOCKS}); the smaller of
     * the two applies.</p>
     */
    public static final int DEFAULT_MENU_RENDER_DISTANCE = 128;
    /** Floor for the setting — below this the panel for the plot you are standing in starts to vanish. */
    public static final int MIN_MENU_RENDER_DISTANCE = 5;
    /** Ceiling — past a couple of hundred blocks the panels are unreadable anyway, so this is "no limit". */
    public static final int MAX_MENU_RENDER_DISTANCE = 256;
    /** Blocks per click of the Menu Distance row's {@code −} / {@code +} cells. */
    public static final int MENU_RENDER_DISTANCE_STEP = 8;

    /**
     * Whether a portal room's editor plot is lit by the room's own Sky setting, by default.
     *
     * <p>On, because a room authored under light it will not ship with is a room authored wrong —
     * the whole point of the Sky setting is what the room looks like, and until now the only way to
     * see that was to walk a test session. The switch exists for the times an author wants the
     * unlit box back to see where their own light sources actually reach.</p>
     */
    public static final boolean DEFAULT_EDITOR_PLOT_LIGHTING = true;

    /** BetterNether's creative tabs are shown, and searchable, unless turned off. See {@link #isBetterNetherTabs()}. */
    public static final boolean DEFAULT_BETTER_NETHER_TABS = true;

    /** The other bundled mods' creative tabs are hidden unless asked for. See {@link #isCreativeModBlockTabs()}. */
    public static final boolean DEFAULT_CREATIVE_MOD_BLOCK_TABS = false;

    /** Those tabs' contents are left out of creative search unless asked for. See {@link #isCreativeModBlocksInSearch()}. */
    public static final boolean DEFAULT_CREATIVE_MOD_BLOCKS_IN_SEARCH = false;

    /** Just Enough Items stays hidden unless the player turns it on. See {@link #isJeiEnabled()}. */
    public static final boolean DEFAULT_JEI_ENABLED = false;

    /**
     * Whether the debug screen reports a surface Y inside a dimensional carriage.
     *
     * <p>On, because the illusion is the feature: a dimensional carriage is stamped in the real
     * carriage's own chunk columns, so F3 already agrees about X and Z and then prints the depth of
     * the sealed lane it was stamped into and gives the whole thing away. The switch exists for
     * whoever is debugging a portal room rather than riding one — F3 is a debug tool, and there has
     * to be a way to get the true numbers back.</p>
     */
    public static final boolean DEFAULT_PORTAL_ROOM_SURFACE_COORDINATES = true;

    /**
     * Default for {@link #isPortalTwinSealCulling()}.
     *
     * <p>On, for the same reason as the setting above it: the illusion is the feature. A dimensional
     * carriage is supposed to read as a carriage, and a bedrock ceiling overhead — or, where the
     * upside-down band has cleared that row, the train itself sailing past over your head — says
     * plainly that it is not. The switch exists because this one culls geometry, and a renderer
     * Dungeon Train has not met has to be able to opt out.</p>
     */
    public static final boolean DEFAULT_PORTAL_TWIN_SEAL_CULLING = true;

    /**
     * The tighter distance {@code AUTO} applies while the player stands in a template, in blocks.
     *
     * <p>Lives here beside its sibling so the config comment can name it and the two numbers are
     * read together; the rule that uses it is
     * {@code EditorMenusModeState.withinRange}.</p>
     */
    public static final int AUTO_TEMPLATE_DISTANCE_BLOCKS = 15;

    // ----- Where each editor menu draws (see EditorMenuSpace) -----

    /**
     * Shipped default for the X command menu: a GUI panel with a free cursor.
     *
     * <p>X and V act on the whole plot, so there is no particular block for a panel to sit beside
     * and the precision of a cursor is the thing worth having.</p>
     */
    public static final EditorMenuSpace DEFAULT_COMMAND_MENU_SPACE = EditorMenuSpace.SCREENSPACE;

    /** Shipped default for the V template-blocks menu. See {@link #DEFAULT_COMMAND_MENU_SPACE}. */
    public static final EditorMenuSpace DEFAULT_TEMPLATE_BLOCKS_MENU_SPACE = EditorMenuSpace.SCREENSPACE;

    /**
     * Shipped default for the C container-contents menu: anchored in the world.
     *
     * <p>C and Z edit one block cell and carry its position, so the world-space panel appears
     * beside the very container or variant being edited. Which cell you are looking at is real
     * information, and a screen-space panel — centred, identical wherever you stand — throws it
     * away. Authors opening C on one chest of several in a carriage rely on it, so these two keep
     * the head-aim by default and opt in to the cursor.</p>
     */
    public static final EditorMenuSpace DEFAULT_CONTAINER_CONTENTS_MENU_SPACE = EditorMenuSpace.WORLDSPACE;

    /** Shipped default for the Z block-variant menu. See {@link #DEFAULT_CONTAINER_CONTENTS_MENU_SPACE}. */
    public static final EditorMenuSpace DEFAULT_BLOCK_VARIANT_MENU_SPACE = EditorMenuSpace.WORLDSPACE;

    /** Silent. A real setting, not a "not configured" sentinel — see {@link #getTrainEngineVolume()}. */
    public static final double MIN_TRAIN_ENGINE_VOLUME = 0.0;
    /** The engine at the volume the distance curve computes, unscaled. */
    public static final double MAX_TRAIN_ENGINE_VOLUME = 1.0;
    /** Ships unscaled — the curve in {@code TrainEngineSound} is the intended mix. */
    public static final double DEFAULT_TRAIN_ENGINE_VOLUME = 1.0;

    /**
     * Default approach margin, in blocks, for hiding Distant Horizons around the upside-down band —
     * see {@link #UPSIDE_DOWN_DISTANT_HORIZONS_MARGIN}. 1024 covers a DH horizon of 64 chunks, which is
     * already past what most machines run.
     */
    public static final int DEFAULT_DISTANT_HORIZONS_HIDE_MARGIN = 1024;

    /** No margin: DH stops drawing exactly at the flipped zone's edge. */
    public static final int MIN_DISTANT_HORIZONS_HIDE_MARGIN = 0;

    /** Ceiling for the margin — 16k blocks is wider than any DH render distance. */
    public static final int MAX_DISTANT_HORIZONS_HIDE_MARGIN = 16384;

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.DoubleValue ALL_SCALE;
    public static final ModConfigSpec.DoubleValue WORLDSPACE_CHANNEL;
    public static final ModConfigSpec.DoubleValue HUD_CHANNEL;
    public static final ModConfigSpec.BooleanValue DEVELOPER_POPUP_SHOWN_BEFORE;
    public static final ModConfigSpec.BooleanValue DEVELOPER_POPUP_OPTED_OUT;
    public static final ModConfigSpec.BooleanValue FREE_PLAY_CONFIRM_OPTED_OUT;
    /** "Don't ask me this again" on {@code client/menu/TributeLeaveConfirmScreen}. */
    public static final ModConfigSpec.BooleanValue TRIBUTE_LEAVE_CONFIRM_OPTED_OUT;
    /** "Don't ask again" on {@code client/dungeonchest/TributeStashScreen}. */
    public static final ModConfigSpec.BooleanValue STASH_SCREEN_OPTED_OUT;
    public static final ModConfigSpec.BooleanValue OWN_BOOK_BOOST_CONFIRM_OPTED_OUT;
    public static final ModConfigSpec.BooleanValue DEV_CONSENT_GRANTED;
    public static final ModConfigSpec.DoubleValue DEV_CONSENT_GRANT_SESSION;
    public static final ModConfigSpec.DoubleValue DEV_CONSENT_LAST_MSG_TO_DEV;
    public static final ModConfigSpec.BooleanValue RIDE_SNAPSHOTS_ENABLED;
    public static final ModConfigSpec.IntValue RIDE_SNAPSHOT_INTERVAL_SECONDS;
    public static final ModConfigSpec.IntValue RIDE_SNAPSHOT_MAX_STORED;
    public static final ModConfigSpec.BooleanValue RIDE_SNAPSHOT_CHAT_LOG;
    public static final ModConfigSpec.IntValue RIDE_SNAPSHOT_MIN_FPS;
    public static final ModConfigSpec.IntValue RIDE_SNAPSHOT_MIN_TPS;
    public static final ModConfigSpec.BooleanValue RIDE_SNAPSHOT_DISK_OFFLOAD;
    public static final ModConfigSpec.IntValue RIDE_SNAPSHOT_FLUSH_MIN_FPS;
    public static final ModConfigSpec.IntValue RIDE_SNAPSHOT_FLUSH_MIN_TPS;
    public static final ModConfigSpec.IntValue RIDE_SNAPSHOT_MAX_ON_DISK;
    public static final ModConfigSpec.IntValue RIDE_SNAPSHOT_MAX_RESOLUTION;
    /**
     * Whether Distant Horizons stops drawing while the camera is in (or approaching) the upside-down
     * band. DH renders its own LODs and never sees DT's block-model flip, so its horizon shows the band
     * the right way up while the loaded terrain in front of the player hangs inverted — two contradictory
     * views of the same world. On by default; set false to see DH's own rendering in-band again.
     */
    public static final ModConfigSpec.BooleanValue UPSIDE_DOWN_HIDE_DISTANT_HORIZONS;

    /**
     * How many blocks before the flipped zone DH stops drawing. The band enters DH's draw distance long
     * before the camera does, so without a margin you would watch an upright DH copy of the band on the
     * way in. Raise it if your DH render distance is very large.
     */
    public static final ModConfigSpec.IntValue UPSIDE_DOWN_DISTANT_HORIZONS_MARGIN;

    /**
     * Whether Distant Horizons stops drawing while the camera is inside a dimensional carriage. A
     * portal room is stamped in twin space — the sealed basement under the world's bedrock, or the
     * attic over the upside-down band's lid — at the real coordinates of the carriage it stands in
     * for, and DH draws its own LODs of the overworld around exactly those coordinates. So the room's
     * own sky comes with the surface world's horizon behind it, which is the one thing a room that is
     * supposed to be somewhere else must not show. On by default; set false to let DH draw in a room.
     */
    public static final ModConfigSpec.BooleanValue PORTAL_ROOM_HIDE_DISTANT_HORIZONS;

    /**
     * Whether Distant Horizons stops drawing while the camera is in (or approaching) each void band — the
     * chuncks, the spheres and the stacks. DT carves those out of normal overworld chunks, and DH's horizon
     * does not match the void around the train. On by default; set any false to let DH draw there anyway.
     */
    public static final ModConfigSpec.BooleanValue CHUNCKS_HIDE_DISTANT_HORIZONS;
    public static final ModConfigSpec.BooleanValue SPHERES_HIDE_DISTANT_HORIZONS;
    public static final ModConfigSpec.BooleanValue STACKS_HIDE_DISTANT_HORIZONS;
    /**
     * Whether Distant Horizons leaves the sunk zone's attic (dimensional carriages over the invisible
     * barrier lid) out of its LODs. DH keeps drawing everything else there. See
     * {@code compat.DistantHorizonsSunkAttic}.
     */
    public static final ModConfigSpec.BooleanValue SUNK_ATTIC_HIDE_DISTANT_HORIZONS;

    /** How many blocks either side of a void band DH stays hidden — the approach, and past its far edge. */
    public static final ModConfigSpec.IntValue VOID_BANDS_DISTANT_HORIZONS_MARGIN;
    /**
     * How Dungeon Train treats Distant Horizons when the game runs slow: AUTO lowers it by hardware
     * guess and measured frame rate and tick rate, ON never touches it, OFF keeps it from drawing or
     * building. See {@code client.dhperf.DhPerformanceController}.
     */
    public static final ModConfigSpec.EnumValue<DhPerformanceMode> DISTANT_HORIZONS_PERFORMANCE;
    /** Where AUTO settled on this machine, written by the game ({@code DhPerformanceController}). */
    public static final ModConfigSpec.ConfigValue<String> DISTANT_HORIZONS_PERFORMANCE_STATE;

    public static final ModConfigSpec.BooleanValue FRAMERATE_THROTTLE_ENABLED;
    public static final ModConfigSpec.IntValue FRAMERATE_THROTTLE_FPS;
    /** Open the pause menu when AFK is detected. See {@link #isAfkPauseEnabled()}. */
    public static final ModConfigSpec.BooleanValue AFK_PAUSE_ENABLED;
    public static final ModConfigSpec.DoubleValue TRAIN_ENGINE_VOLUME;
    /** How loud the train wind plays. See {@link #getWindVolume()}. */
    public static final ModConfigSpec.DoubleValue WIND_VOLUME;
    /** How strongly the wind's on-screen effects draw, 0 (off) to 6. See {@link #getWindScreenEffects()}. */
    public static final ModConfigSpec.IntValue WIND_SCREEN_EFFECTS;
    public static final ModConfigSpec.BooleanValue DELETE_WORLD_ON_REBOARD;
    /** Tiles per row in the Train Builder's Open screen grid. See {@link #getBuilderTilesPerRow()}. */
    public static final ModConfigSpec.IntValue BUILDER_TILES_PER_ROW;
    /** Cap on how far the editor's world-space menus draw. See {@link #getMenuRenderDistance()}. */
    public static final ModConfigSpec.IntValue MENU_RENDER_DISTANCE;
    /** Whether a portal room's Sky lights its editor plot. See {@link #isEditorPlotLighting()}. */
    public static final ModConfigSpec.BooleanValue EDITOR_PLOT_LIGHTING;
    /** Whether F3 disguises X, Y and Z in a dimensional carriage. See {@link #isPortalRoomSurfaceCoordinates()}. */
    public static final ModConfigSpec.BooleanValue PORTAL_ROOM_SURFACE_COORDINATES;
    /** Whether the world beyond a twin's seal is culled. See {@link #isPortalTwinSealCulling()}. */
    public static final ModConfigSpec.BooleanValue PORTAL_TWIN_SEAL_CULLING;
    public static final ModConfigSpec.BooleanValue SKYBOX_PUNCH_ENABLED;
    /** Whether Skybox Blocks exist for this client at all. See {@link #areSkyboxBlocksOn()}. */
    public static final ModConfigSpec.BooleanValue SKYBOX_BLOCKS_ON;
    public static final ModConfigSpec.BooleanValue PORTAL_CROSSING_FADE;
    /** Whether the corridor lift is also drawn as a screen-space pass under shader packs. See {@link #isShaderCrossingLiftEnabled()}. */
    public static final ModConfigSpec.BooleanValue SHADER_CROSSING_LIFT;
    /** Whether shader-world changes render both worlds and blend, or cut. See {@link #isShaderCrossfadeEnabled()}. */
    public static final ModConfigSpec.BooleanValue SHADER_CROSSFADE;
    public static final ModConfigSpec.BooleanValue SCRIBBLE_COLOR_PICKER_VISIBLE;
    /** Whether Scribble's save-to-file / load-from-file buttons stay on the book screen. See {@link #isScribbleFileButtonsVisible()}. */
    public static final ModConfigSpec.BooleanValue SCRIBBLE_FILE_BUTTONS_VISIBLE;
    /** Whether Scribble's insert-page button stays on the book screen. See {@link #isScribbleInsertPageButtonVisible()}. */
    public static final ModConfigSpec.BooleanValue SCRIBBLE_INSERT_PAGE_BUTTON_VISIBLE;
    /** Whether BetterX's title-screen popups and version check are skipped. See {@link #isBetterXStartupScreensSuppressed()}. */
    public static final ModConfigSpec.BooleanValue BETTERX_SUPPRESS_STARTUP_SCREENS;
    public static final ModConfigSpec.BooleanValue CINEMATIC_HOTKEY_ENABLED;
    public static final ModConfigSpec.BooleanValue DEATH_RECORDING_ENABLED;
    public static final ModConfigSpec.BooleanValue CREATIVE_SHIFT_CLICK_TO_HOTBAR;
    /** Whether the biome mods' creative tabs are drawn. See {@link #isCreativeModBlockTabs()}. */
    public static final ModConfigSpec.BooleanValue CREATIVE_MOD_BLOCK_TABS;
    /** Whether those tabs' contents are searchable. See {@link #isCreativeModBlocksInSearch()}. */
    public static final ModConfigSpec.BooleanValue CREATIVE_MOD_BLOCKS_IN_SEARCH;
    /** Whether BetterNether's creative tabs are drawn and searchable. See {@link #isBetterNetherTabs()}. */
    public static final ModConfigSpec.BooleanValue BETTER_NETHER_TABS;
    /** Whether Just Enough Items is shown. See {@link #isJeiEnabled()}. */
    public static final ModConfigSpec.BooleanValue JEI_ENABLED;
    /**
     * Relay pool ids of community (player-written) books this player has read, stored as decimal strings.
     * GLOBAL client-side read history — persists across worlds and servers (unlike the retired per-world
     * server set), so "read once = read everywhere" survives even when the relay can't personalise the
     * pool (older relay, no network consent, or offline). See {@link games.brennan.dungeontrain.event.SharedBookReadMirror}.
     */
    public static final ModConfigSpec.ConfigValue<List<? extends String>> SHARED_BOOKS_READ;
    /** Extra reading languages for community books, as {@code "<locale>:<weight>"} — see {@link ReadingLanguages}. */
    public static final ModConfigSpec.ConfigValue<List<? extends String>> SHARED_BOOKS_LANGUAGES;
    /** Weight of the game language among the reading languages. */
    public static final ModConfigSpec.IntValue SHARED_BOOKS_GAME_LANGUAGE_WEIGHT;
    /** The player's most recent NPS ("recommend") answer (0-10), or -1 if never answered. */
    public static final ModConfigSpec.IntValue DEATH_SCREEN_LAST_NPS;
    /** Sticky: the player has given an NPS answer of 8-10 at least once (see {@code client.moty.ModOfTheYear}). */
    public static final ModConfigSpec.BooleanValue NPS_RECOMMENDED_HIGH;
    /** The player has nominated (or said they already nominated) the DT modpack for Modpack of the Year. */
    public static final ModConfigSpec.BooleanValue MOTY_NOMINATED;
    /** The player has voted (or said they already voted) for the DT modpack in Modpack of the Year. */
    public static final ModConfigSpec.BooleanValue MOTY_VOTED;
    /** The player has nominated (or said they already nominated) the DT mod for Mod of the Year. */
    public static final ModConfigSpec.BooleanValue MOTY_MOD_NOMINATED;
    /** The player has voted (or said they already voted) for the DT mod in Mod of the Year. */
    public static final ModConfigSpec.BooleanValue MOTY_MOD_VOTED;
    /**
     * Ids of the death-screen forms (survey question ids, plus the mod-recommendation sentinel)
     * this player has submitted at least once. Drives the "Don't ask me this again" checkbox,
     * which only appears from the SECOND time a form is put in front of someone who answered it.
     */
    public static final ModConfigSpec.ConfigValue<List<? extends String>> DEATH_FORM_ANSWERED_IDS;
    /**
     * Ids of the death-screen forms the player has muted with that checkbox. Muted forms are left
     * out of the death screen's page deck; the on-demand paths ({@code /feedback}, {@code /bug})
     * ignore this list entirely, since those are asked for rather than offered.
     */
    public static final ModConfigSpec.ConfigValue<List<? extends String>> DEATH_FORM_MUTED_IDS;
    /**
     * Which tier of other-players' content this client accepts — see {@link ContentMode}. Client-scope
     * so it follows the player across worlds and servers, like the dev-consent and shared-book-read
     * state above; the server learns it per-player via {@code ContentModeSyncPacket}.
     */
    public static final ModConfigSpec.EnumValue<ContentMode> CONTENT_MODE;
    public static final ModConfigSpec.BooleanValue DEV_CHAT_ENABLED;
    public static final ModConfigSpec.BooleanValue PUBLIC_POSTS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> SOCIALS_OFF;
    /**
     * The config deviation the player last chose to keep, as a stable signature (see
     * {@code ConfigDeviationPromptHandler}). Empty when they have never dismissed the launch
     * prompt. Signature rather than a plain opt-out flag so a NEW change is still surfaced —
     * dismissing once doesn't silently sign the player up to every future edit.
     */
    public static final ModConfigSpec.ConfigValue<String> CONFIG_DEVIATION_ACKNOWLEDGED;
    /**
     * Whether the player has dismissed the DPI-bypass warning for good (see
     * {@code DpiBypassPromptHandler}). A plain opt-out rather than a signature: unlike a config
     * deviation there is nothing here that can change into a NEW thing worth re-asking about — the
     * tool is either running or it isn't, and someone who knows why it's running has heard enough.
     */
    public static final ModConfigSpec.BooleanValue DPI_BYPASS_WARNING_OPTED_OUT;
    public static final ModConfigSpec.BooleanValue BOOK_AUTHOR_BURN_CHAT;
    /** Supporter perk: a Copy button on the book-reading screen. See {@link #isBookCopyButtonEnabled()}. */
    public static final ModConfigSpec.BooleanValue BOOK_COPY_BUTTON;
    /** Your own pets can't be hurt by you — see {@code OwnPetProtectionEvents}. */
    public static final ModConfigSpec.BooleanValue PROTECT_OWN_PETS;
    /** Low blocks on the train may drop this player into a crawl. See {@code SubLevelPoseFit}. */
    public static final ModConfigSpec.BooleanValue TRAIN_CRAWL;
    public static final ModConfigSpec.BooleanValue TRAIN_CRAWL_FIXED;
    /** Whether other players may meet this player's tribute rooms, and what the relay was last told ({@code TributeRoomShareClient}). */
    public static final ModConfigSpec.BooleanValue TRIBUTE_ROOM_SHARED;
    public static final ModConfigSpec.BooleanValue TRIBUTE_ROOM_SHARE_TOLD;
    /** The same, per account ({@code TributeRoomShareTold}); the flag above is read only until this has an entry. */
    public static final ModConfigSpec.ConfigValue<List<? extends String>> TRIBUTE_ROOM_SHARE_TOLD_BY;
    /** Sable: Ragdolls' own "Ragdoll" key. Off (unassigned) by default — see {@code client.RagdollKeybindDefault}. */
    public static final ModConfigSpec.BooleanValue RAGDOLL_KEY;
    /** The wait on the red buttons that end a run or lose items. See {@link #isConfirmCountdowns()}. */
    public static final ModConfigSpec.BooleanValue CONFIRM_COUNTDOWNS;
    /** Chat line when a new Dungeon Train release lands mid-session — see {@code LiveUpdateNotice}. */
    public static final ModConfigSpec.BooleanValue UPDATE_NOTICE_CHAT;
    public static final ModConfigSpec.EnumValue<LoadingChangelogMode> LOADING_CHANGELOG;
    /** Set once an old saved OFF has become DEFAULT, so an OFF chosen later stays: {@link #moveLoadingChangelogToDefault}. */
    public static final ModConfigSpec.BooleanValue LOADING_CHANGELOG_MOVED;
    /** How fast the loading screen's stories and updates play, in percent. See {@link #getLoadingTextSpeedPercent()}. */
    public static final ModConfigSpec.IntValue LOADING_TEXT_SPEED;
    public static final ModConfigSpec.BooleanValue EVENT_REMINDERS;
    /** Once-a-session boot card + chat line when the game has too little memory — see {@code LowMemoryNotice}. */
    public static final ModConfigSpec.BooleanValue LOW_MEMORY_NOTICE_CHAT;
    /** Which low-storage warnings show on screen — see {@code LowDiskSpaceWarning}. */
    public static final ModConfigSpec.EnumValue<LowDiskWarningMode> LOW_DISK_WARNING;
    /**
     * LEGACY: the Java runtime the player said "don't show again" to on DT's own Java security
     * warning, before it moved to the bundled MC Java Safety Check mod. Kept only so
     * {@code compat/MCJavaSafetyCheckBridge} can hand the value over and clear it. Empty = nothing to hand over.
     */
    public static final ModConfigSpec.ConfigValue<String> JAVA_RCE_WARNING_DISMISSED_FOR;
    /** Show "Playing Dungeon Train" and where you are on your Discord profile — see {@code client.discord.DiscordRichPresence}. On by default. */
    public static final ModConfigSpec.BooleanValue DISCORD_RICH_PRESENCE;
    /** The top-left developer read-out on dev builds — see {@code VersionHudOverlay}. */
    public static final ModConfigSpec.BooleanValue DEV_HUD;
    /** Only Dungeon Train's tabs show on the advancements screen — see {@link #isHideOtherAdvancementTabs()}. */
    public static final ModConfigSpec.BooleanValue HIDE_OTHER_ADVANCEMENT_TABS;
    /** Only advancements in Dungeon Train's tabs pop a card — see {@link #isHideOtherAdvancementCards()}. */
    public static final ModConfigSpec.BooleanValue HIDE_OTHER_ADVANCEMENT_CARDS;
    /** Which layout the 3D Engine Star draws in, by id — see {@link #getStarLayout()}. */
    public static final ModConfigSpec.ConfigValue<String> STAR_LAYOUT;
    /** The Engine Star layouts a player can pick (client/enginestar/EngineStarLayoutChoice ids); the first is the default. */
    public static final List<String> STAR_LAYOUT_IDS = List.of("bands", "petals", "even", "dome", "steps", "wave");
    /** Draw the perk sky's edge as one still line instead of moving sparks — see {@link #isSolidSkyEdge()}. */
    public static final ModConfigSpec.BooleanValue SOLID_SKY_EDGE;
    /** Does the Archive Bot's Reverse One Point menu show the constellation? See {@link #isArchiveReverseStars()}. */
    public static final ModConfigSpec.BooleanValue ARCHIVE_REVERSE_STARS;
    /** The perk view the server last named, or one picked since — see {@link #getPerkView()}. */
    public static final ModConfigSpec.ConfigValue<String> PERK_VIEW;
    /** Was {@link #PERK_VIEW} picked with no world open, and not told to a server yet? */
    public static final ModConfigSpec.BooleanValue PERK_VIEW_WAITING;
    /** Let the perk sky's edge creep in 20 steps a second instead of every frame — see {@link #isFasterSky()}. */
    public static final ModConfigSpec.BooleanValue FASTER_SKY;
    /** May the sky offer {@link #FASTER_SKY} when it slows the game ({@code client/perf/SkyLagPrompt})? */
    public static final ModConfigSpec.BooleanValue FASTER_SKY_OFFER;
    /** How perks show among the effects, by {@link PerkEffectsView} id — see {@link #getPerkEffects()}. */
    public static final ModConfigSpec.ConfigValue<String> PERK_EFFECTS;
    /** The player's editor Settings choices, as {@code EditorPrefs} text — see {@link #getEditorSettings()}. */
    public static final ModConfigSpec.ConfigValue<String> EDITOR_SETTINGS;
    /** The old on/off for one effect per perk, read only so a player who turned it on keeps it. */
    public static final ModConfigSpec.BooleanValue PERK_EFFECTS_EACH;
    /** One Perks effect unless the player picks one per perk. */
    public static final boolean DEFAULT_PERK_EFFECTS_EACH = false;

    /**
     * Where each of the editor's three author-facing menus draws — see {@link EditorMenuSpace}.
     *
     * <p>Three values rather than one global switch because the menus are used differently: the
     * X command menu is read and clicked through, while V's Swap and C's steppers are often
     * driven with a block in hand. Client-scope, so an author's choice follows them across
     * worlds and servers — the server has no interest in where a panel draws.</p>
     */
    public static final ModConfigSpec.EnumValue<EditorMenuSpace> COMMAND_MENU_SPACE;
    /** Where the V (template blocks) menu draws. See {@link #COMMAND_MENU_SPACE}. */
    public static final ModConfigSpec.EnumValue<EditorMenuSpace> TEMPLATE_BLOCKS_MENU_SPACE;
    /** Where the C (container contents) menu draws. See {@link #COMMAND_MENU_SPACE}. */
    public static final ModConfigSpec.EnumValue<EditorMenuSpace> CONTAINER_CONTENTS_MENU_SPACE;
    /** What the C menu's % cell shows on each loot row: its tier's chance, the whole container's, or a dot. */
    public static final ModConfigSpec.EnumValue<LootPercentMode> LOOT_PERCENT_MODE;
    /** Where the Z (block variant) menu draws. See {@link #COMMAND_MENU_SPACE}. */
    public static final ModConfigSpec.EnumValue<EditorMenuSpace> BLOCK_VARIANT_MENU_SPACE;

    /** Shipped look of the inventory-style editor X menu. Light is what it was designed in. */
    public static final EditorScreenTheme DEFAULT_EDITOR_SCREEN_THEME = EditorScreenTheme.LIGHT;
    /** Ordinary water, until the author asks for more. */
    public static final PlaceholderCollision DEFAULT_WATER_BLOCK_COLLISION = PlaceholderCollision.AIR;
    /** How the inventory-style editor X menu is painted. See {@link #DEFAULT_EDITOR_SCREEN_THEME}. */
    public static final ModConfigSpec.EnumValue<EditorScreenTheme> EDITOR_SCREEN_THEME;
    /** How solid the block-variant editor's empty-cell markers are. See {@link #getPlaceholderCollision()}. */
    public static final ModConfigSpec.EnumValue<PlaceholderCollision> PLACEHOLDER_COLLISION;
    /** How solid liquids are in the train editor. See {@link #getWaterBlockCollision()}. */
    public static final ModConfigSpec.EnumValue<PlaceholderCollision> WATER_BLOCK_COLLISION;

    /**
     * Remembered answer to the custom-Train-Editor-content prompt — see
     * {@link CustomContentPreference}. {@code ASK} means keep prompting.
     */
    public static final ModConfigSpec.EnumValue<CustomContentPreference> CUSTOM_CONTENT_PREFERENCE;
    /** The last answer actually given, whether or not it was remembered. */
    public static final ModConfigSpec.EnumValue<CustomContentPreference> CUSTOM_CONTENT_LAST_ANSWER;
    /**
     * The difficulty every new run starts on — remembered locally, so it survives the
     * new-world-per-run reboard and the title screen's New World. See {@link #getNewRunDifficulty()}.
     */
    public static final ModConfigSpec.ConfigValue<String> NEW_RUN_DIFFICULTY;

    /**
     * Whether the player wants community content the relay tagged as politically sensitive filtered
     * out of what they are served.
     *
     * <p>Tri-state on purpose. {@link PoliticalFilter#UNSET} is not a third preference — it means the
     * player has not been asked yet, and it resolves to a DIFFERENT effective answer depending on their
     * client language (see {@code PoliticalFilterPrefs}): ON for a Chinese locale, OFF otherwise. A
     * plain boolean would have to pick one default for everybody and would forget whether the player
     * had ever actually chosen it.</p>
     */
    public static final ModConfigSpec.EnumValue<PoliticalFilter> POLITICAL_FILTER;

    /**
     * Whether to ask before re-uploading builds the build server has lost.
     *
     * <p>Off by default, so the restore just happens. What it puts back is the player's own build,
     * from the player's own copy, into the player's own private profile — the same upload their next
     * save would have made. There is no decision in that worth interrupting a title screen for.</p>
     */
    public static final ModConfigSpec.BooleanValue CONFIRM_BUILD_RESTORE;
    public static final ModConfigSpec.BooleanValue HUMAN_ONLY_TRANSLATIONS;

    /** The player's answer to the Political Filter prompt. See {@link #POLITICAL_FILTER}. */
    public enum PoliticalFilter {
        /** Never asked (or asked and dismissed before the prompt existed) — resolved from the locale. */
        UNSET,
        /** Filter tagged content out. */
        ON,
        /** Show everything. */
        OFF
    }

    static {
        Pair<Holder, ModConfigSpec> pair = new ModConfigSpec.Builder()
                .configure(ClientDisplayConfig::build);
        SPEC = pair.getRight();
        ALL_SCALE = pair.getLeft().allScale;
        WORLDSPACE_CHANNEL = pair.getLeft().worldspaceChannel;
        HUD_CHANNEL = pair.getLeft().hudChannel;
        DEVELOPER_POPUP_SHOWN_BEFORE = pair.getLeft().developerPopupShownBefore;
        DEVELOPER_POPUP_OPTED_OUT = pair.getLeft().developerPopupOptedOut;
        FREE_PLAY_CONFIRM_OPTED_OUT = pair.getLeft().freePlayConfirmOptedOut;
        TRIBUTE_LEAVE_CONFIRM_OPTED_OUT = pair.getLeft().tributeLeaveConfirmOptedOut;
        STASH_SCREEN_OPTED_OUT = pair.getLeft().stashScreenOptedOut;
        OWN_BOOK_BOOST_CONFIRM_OPTED_OUT = pair.getLeft().ownBookBoostConfirmOptedOut;
        DEV_CONSENT_GRANTED = pair.getLeft().devConsentGranted;
        DEV_CONSENT_GRANT_SESSION = pair.getLeft().devConsentGrantSession;
        DEV_CONSENT_LAST_MSG_TO_DEV = pair.getLeft().devConsentLastMsgToDev;
        RIDE_SNAPSHOTS_ENABLED = pair.getLeft().rideSnapshotsEnabled;
        RIDE_SNAPSHOT_INTERVAL_SECONDS = pair.getLeft().rideSnapshotIntervalSeconds;
        RIDE_SNAPSHOT_MAX_STORED = pair.getLeft().rideSnapshotMaxStored;
        RIDE_SNAPSHOT_CHAT_LOG = pair.getLeft().rideSnapshotChatLog;
        RIDE_SNAPSHOT_MIN_FPS = pair.getLeft().rideSnapshotMinFps;
        RIDE_SNAPSHOT_MIN_TPS = pair.getLeft().rideSnapshotMinTps;
        RIDE_SNAPSHOT_DISK_OFFLOAD = pair.getLeft().rideSnapshotDiskOffload;
        RIDE_SNAPSHOT_FLUSH_MIN_FPS = pair.getLeft().rideSnapshotFlushMinFps;
        RIDE_SNAPSHOT_FLUSH_MIN_TPS = pair.getLeft().rideSnapshotFlushMinTps;
        RIDE_SNAPSHOT_MAX_ON_DISK = pair.getLeft().rideSnapshotMaxOnDisk;
        RIDE_SNAPSHOT_MAX_RESOLUTION = pair.getLeft().rideSnapshotMaxResolution;
        UPSIDE_DOWN_HIDE_DISTANT_HORIZONS = pair.getLeft().upsideDownHideDistantHorizons;
        UPSIDE_DOWN_DISTANT_HORIZONS_MARGIN = pair.getLeft().upsideDownDistantHorizonsMargin;
        PORTAL_ROOM_HIDE_DISTANT_HORIZONS = pair.getLeft().portalRoomHideDistantHorizons;
        CHUNCKS_HIDE_DISTANT_HORIZONS = pair.getLeft().chuncksHideDistantHorizons;
        SPHERES_HIDE_DISTANT_HORIZONS = pair.getLeft().spheresHideDistantHorizons;
        STACKS_HIDE_DISTANT_HORIZONS = pair.getLeft().stacksHideDistantHorizons;
        SUNK_ATTIC_HIDE_DISTANT_HORIZONS = pair.getLeft().sunkAtticHideDistantHorizons;
        VOID_BANDS_DISTANT_HORIZONS_MARGIN = pair.getLeft().voidBandsDistantHorizonsMargin;
        DISTANT_HORIZONS_PERFORMANCE = pair.getLeft().distantHorizonsPerformance;
        DISTANT_HORIZONS_PERFORMANCE_STATE = pair.getLeft().distantHorizonsPerformanceState;
        FRAMERATE_THROTTLE_ENABLED = pair.getLeft().framerateThrottleEnabled;
        FRAMERATE_THROTTLE_FPS = pair.getLeft().framerateThrottleFps;
        AFK_PAUSE_ENABLED = pair.getLeft().afkPauseEnabled;
        TRAIN_ENGINE_VOLUME = pair.getLeft().trainEngineVolume;
        WIND_VOLUME = pair.getLeft().windVolume;
        WIND_SCREEN_EFFECTS = pair.getLeft().windScreenEffects;
        DELETE_WORLD_ON_REBOARD = pair.getLeft().deleteWorldOnReboard;
        BUILDER_TILES_PER_ROW = pair.getLeft().builderTilesPerRow;
        MENU_RENDER_DISTANCE = pair.getLeft().menuRenderDistance;
        EDITOR_PLOT_LIGHTING = pair.getLeft().editorPlotLighting;
        SKYBOX_PUNCH_ENABLED = pair.getLeft().skyboxPunchEnabled;
        SKYBOX_BLOCKS_ON = pair.getLeft().skyboxBlocksOn;
        PORTAL_CROSSING_FADE = pair.getLeft().portalCrossingFade;
        PORTAL_ROOM_SURFACE_COORDINATES = pair.getLeft().portalRoomSurfaceCoordinates;
        PORTAL_TWIN_SEAL_CULLING = pair.getLeft().portalTwinSealCulling;
        SHADER_CROSSING_LIFT = pair.getLeft().shaderCrossingLift;
        SHADER_CROSSFADE = pair.getLeft().shaderCrossfade;
        SCRIBBLE_COLOR_PICKER_VISIBLE = pair.getLeft().scribbleColorPickerVisible;
        SCRIBBLE_FILE_BUTTONS_VISIBLE = pair.getLeft().scribbleFileButtonsVisible;
        SCRIBBLE_INSERT_PAGE_BUTTON_VISIBLE = pair.getLeft().scribbleInsertPageButtonVisible;
        BETTERX_SUPPRESS_STARTUP_SCREENS = pair.getLeft().betterXSuppressStartupScreens;
        CINEMATIC_HOTKEY_ENABLED = pair.getLeft().cinematicHotkeyEnabled;
        DEATH_RECORDING_ENABLED = pair.getLeft().deathRecordingEnabled;
        CREATIVE_SHIFT_CLICK_TO_HOTBAR = pair.getLeft().creativeShiftClickToHotbar;
        CREATIVE_MOD_BLOCK_TABS = pair.getLeft().creativeModBlockTabs;
        CREATIVE_MOD_BLOCKS_IN_SEARCH = pair.getLeft().creativeModBlocksInSearch;
        BETTER_NETHER_TABS = pair.getLeft().betterNetherTabs;
        JEI_ENABLED = pair.getLeft().jeiEnabled;
        SHARED_BOOKS_READ = pair.getLeft().sharedBooksRead;
        SHARED_BOOKS_LANGUAGES = pair.getLeft().sharedBooksLanguages;
        SHARED_BOOKS_GAME_LANGUAGE_WEIGHT = pair.getLeft().sharedBooksGameLanguageWeight;
        DEATH_SCREEN_LAST_NPS = pair.getLeft().deathScreenLastNps;
        DEATH_FORM_ANSWERED_IDS = pair.getLeft().deathFormAnsweredIds;
        DEATH_FORM_MUTED_IDS = pair.getLeft().deathFormMutedIds;
        NPS_RECOMMENDED_HIGH = pair.getLeft().npsRecommendedHigh;
        MOTY_NOMINATED = pair.getLeft().motyNominated;
        MOTY_VOTED = pair.getLeft().motyVoted;
        MOTY_MOD_NOMINATED = pair.getLeft().motyModNominated;
        MOTY_MOD_VOTED = pair.getLeft().motyModVoted;
        POLITICAL_FILTER = pair.getLeft().politicalFilter;
        CONFIRM_BUILD_RESTORE = pair.getLeft().confirmBuildRestore;
        HUMAN_ONLY_TRANSLATIONS = pair.getLeft().humanOnlyTranslations;
        CONTENT_MODE = pair.getLeft().contentMode;
        DEV_CHAT_ENABLED = pair.getLeft().devChatEnabled;
        PUBLIC_POSTS = pair.getLeft().publicPosts;
        SOCIALS_OFF = pair.getLeft().socialsOff;
        CUSTOM_CONTENT_PREFERENCE = pair.getLeft().customContentPreference;
        CUSTOM_CONTENT_LAST_ANSWER = pair.getLeft().customContentLastAnswer;
        NEW_RUN_DIFFICULTY = pair.getLeft().newRunDifficulty;
        CONFIG_DEVIATION_ACKNOWLEDGED = pair.getLeft().configDeviationAcknowledged;
        DPI_BYPASS_WARNING_OPTED_OUT = pair.getLeft().dpiBypassWarningOptedOut;
        BOOK_AUTHOR_BURN_CHAT = pair.getLeft().bookAuthorBurnChat;
        BOOK_COPY_BUTTON = pair.getLeft().bookCopyButton;
        PROTECT_OWN_PETS = pair.getLeft().protectOwnPets;
        TRAIN_CRAWL = pair.getLeft().trainCrawl;
        TRAIN_CRAWL_FIXED = pair.getLeft().trainCrawlFixed;
        TRIBUTE_ROOM_SHARED = pair.getLeft().tributeRoomShared;
        TRIBUTE_ROOM_SHARE_TOLD = pair.getLeft().tributeRoomShareTold;
        TRIBUTE_ROOM_SHARE_TOLD_BY = pair.getLeft().tributeRoomShareToldBy;
        RAGDOLL_KEY = pair.getLeft().ragdollKey;
        CONFIRM_COUNTDOWNS = pair.getLeft().confirmCountdowns;
        UPDATE_NOTICE_CHAT = pair.getLeft().updateNoticeChat;
        LOADING_CHANGELOG = pair.getLeft().loadingChangelog;
        LOADING_CHANGELOG_MOVED = pair.getLeft().loadingChangelogMoved;
        LOADING_TEXT_SPEED = pair.getLeft().loadingTextSpeed;
        EVENT_REMINDERS = pair.getLeft().eventReminders;
        LOW_MEMORY_NOTICE_CHAT = pair.getLeft().lowMemoryNoticeChat;
        LOW_DISK_WARNING = pair.getLeft().lowDiskWarning;
        JAVA_RCE_WARNING_DISMISSED_FOR = pair.getLeft().javaRceWarningDismissedFor;
        DISCORD_RICH_PRESENCE = pair.getLeft().discordRichPresence;
        DEV_HUD = pair.getLeft().devHud;
        HIDE_OTHER_ADVANCEMENT_TABS = pair.getLeft().hideOtherAdvancementTabs;
        HIDE_OTHER_ADVANCEMENT_CARDS = pair.getLeft().hideOtherAdvancementCards;
        STAR_LAYOUT = pair.getLeft().starLayout;
        SOLID_SKY_EDGE = pair.getLeft().solidSkyEdge;
        ARCHIVE_REVERSE_STARS = pair.getLeft().archiveReverseStars;
        PERK_VIEW = pair.getLeft().perkView;
        PERK_VIEW_WAITING = pair.getLeft().perkViewWaiting;
        FASTER_SKY = pair.getLeft().fasterSky;
        FASTER_SKY_OFFER = pair.getLeft().fasterSkyOffer;
        PERK_EFFECTS = pair.getLeft().perkEffects;
        EDITOR_SETTINGS = pair.getLeft().editorSettings;
        PERK_EFFECTS_EACH = pair.getLeft().perkEffectsEach;
        COMMAND_MENU_SPACE = pair.getLeft().commandMenuSpace;
        TEMPLATE_BLOCKS_MENU_SPACE = pair.getLeft().templateBlocksMenuSpace;
        CONTAINER_CONTENTS_MENU_SPACE = pair.getLeft().containerContentsMenuSpace;
        LOOT_PERCENT_MODE = pair.getLeft().lootPercentMode;
        BLOCK_VARIANT_MENU_SPACE = pair.getLeft().blockVariantMenuSpace;
        EDITOR_SCREEN_THEME = pair.getLeft().editorScreenTheme;
        PLACEHOLDER_COLLISION = pair.getLeft().placeholderCollision;
        WATER_BLOCK_COLLISION = pair.getLeft().waterBlockCollision;
    }

    private ClientDisplayConfig() {}

    private static Holder build(ModConfigSpec.Builder b) {
        b.push("display");
        ModConfigSpec.DoubleValue allScale = b
                .comment("Master multiplier applied on top of both per-channel scales. 1.0 = no master tweak; bump up/down to scale every display together while keeping the per-channel sliders' relative offsets.")
                .defineInRange("allScale", DEFAULT_ALL_SCALE, MIN_SCALE, MAX_SCALE);
        ModConfigSpec.DoubleValue worldspaceChannel = b
                .comment("Base scale for world-space (3D in-world) UI and labels — X menu, editor menus, debug text. Effective scale = worldspaceChannel * allScale.")
                .defineInRange("worldspaceChannel", DEFAULT_WORLDSPACE_CHANNEL, MIN_SCALE, MAX_SCALE);
        ModConfigSpec.DoubleValue hudChannel = b
                .comment("Base scale for 2D HUD overlays (top-left version line, editor status bar). Effective scale = hudChannel * allScale.")
                .defineInRange("hudChannel", DEFAULT_HUD_CHANNEL, MIN_SCALE, MAX_SCALE);
        b.pop();

        b.push("developerPopup");
        ModConfigSpec.BooleanValue developerPopupShownBefore = b
                .comment("Whether the developer welcome popup has been surfaced at least once on this install. Used to gate the \"Don't ask again\" button — it only appears on returning showings, not the first time.")
                .define("shownBefore", false);
        ModConfigSpec.BooleanValue developerPopupOptedOut = b
                .comment("Whether the player has clicked \"Don't ask again\" on the developer welcome popup. When true, the popup is permanently suppressed regardless of play/quit cycles. Reset by manually editing this file back to false.")
                .define("optedOut", false);
        b.pop();

        b.push("freePlayConfirm");
        ModConfigSpec.BooleanValue freePlayConfirmOptedOut = b
                .comment("Whether the player has ticked \"Don't show this again\" on the Free Play confirmation. When true, switching to creative/spectator or running a cheat command starts Free Play immediately, with no confirm screen. Reset by editing this back to false.")
                .define("optedOut", false);
        b.pop();

        b.push("tributeLeaveConfirm");
        ModConfigSpec.BooleanValue tributeLeaveConfirmOptedOut = b
                .comment("Whether the player has ticked \"Don't ask me this again\" on the second confirmation shown when leaving the tribute room with items to lose. When true, only the first one shows. Reset by editing this back to false.")
                .define("optedOut", false);
        b.pop();

        b.push("stashScreen");
        ModConfigSpec.BooleanValue stashScreenOptedOut = b
                .comment("Whether the player has ticked \"Don't ask again\" on the Dungeon Chest screen shown when leaving a finished run with items worth stashing. When true, it never shows. Reset by editing this back to false.")
                .define("optedOut", false);
        b.pop();

        b.push("ownBookBoostConfirm");
        ModConfigSpec.BooleanValue ownBookBoostConfirmOptedOut = b
                .comment("Whether the player has ticked \"Don't show this again\" on the confirmation shown before boosting their own book (which costs 10 Book Boosts). When true, the star spends at once. Reset by editing this back to false.")
                .define("optedOut", false);
        b.pop();

        b.push("devMessageConsent");
        ModConfigSpec.BooleanValue devConsentGranted = b
                .comment("Whether the player has ever accepted a Developer message (typed @Dev to a consent prompt). Together with the session/timestamp below this governs whether relayed Developer messages appear in in-game chat. Persisted so consent can survive a world reload. Managed automatically — not meant to be edited by hand.")
                .define("granted", false);
        ModConfigSpec.DoubleValue devConsentGrantSession = b
                .comment("Internal: the server session token in which consent was last granted (millis). Managed automatically.")
                .defineInRange("grantSessionMillis", 0.0, 0.0, Double.MAX_VALUE);
        ModConfigSpec.DoubleValue devConsentLastMsgToDev = b
                .comment("Internal: wall-clock millis of the player's last message to the dev (in-game chat after consent, or a menu-chat send). Anchors the 20-minute consent window. Managed automatically.")
                .defineInRange("lastMessageToDevMillis", 0.0, 0.0, Double.MAX_VALUE);
        b.pop();

        b.push("rideSnapshots");
        ModConfigSpec.BooleanValue rideSnapshotsEnabled = b
                .comment("Take third-person photos throughout your ride and show them as the death-screen backgrounds. Set false to disable both capture and the backdrops entirely.")
                .define("enabled", true);
        ModConfigSpec.IntValue rideSnapshotIntervalSeconds = b
                .comment("Baseline seconds between scenic ride photos. Context shots (nearby combat, weapon/tool changes, reading a narrative book) are taken on top of this on their own cooldowns.")
                .defineInRange("intervalSeconds", 30, 5, 120);
        ModConfigSpec.IntValue rideSnapshotMaxStored = b
                .comment("Maximum ride photos kept in memory (unflushed) per run before they are offloaded to disk (oldest in-memory dropped first when no disk-offload window is available). Each is a small off-screen texture; higher = more variety behind the death pages, slightly more VRAM.")
                .defineInRange("maxStored", 12, 4, 32);
        ModConfigSpec.BooleanValue rideSnapshotChatLog = b
                .comment("Log each ride photo to chat ([Ride Snapshot] TAG - reason) as it is taken. Toggle in-game via the X menu -> Options. Off by default.")
                .define("chatLog", false);
        ModConfigSpec.IntValue rideSnapshotMinFps = b
                .comment("Skip ride photos while client FPS is below this. Taking a photo adds a brief GPU read-back hitch, so it is only spent when the game has headroom; below this the shot is skipped and retried (every 20s) once FPS recovers. 0 = never skip on FPS.")
                .defineInRange("minFps", 30, 0, 240);
        ModConfigSpec.IntValue rideSnapshotMinTps = b
                .comment("Skip ride photos while server TPS is below this. Single-player only - in multiplayer the client can't read the server's tick rate, so only the FPS gate applies there. 0 = never skip on TPS.")
                .defineInRange("minTps", 18, 0, 20);
        ModConfigSpec.BooleanValue rideSnapshotDiskOffload = b
                .comment("Offload ride photos to disk to free memory during a run. When FPS/TPS have headroom (see flushMinFps / flushMinTps) AND a menu is open, in-memory photos are written to <gamedir>/dungeontrain/ride-snapshots/*.png and their GPU textures released; the death screen loads them back from disk. Per-run and deleted on world join/leave. false = keep every photo in memory for the whole run (never touch disk).")
                .define("diskOffloadEnabled", true);
        ModConfigSpec.IntValue rideSnapshotFlushMinFps = b
                .comment("Only offload photos to disk while client FPS is at or above this. The PNG encode is a brief main-thread cost, so it is spent only when the game has headroom - set this higher than minFps. 0 = no FPS requirement to flush.")
                .defineInRange("flushMinFps", 50, 0, 240);
        ModConfigSpec.IntValue rideSnapshotFlushMinTps = b
                .comment("Only offload photos to disk while (single-player) server TPS is at or above this. Multiplayer can't read the server's tick rate, so only the FPS gate applies there. Set at or above minTps. 0 = no TPS requirement to flush.")
                .defineInRange("flushMinTps", 19, 0, 20);
        ModConfigSpec.IntValue rideSnapshotMaxOnDisk = b
                .comment("Maximum ride photos retained per run across memory + disk (oldest dropped first). Each is a small (<=640px) PNG, so a full run is only a few MB; set above maxStored so offloading keeps more variety than memory alone. Clamped to at least maxStored.")
                .defineInRange("maxOnDisk", 64, 8, 256);
        ModConfigSpec.IntValue rideSnapshotMaxResolution = b
                .comment("Ceiling (long-edge pixels) for ride-photo capture. 0 = AUTO: the standard 1080, rising to 1440/2160 only when Distant Horizons is active together with shaders or Fabulous graphics (picked by frame rate). A positive value CAPS that result — e.g. 1440 clamps to <=1440, 1080 disables the higher-resolution tiers entirely. It never raises resolution above what the auto logic and your real window size already allow. Values below 1080 will shrink normal photos too. Also settable in-game via the X menu -> Options -> Snapshot Max Resolution.")
                .defineInRange("maxResolution", 0, 0, 4320);
        b.pop();

        b.push("distantHorizons");
        ModConfigSpec.BooleanValue upsideDownHideDistantHorizons = b
                .comment("Stop Distant Horizons drawing while you are in, or approaching, the upside-down section of the track. DH renders its own copy of the world from its own data and never sees the flip Dungeon Train applies to the blocks around you, so in-band its horizon stands the right way up under an inverted sky and inverted terrain. Set false to let DH draw in-band anyway. Does nothing if Distant Horizons is not installed, and never touches DH's own settings or its stored LOD data.")
                .define("hideInUpsideDown", true);
        ModConfigSpec.IntValue upsideDownDistantHorizonsMargin = b
                .comment("How many blocks ahead of the upside-down section DH stops drawing. The band comes into DH's draw distance well before you reach it, so with no margin you would watch an upright DH copy of it on the way in. Raise this if you run a very large DH render distance; 0 cuts DH out exactly at the band's edge.")
                .defineInRange("hideMarginBlocks", DEFAULT_DISTANT_HORIZONS_HIDE_MARGIN,
                        MIN_DISTANT_HORIZONS_HIDE_MARGIN, MAX_DISTANT_HORIZONS_HIDE_MARGIN);
        ModConfigSpec.BooleanValue portalRoomHideDistantHorizons = b
                .comment("Stop Distant Horizons drawing while you are inside a dimensional carriage - a portal room, the corridor leading into one, or anywhere else under the world's bedrock, such as on top of the room. A room is stamped in twin space at the coordinates of the carriage it stands in for, and DH draws its own LODs of the overworld around exactly those coordinates, so the room's sky comes with the surface world's horizon behind it. Worst in a Chunk Dimension room, which is itself a sampled slice of terrain that DH then contradicts. Set false to let DH draw inside rooms anyway. Does nothing if Distant Horizons is not installed, and never touches DH's own settings or its stored LOD data.")
                .define("hideInPortalRooms", true);
        ModConfigSpec.BooleanValue chuncksHideDistantHorizons = b
                .comment("Stop Distant Horizons drawing while you are in, or approaching, the section of the track where the world breaks into scattered chunks. Set false to let DH draw there anyway. Does nothing if Distant Horizons is not installed, and never touches DH's own settings or its stored LOD data.")
                .define("hideInChuncks", true);
        ModConfigSpec.BooleanValue spheresHideDistantHorizons = b
                .comment("Stop Distant Horizons drawing while you are in, or approaching, the spheres section of the track - the open void scattered with floating spheres of terrain. Set false to let DH draw there anyway. Does nothing if Distant Horizons is not installed, and never touches DH's own settings or its stored LOD data.")
                .define("hideInSpheres", true);
        ModConfigSpec.BooleanValue stacksHideDistantHorizons = b
                .comment("Stop Distant Horizons drawing while you are in, or approaching, the stacks section of the track - the void standing with towers of terrain. Set false to let DH draw there anyway. Does nothing if Distant Horizons is not installed, and never touches DH's own settings or its stored LOD data.")
                .define("hideInStacks", true);
        ModConfigSpec.BooleanValue sunkAtticHideDistantHorizons = b
                .comment("Fixes a Distant Horizons sky glitch on one stretch of the track. Leave this on; set false only to troubleshoot. Chunks DH stored before this was on keep the glitch until DH processes them again. Does nothing if Distant Horizons is not installed, and never touches DH's own settings.")
                .define("hideSunkAttic", true);
        ModConfigSpec.IntValue voidBandsDistantHorizonsMargin = b
                .comment("How many blocks either side of the chunks, spheres and stacks sections DH stays hidden. A section comes into DH's draw distance well before you reach it, so this covers the way in (and the same distance past its far end). Raise it if you run a very large DH render distance; 0 cuts DH out exactly at the sections' edges.")
                .defineInRange("strangeBandsHideMarginBlocks", DEFAULT_DISTANT_HORIZONS_HIDE_MARGIN,
                        MIN_DISTANT_HORIZONS_HIDE_MARGIN, MAX_DISTANT_HORIZONS_HIDE_MARGIN);
        ModConfigSpec.EnumValue<DhPerformanceMode> distantHorizonsPerformance = b
                .comment("What Dungeon Train does with Distant Horizons when the game runs slow.",
                         "AUTO: starts lower on weak graphics chips, then lowers its detail, stops it building and finally stops it drawing if your frame rate or tick rate stays low. It climbs back when there is room.",
                         "ON: Dungeon Train never changes Distant Horizons for performance. AUTO switches itself to ON when your own Distant Horizons settings differ from its defaults.",
                         "OFF: Distant Horizons neither draws nor builds distant terrain while a world is open.",
                         "Nothing here is ever written to Distant Horizons' own settings. Change it in-game via Options > Dungeon Train > Performance.")
                .defineEnum("performance", DhPerformanceMode.AUTO);
        ModConfigSpec.ConfigValue<String> distantHorizonsPerformanceState = b
                .comment("Written by the game: where AUTO settled on this machine. Clear it (or pick AUTO again in-game) to measure afresh.")
                .define("performanceState", "");
        b.pop();

        b.push("framerateThrottle");
        ModConfigSpec.BooleanValue framerateThrottleEnabled = b
                .comment("Cap the render framerate while the game is paused, or while its window is unfocused or minimised. Minecraft 1.21.1 does not throttle rendering behind the pause screen (and has no AFK limiter — that arrived in 1.21.2), so an idle game keeps re-rendering an unchanging frame at full speed, spinning up fans for nothing. Set false to render idle frames at full speed.")
                .define("enabled", true);
        ModConfigSpec.IntValue framerateThrottleFps = b
                .comment("Framerate to cap to while paused / unfocused / minimised. This can only ever LOWER your framerate — if your Max Framerate video setting is already below this, that lower value is kept. Lower saves more power; the pause menu still feels responsive well below 30.")
                .defineInRange("fps", FramerateThrottle.DEFAULT_THROTTLE_FPS,
                        FramerateThrottle.MIN_THROTTLE_FPS, FramerateThrottle.MAX_THROTTLE_FPS);
        b.pop();

        b.push("afkPause");
        ModConfigSpec.BooleanValue afkPauseEnabled = b
                .comment("Open the pause menu when you go AFK: no key, click or mouse movement for 2 minutes, or 5 minutes with a screen open (a book, a chest, the inventory). Your time on the train stops sooner, after 30 seconds of a still mouse, whether or not the menu opens. Never in Free Play. In singleplayer outside Free Play the pause always happens, whatever this says, and the train first goes back to where you stepped away; losing window focus pauses too. In multiplayer, a world you opened to LAN included, it only opens the menu, and being away for 5 minutes takes you out of the game whatever this says. Set false to never open the menu automatically in multiplayer.")
                .define("enabled", true);
        b.pop();

        b.push("sound");
        ModConfigSpec.DoubleValue trainEngineVolume = b
                .comment("How loud the train engine loop plays, 0.0 (off) to 1.0 (unscaled). Multiplies the volume Dungeon Train already computes from your distance to the nearest carriage, so the falloff and the in-carriage maximum keep their shape - this only scales the whole curve. Separate from vanilla's Ambient slider, which also moves cave sounds and mob ambience. 0.0 stops the sound outright rather than looping it silently. Also settable in Options -> Music & Sounds, in Options -> Dungeon Train..., and in the X menu -> Options.")
                .defineInRange("trainEngineVolume", DEFAULT_TRAIN_ENGINE_VOLUME,
                        MIN_TRAIN_ENGINE_VOLUME, MAX_TRAIN_ENGINE_VOLUME);
        ModConfigSpec.DoubleValue windVolume = b
                .comment("How loud the wind on the train plays, 0.0 (off) to 1.0 (unscaled). Scales the breeze and the gusts together. Separate from vanilla's Ambient slider. Also settable in Options -> Music & Sounds and in Options -> Dungeon Train...")
                .defineInRange("windVolume", DEFAULT_TRAIN_ENGINE_VOLUME,
                        MIN_TRAIN_ENGINE_VOLUME, MAX_TRAIN_ENGINE_VOLUME);
        b.pop();

        b.push("wind");
        ModConfigSpec.IntValue windScreenEffects = b
                .comment("How strongly the wind's on-screen effects (streaks at the screen edges while the wind is on you) draw: 0 = off, 1 (faint) to 6 (strongest). 3 is the default. Also settable in Options -> Dungeon Train... -> Train.")
                .defineInRange("screenEffects", DEFAULT_WIND_SCREEN_EFFECTS, 0, MAX_WIND_SCREEN_EFFECTS);
        b.pop();

        b.push("skybox");
        ModConfigSpec.BooleanValue skyboxBlocksOn = b
                .comment("Whether Skybox Blocks are there at all. On, they show the sky and stop you like any other",
                         "block. Off, they stop drawing AND stop colliding, so you can walk out through a sky wall -",
                         "which is how you get behind one to build. An authoring convenience: on a multiplayer server",
                         "the server still holds the blocks solid, so turn it off there and you will be pushed back.",
                         "Set in-game from the X menu's Settings tab.")
                .define("skyboxBlocksOn", true);
        ModConfigSpec.BooleanValue skyboxPunchEnabled = b
                .comment("Let Skybox Blocks show the real sky through them. The effect writes the block's shape into the depth buffer just after the sky is drawn, so whatever sits behind it is never drawn over the sky. Set false to turn Skybox Blocks into plain invisible solid blocks instead - the escape hatch if the effect misbehaves with your graphics setup. Automatically off while a shader pack is loaded, which needs its own handling.")
                .define("punchEnabled", true);
        b.pop();

        b.push("portal");
        ModConfigSpec.BooleanValue portalCrossingFade = b
                .comment("Fade a portal carriage's lighting into a flat hold as you walk toward the middle of its corridor, instead of leaving each copy lit by its own doorway. A portal carriage and the twin you are swapped into are built from the same blocks, but only one of them has a real door onto the train, so light leaks into one and not the other and the brightness can jump as you cross - most visibly near the train door, where turning round is enough to swap you. The hold is the same constant in both copies, so there is nothing left for the crossing to change; it ramps in from each doorway and is at full strength between the baffles. Set false for the old hard cut.")
                .define("crossingFade", true);
        ModConfigSpec.BooleanValue portalRoomSurfaceCoordinates = b
                .comment("Disguise the debug screen (F3) coordinates while you are inside a dimensional carriage. A dimensional carriage is a twin corridor built into the sealed space under the world - or, inside the upside-down band, above its lid - and its real Y gives the trick away by well over a hundred blocks. On, the Y figures are shifted so the corridor floor reads at the train's own height, X and Z are shifted so the centre of the room reads 0, 0, and the Block, Chunk, Chunk-relative and Targeted Block lines are moved to agree; everything else on the screen, the biome and light levels included, is untouched and true. Set false to see where a portal room really is - which is what you want if you are debugging one rather than riding it. Client-side display only: nothing about the world moves.")
                .define("roomSurfaceCoordinates", DEFAULT_PORTAL_ROOM_SURFACE_COORDINATES);
        ModConfigSpec.BooleanValue portalTwinSealCulling = b
                .comment("Stop drawing the world on the far side of the seal while you are inside a dimensional carriage. A dimensional carriage is a twin corridor built into sealed world - under the bedrock, or above the upside-down band's inverted lid - and by default the rest of the world is still drawn through it: the bedrock row reads as a rock ceiling over a room that is supposed to be a carriage, and where the band has cleared that row, the train sails past overhead in plain sight. On, nothing beyond the seal is drawn, the seal row itself included, until you leave. Client-side display only: nothing about the world changes, and other players see what they always did. Set false if your renderer disagrees with it.")
                .define("twinSealCulling", DEFAULT_PORTAL_TWIN_SEAL_CULLING);
        ModConfigSpec.BooleanValue shaderCrossingLift = b
                .comment("Under a shader pack, also draw the corridor lift as a screen-space brightening after the pack has finished the frame. Most packs light the world from their own model and never read the lightmap the crossing fade lifts, so without this the transition is invisible under shaders; with it the walk brightens slightly toward the middle of the corridor. Packs that DO read the lightmap already show the lift, and this would double it - hence off by default. No effect without a shader pack.")
                .define("shaderCrossingLift", false);
        b.pop();

        b.push("shaders");
        ModConfigSpec.BooleanValue shaderCrossfade = b
                .comment("Under a shader pack, Dungeon Train tells the pack to render its own Nether or End while the train is in a Nether/End band or a Nether/End dimensional carriage. A pack renders one world per frame, so the change is a cut - unless this is on, in which case the frame is rendered with BOTH worlds while the band fades and the two are blended. Costs roughly double frame time only during the fade. Set false for a hard cut at the midpoint. No effect without a shader pack.")
                .define("crossfade", true);
        b.pop();

        b.push("scribble");
        ModConfigSpec.BooleanValue scribbleColorPickerVisible = b
                .comment("Show the Scribble mod's 16-swatch colour picker on the book-writing screen. Off by default: Dungeon Train keeps the book screen close to vanilla, and the picker is the one part of Scribble that changes what a book LOOKS like rather than how it is edited. No in-game control by design — flip this by hand to get the swatches back. Has no effect unless the Scribble mod is installed.")
                .define("colorPickerVisible", false);
        ModConfigSpec.BooleanValue scribbleFileButtonsVisible = b
                .comment("Show the Scribble mod's save-book-to-file and load-book-from-file buttons on the book-writing screen. Off by default. Set from Options > Dungeon Train > Mods. Has no effect unless the Scribble mod is installed.")
                .define("fileButtonsVisible", false);
        ModConfigSpec.BooleanValue scribbleInsertPageButtonVisible = b
                .comment("Show the Scribble mod's insert-page button on the book-writing screen. Off by default. Set from Options > Dungeon Train > Mods. Has no effect unless the Scribble mod is installed.")
                .define("insertPageButtonVisible", false);
        b.pop();

        b.push("betterX");
        ModConfigSpec.BooleanValue betterXSuppressStartupScreens = b
                .comment("Skip the BetterX (BetterNether / BetterEnd: New Dawn) popups at the title screen - the \"Welcome to BetterX\" screen on first launch and the \"updates available\" screen - along with the online version check that feeds the second one. Dungeon Train pins its BetterX versions, so those screens only offer updates the pack does not use. Set false to get BetterX's own screens and version check back. Takes effect on the next launch.")
                .define("suppressStartupScreens", true);
        b.pop();

        b.push("cinematic");
        ModConfigSpec.BooleanValue cinematicHotkeyEnabled = b
                .comment("Let the cinematographer hotkey (C by default, rebindable under Controls > Dungeon Train) replay the intro cinematic while you are in spectator mode. Turn this off to reclaim the key for something else without unbinding it. Only the hotkey is affected - /dungeontrain cinematic still works either way.")
                .define("hotkeyEnabled", true);
        b.pop();

        b.push("deathRecording");
        ModConfigSpec.BooleanValue deathRecordingEnabled = b
                .comment("Save each death cinematic as a video in dungeontrain/death-videos/, with the 8 seconds before the death. While on, the game keeps the last few seconds recorded in memory (an ffmpeg encoder runs the whole time you are in a world), so it costs some performance. Needs ffmpeg (the Live Feed's). Off by default.")
                .define("enabled", false);
        b.pop();

        b.push("creative");
        ModConfigSpec.BooleanValue creativeShiftClickToHotbar = b
                .comment("Shift-clicking an item in the creative menu a second time drops that full stack",
                         "straight into your hotbar (and a third, fourth... click fills the next slot along).",
                         "The first shift-click is untouched — it still just maxes the stack on your cursor.",
                         "Turn this off for pure vanilla creative-menu behaviour.")
                .define("shiftClickToHotbar", true);
        ModConfigSpec.BooleanValue creativeModBlockTabs = b
                .comment("Show the creative tabs the other bundled mods add — BetterEnd, Biomes O' Plenty, VanillaBackport,",
                         "Exposure and Creeper Overhaul. Off by default. BetterNether's tabs have their own setting,",
                         "betterNetherTabs. Set in-game from Options > Dungeon Train > Mods.")
                .define("modBlockTabs", DEFAULT_CREATIVE_MOD_BLOCK_TABS);
        ModConfigSpec.BooleanValue creativeModBlocksInSearch = b
                .comment("List the contents of those biome-mod tabs in the creative search tab. Off by default.",
                         "Always on while modBlockTabs is on. Set in-game from Options > Dungeon Train > Mods.")
                .define("modBlocksInSearch", DEFAULT_CREATIVE_MOD_BLOCKS_IN_SEARCH);
        ModConfigSpec.BooleanValue betterNetherTabs = b
                .comment("Show BetterNether's creative tabs and list their contents in the creative search. On by default.",
                         "Independent of modBlockTabs and modBlocksInSearch. Set in-game from Options > Dungeon Train > Mods.")
                .define("betterNetherTabs", DEFAULT_BETTER_NETHER_TABS);
        b.pop();

        b.push("mods");
        ModConfigSpec.BooleanValue jeiEnabled = b
                .comment("Show Just Enough Items (its item list, bookmarks and recipe lookups) when it is installed.",
                         "Off by default: JEI loads but stays hidden. Set in-game from Options > Dungeon Train > Mods.")
                .define("jeiEnabled", DEFAULT_JEI_ENABLED);
        b.pop();

        b.push("world");
        ModConfigSpec.BooleanValue deleteWorldOnReboard = b
                .comment("Delete a world's save folder once its run ends in death: when reboarding (creating a fresh world) from the death screen, when leaving the death screen for the title or desktop, and at startup for dead-run worlds left behind. Dungeon Train is designed around a new world per run, so this defaults on to keep the world list and disk clean. Only auto-generated \"<prefix> <timestamp>\" saves (Dungeon Train / Dev World / World) are ever deleted — renamed or hand-made worlds and editor worlds are always kept. Toggleable in-game via the trash icon next to the reboard button.")
                .define("deleteOnReboard", true);
        b.pop();

        b.push("builderOpen");
        // The bounds are duplicated from BuilderTemplateGridLayout's MIN_COLUMNS/MAX_COLUMNS rather
        // than shared, because that class is client-only and package-private while this config is
        // common-side. Safe to duplicate: this range only rejects a hand-edited value, and the grid
        // clamps whatever it is handed anyway — so a drift here can widen what the file accepts, not
        // what the screen draws.
        ModConfigSpec.IntValue builderTilesPerRow = b
                .comment("How many template tiles per row the Train Builder's Open screen lays out. The grid block stays the same width whichever you pick, so a higher number shows more of a library at once by making each tile smaller. Set in-game from the numbered button beside the Open screen's controls (left-click for more, right-click for fewer) — on a small window or a high GUI scale the count stops below 6, where a further column would no longer fit.")
                .defineInRange("tilesPerRow", 3, 2, 6);
        b.pop();

        b.push("editorMenus");
        ModConfigSpec.IntValue menuRenderDistance = b
                .comment("How far away, in blocks, the editor's world-space menus keep drawing — plot panels, the row-start nav menus, the help board, the package and Stages panels. Applies whether or not you are standing in a template, and in both the On and Auto menu modes. Auto additionally tightens to " + AUTO_TEMPLATE_DISTANCE_BLOCKS + " blocks while you are inside a template, so the smaller of the two wins there. Set in-game from the Menu Distance row of the editor's X-menu.")
                .defineInRange("menuRenderDistance", DEFAULT_MENU_RENDER_DISTANCE,
                        MIN_MENU_RENDER_DISTANCE, MAX_MENU_RENDER_DISTANCE);
        ModConfigSpec.BooleanValue editorPlotLighting = b
                .comment("Whether a portal room standing on its editor plot is lit by its own Sky setting, the way it will be once it is a dimensional carriage in the world. Off leaves the plot lit by whatever the blocks in it emit, which is how the editor behaved before this setting existed. Affects the editor plot only — a live room and a /dt portal test session are lit by their Sky either way. Set in-game from the Plot Lighting row of the editor's X-menu Settings tab.")
                .define("editorPlotLighting", DEFAULT_EDITOR_PLOT_LIGHTING);
        ModConfigSpec.EnumValue<EditorMenuSpace> commandMenuSpace = b
                .comment("Where the X command menu draws. SCREENSPACE is a GUI panel with a free mouse",
                         "cursor; WORLDSPACE anchors a flat panel in the world that you aim your head at,",
                         "leaving you free to keep walking. Set in-game from Options > Dungeon Train >",
                         "Editor Settings, or the X menu -> Options.")
                .defineEnum("commandMenuSpace", DEFAULT_COMMAND_MENU_SPACE);
        ModConfigSpec.EnumValue<EditorMenuSpace> templateBlocksMenuSpace = b
                .comment("Where the V (template blocks) menu draws. See commandMenuSpace. Defaults to SCREENSPACE.")
                .defineEnum("templateBlocksMenuSpace", DEFAULT_TEMPLATE_BLOCKS_MENU_SPACE);
        ModConfigSpec.EnumValue<EditorMenuSpace> containerContentsMenuSpace = b
                .comment("Where the C (container contents) menu draws. See commandMenuSpace. Defaults to",
                         "WORLDSPACE: C edits one block cell, so the in-world panel sits beside the very",
                         "container being edited, which a centred GUI panel cannot show.")
                .defineEnum("containerContentsMenuSpace", DEFAULT_CONTAINER_CONTENTS_MENU_SPACE);
        ModConfigSpec.EnumValue<LootPercentMode> lootPercentMode = b
                .comment("What the C (container contents) menu's % cell shows on each loot row: TIER (the chance",
                         "this tier's rolls give the item), ALL (the chance the whole container does, both of a",
                         "vault's tiers), or HIDE (a dot). Clicking the cell steps to the next.")
                .defineEnum("lootPercentMode", LootPercentMode.TIER);
        ModConfigSpec.EnumValue<EditorMenuSpace> blockVariantMenuSpace = b
                .comment("Where the Z (block variant) menu draws. See commandMenuSpace. Defaults to",
                         "WORLDSPACE for the same reason as containerContentsMenuSpace.")
                .defineEnum("blockVariantMenuSpace", DEFAULT_BLOCK_VARIANT_MENU_SPACE);
        ModConfigSpec.EnumValue<EditorScreenTheme> editorScreenTheme = b
                .comment("How the X editor menu is painted. LIGHT is the creative-inventory grey; DARK is the",
                         "translucent black the other Dungeon Train menus use. Set in-game from the X menu's",
                         "Settings tab.")
                .defineEnum("editorScreenTheme", DEFAULT_EDITOR_SCREEN_THEME);
        ModConfigSpec.EnumValue<PlaceholderCollision> placeholderCollision = b
                .comment("How solid the block variant editor's see-through empty-cell markers are. HALF_SOLID: stand on",
                         "top, walk through from the side, sneak to drop through. SOLID: a full block. AIR: no collision.",
                         "They always draw and can always be built against. An authoring convenience: on a multiplayer",
                         "server the server keeps HALF_SOLID, so another choice there will push you back. Set in-game",
                         "from the X menu's Settings tab.")
                .defineEnum("placeholderCollision", PlaceholderCollision.DEFAULT);
        ModConfigSpec.EnumValue<PlaceholderCollision> waterBlockCollision = b
                .comment("How solid liquids are in the train editor. HALF_SOLID: stand on top, walk through from the side,",
                         "sneak to drop through. SOLID: a full block. AIR: ordinary liquid. While it is not AIR, they can",
                         "also be pointed at, built against and broken. Only in the train editor's own world: never on a",
                         "real train or in Test the Carriage, and a multiplayer server keeps ordinary liquids. Set in-game",
                         "from the X menu's Settings tab.")
                .defineEnum("waterBlockCollision", DEFAULT_WATER_BLOCK_COLLISION);
        b.pop();

        b.push("sharedBooks");
        ModConfigSpec.ConfigValue<List<? extends String>> sharedBooksRead = b
                .comment("Relay pool ids (as strings) of community player-written books you've read. GLOBAL read",
                         "history that follows you across worlds and servers, so a book read in one world stays",
                         "read in a brand-new one even when the server can't personalise your loot. Managed",
                         "automatically — you can clear it by emptying this list.")
                .defineListAllowEmpty("read", () -> List.<String>of(), () -> "0",
                        o -> o instanceof String);
        ModConfigSpec.ConfigValue<List<? extends String>> sharedBooksLanguages = b
                .comment("Languages you read community books in besides your game language, as \"<locale>:<weight>\"",
                         "(e.g. \"uk_ua:1\"). Books you find come as a mix of your game language and these, each",
                         "language's share in proportion to its weight (1-5). Set in-game: Options > Dungeon Train >",
                         "Book languages.")
                .defineListAllowEmpty("languages", () -> List.<String>of(), () -> "en_us:1",
                        o -> o instanceof String);
        ModConfigSpec.IntValue sharedBooksGameLanguageWeight = b
                .comment("Weight (1-5) of your game language among your book languages.")
                .defineInRange("gameLanguageWeight", 1, 1, 5);
        b.pop();

        b.push("contentMode");
        ModConfigSpec.EnumValue<ContentMode> contentMode = b
                .comment("Which tier of other players' content this game accepts.",
                         "ADULT (default) — everything: community books written by strangers as chest loot,",
                         "  player-written narrative series on lecterns, Death Note curses, carriages built in",
                         "  other worlds, and direct chat with the developer.",
                         "KID — no developer chat in either direction; community books restricted to those",
                         "  explicitly flagged kid-safe (a stricter bar than the normal moderation pass); lectern",
                         "  narratives, Death Note curses and shared carriages off, since there is no kid-safe",
                         "  curation for those. You can still write and share your own books and carriages —",
                         "  what you publish is additionally screened for contact/personal information.",
                         "On a multiplayer server, dev chat and community books follow YOUR setting; lectern",
                         "narratives and shared carriages are world-shared and follow the host's.",
                         "Asked once on the first-launch consent card; changeable in Options -> Dungeon Train...")
                .defineEnum("mode", ContentMode.ADULT);
        ModConfigSpec.BooleanValue devChatEnabled = b
                .comment("Chat with the developer in-game, both ways. A switch on the first-launch consent card",
                         "(Adult only) and an Options row. Kid mode keeps developer chat off regardless.")
                .define("devChat", true);
        ModConfigSpec.BooleanValue publicPosts = b
                .comment("Public posts: your photos and deaths may be shared on the Dungeon Train Discord and socials",
                         "(Instagram, Facebook stories), and you get a message with a link when one is. Off keeps",
                         "them off Discord and the socials. A switch on the first-launch consent card (on for Adult,",
                         "off for Kid) and an Options row; synced to the server and the relay.")
                .define("publicPosts", true);
        ModConfigSpec.ConfigValue<List<? extends String>> socialsOff = b
                .comment("The platforms you keep off, from Options -> Dungeon Train... -> Account -> Socials: for example",
                         "\"kick:stream\" (your Live Eye stream never goes to our Kick) or \"instagram:post\" (nothing of",
                         "yours is posted to our Instagram). Synced to the relay. Empty = everything is on.")
                .defineListAllowEmpty("socialsOff", () -> List.<String>of(), () -> "",
                        o -> o instanceof String);
        b.pop();

        b.push("customContent");
        ModConfigSpec.EnumValue<CustomContentPreference> customContentPreference = b
                .comment("What to do when a world starts with custom Train Editor content active",
                         "(your own edits, or an imported dtpack).",
                         "DISABLE (default) — turn custom content off, so the world runs the bundled game",
                         "  and your stats count. Free Play is off until you turn it on.",
                         "CONTINUE — always play with the custom content. Those runs are Free Play: they",
                         "  earn advancements live but don't count towards your cross-world profile or stats.",
                         "ASK — show the prompt each time a world is entered for the first time.",
                         "Set from the title screen's Free Play button, the prompt's \"Remember decision\"",
                         "checkbox, or the Custom Train Content row in Options -> Dungeon Train...")
                .defineEnum("preference", CustomContentPreference.DISABLE);
        ModConfigSpec.EnumValue<CustomContentPreference> customContentLastAnswer = b
                .comment("The last answer you gave the custom-content prompt, recorded whether or not",
                         "you ticked \"Remember decision\". Reused when a run reboards automatically",
                         "(immediate respawn), where there is no menu to ask from.",
                         "ASK means you have never answered. Managed automatically — not meant to be",
                         "edited by hand.")
                .defineEnum("lastAnswer", CustomContentPreference.ASK);
        b.pop();

        b.push("deathScreen");
        ModConfigSpec.IntValue deathScreenLastNps = b
                .comment("Internal: the player's most recent NPS (\"how likely to recommend\") answer, 0-10, or -1 if never answered. Used to decide when the death-screen donation page appears. Managed automatically.")
                .defineInRange("lastNpsScore", -1, -1, 10);
        ModConfigSpec.ConfigValue<List<? extends String>> deathFormAnsweredIds = b
                .comment("Ids of the death-screen feedback forms you have already answered at least once",
                         "(survey question ids, plus \"dungeontrain:modrec\" for the mod-recommendation page).",
                         "A form only offers its \"Don't ask me this again\" checkbox once it is in here.",
                         "Managed automatically — you can clear it by emptying this list.")
                .defineListAllowEmpty("answeredForms", () -> List.<String>of(), () -> "",
                        o -> o instanceof String);
        ModConfigSpec.ConfigValue<List<? extends String>> deathFormMutedIds = b
                .comment("Ids of the death-screen feedback forms you have asked not to see again. Muted forms",
                         "are skipped on the death screen; /feedback and /bug still offer every question.",
                         "Managed automatically — you can clear it by emptying this list.")
                .defineListAllowEmpty("mutedForms", () -> List.<String>of(), () -> "",
                        o -> o instanceof String);
        ModConfigSpec.BooleanValue npsRecommendedHigh = b
                .comment("Internal: true once you have answered the \"how likely to recommend\" question with 8-10.",
                         "Used to decide who is asked to nominate/vote for Dungeon Train in CurseForge's Mod of the Year. Managed automatically.")
                .define("npsRecommendedHigh", false);
        ModConfigSpec.BooleanValue motyNominated = b
                .comment("Internal: true once you have nominated (or said you already nominated) the Dungeon Train modpack for Modpack of the Year. Managed automatically.")
                .define("motyNominated", false);
        ModConfigSpec.BooleanValue motyVoted = b
                .comment("Internal: true once you have voted (or said you already voted) for the Dungeon Train modpack in Modpack of the Year. Managed automatically.")
                .define("motyVoted", false);
        ModConfigSpec.BooleanValue motyModNominated = b
                .comment("Internal: true once you have nominated (or said you already nominated) the Dungeon Train mod for Mod of the Year. Managed automatically.")
                .define("motyModNominated", false);
        ModConfigSpec.BooleanValue motyModVoted = b
                .comment("Internal: true once you have voted (or said you already voted) for the Dungeon Train mod in Mod of the Year. Managed automatically.")
                .define("motyModVoted", false);
        b.pop();

        b.push("contentFilter");
        ModConfigSpec.EnumValue<PoliticalFilter> politicalFilter = b
                .comment("Whether community books and player narratives flagged as politically sensitive are",
                         "filtered out of what you're served. ON hides them, OFF shows everything, UNSET means",
                         "you haven't been asked — which reads as ON for Chinese-language clients (who are the",
                         "ones offered the choice) and OFF for everyone else. Set from the prompt on the title",
                         "screen, or the Political Filter row in Options > Dungeon Train.")
                .defineEnum("politicalFilter", PoliticalFilter.UNSET);
        b.pop();

        // The backup mode and per-version count moved to Dungeon Backup's own
        // config/dungeonbackup-client.toml (Options > Dungeon Train > Backups). Stale
        // backupMode/backupsPerVersion keys in an existing TOML are harmless leftovers.
        b.push("backups");
        ModConfigSpec.BooleanValue confirmBuildRestore = b
                .comment("Whether to ask first when the build server turns out to have lost builds you",
                         "uploaded. Off means they are simply sent back up from your local copy, privately,",
                         "which is what the next save of each one would have done anyway. On shows a card at",
                         "the title screen listing what is missing, including any build recoverable only from",
                         "a backup — which may be one you deleted on purpose.",
                         "Set from the Confirm build restores row in Options > Dungeon Train.")
                .define("confirmBuildRestore", false);
        b.pop();

        b.push("translations");
        ModConfigSpec.BooleanValue humanOnlyTranslations = b
                .comment("Show only translations a person wrote or reviewed. Dungeon Train text that is still",
                         "machine-translated and unreviewed in your language is shown in English instead.",
                         "Set from the person button on the Language screen.")
                .define("humanOnly", false);
        b.pop();

        b.push("configIntegrity");
        ModConfigSpec.ConfigValue<String> configDeviationAcknowledged = b
                .comment("Internal: the Dungeon Train config change you last chose to keep at the launch prompt,",
                         "recorded as a signature of exactly what had been changed. The prompt stays quiet while",
                         "the config still matches that, and asks again if you change something else. Empty = never",
                         "dismissed. Managed automatically — clear it by hand to be asked again.")
                .define("deviationAcknowledged", "");
        b.pop();

        b.push("connectionWarnings");
        ModConfigSpec.BooleanValue dpiBypassWarningOptedOut = b
                .comment("Internal: set when you dismiss the \"connection blocker detected\" notice for good.",
                         "That notice appears on the title screen when a DPI-bypass tool (zapret, GoodbyeDPI)",
                         "is running, because those tools can stop Dungeon Train reaching brennan.games. The",
                         "check is local — a look at running process names, nothing sent anywhere. Set this",
                         "back to false to be told again.")
                .define("dpiBypassWarningOptedOut", false);
        b.pop();

        b.push("books");
        ModConfigSpec.BooleanValue bookAuthorBurnChat = b
                .comment("Print a chat line crediting the author each time a Dungeon Train book burns",
                         "(\"The book by X burns\") — the books you read, throw away or drop on death all",
                         "catch fire, and this is the only place their writer is named after the fact.",
                         "Toggle in-game via Options > Dungeon Train, or the X menu -> Options. Off by default.")
                .define("authorBurnChat", false);
        ModConfigSpec.BooleanValue bookCopyButton = b
                .comment("Show a Copy button on the book-reading screen that puts the whole book (title, author",
                         "and every page) on the clipboard. A thank-you for supporters: it only appears for",
                         "players who have given $10 AUD or more, and only while this is on.",
                         "Toggle in-game via Options > Dungeon Train. Off by default.")
                .define("copyButton", false);
        b.pop();

        b.push("pets");
        ModConfigSpec.BooleanValue protectOwnPets = b
                .comment("Stop yourself hurting your own tamed animals (wolves, cats, parrots, horses and the like):",
                         "punches, sweeps and arrows pass them by. Explosions (TNT you lit) still hurt them, and",
                         "other players and mobs can still hurt them. Toggle in-game via Options > Dungeon Train > General. On by default.")
                .define("protectOwnPets", true);
        ModConfigSpec.BooleanValue trainCrawl = b
                .comment("On the train, jumping under a low ceiling or running at a low block can drop you into a crawl.",
                         "Turn it off to stay standing whenever you fit. Toggle in-game via Options > Dungeon Train > General. On by default.")
                .define("trainCrawl", true);
        ModConfigSpec.BooleanValue trainCrawlFixed = b
                .comment("The Train Crawl setting's third choice, FIXED, on trial: with trainCrawl on, starting a sprint",
                         "right beside a low gap in the train also crawls under it, from any side. Pick it in-game by clicking the",
                         "Train Crawl setting until it reads FIXED. Off by default.")
                .define("trainCrawlFixed", false);
        b.pop();

        b.push("tributeRoom");
        ModConfigSpec.BooleanValue tributeRoomShared = b
                .comment("Let other players find your tribute room on their trains. They never see what is in your chests.",
                         "Toggle in-game via Options > Dungeon Train > General. On by default.")
                .define("shareMyTributeRoom", true);
        ModConfigSpec.BooleanValue tributeRoomShareTold = b
                .comment("What the server was last told about the setting above. Kept by the game.")
                .define("shareMyTributeRoomTold", true);
        ModConfigSpec.ConfigValue<List<? extends String>> tributeRoomShareToldBy = b
                .comment("What the server was last told about the setting above, per account. Kept by the game.")
                .defineListAllowEmpty("shareMyTributeRoomToldBy", () -> List.<String>of(), () -> "",
                        o -> o instanceof String);
        b.pop();

        b.push("ragdoll");
        ModConfigSpec.BooleanValue ragdollKey = b
                .comment("Sable: Ragdolls' key that ragdolls yourself. Off by default: the key stays unassigned.",
                         "On assigns H (or keep your own key from Controls). Toggle in-game via Options > Dungeon Train > Mods.")
                .define("ragdollKey", false);
        b.pop();

        b.push("confirmations");
        ModConfigSpec.BooleanValue confirmCountdowns = b
                .comment("Make the red buttons that end your run or lose your items (Step off and die, Lose it all and board)",
                         "count down before they work. Toggle in-game via Options > Dungeon Train > General. On by default.")
                .define("countdowns", true);
        b.pop();

        b.push("updates");
        ModConfigSpec.BooleanValue updateNoticeChat = b
                .comment("Print a chat line when a new Dungeon Train version is released while you are playing,",
                         "with a link to what's new. Only real releases (a new minor or major version) are",
                         "announced, never the small automatic patch releases. Checks update.json on GitHub",
                         "every 10 minutes while you are in a world; nothing about you is sent. On by default.")
                .define("updateNoticeChat", true);
        ModConfigSpec.EnumValue<LoadingChangelogMode> loadingChangelog = b
                .comment("What the loading screen's story line shows. DEFAULT: the usual stories, then the same as ON once",
                         "every story has been shown twice. OFF: the usual stories. ON: what changed since the",
                         "version you last played on this computer, each change once, then the stories again. ONLY: the",
                         "changelog on every loading screen, never the stories. The changelog is the one the Versions",
                         "page downloads from GitHub at the title screen; without it the stories show.")
                .defineEnum("loadingChangelog", LoadingChangelogMode.DEFAULT);
        ModConfigSpec.BooleanValue loadingChangelogMoved = b
                .comment("Set by the game: loadingChangelog's old default, OFF, has been changed to DEFAULT once.")
                .define("loadingChangelogMoved", false);
        ModConfigSpec.IntValue loadingTextSpeed = b
                .comment("How fast stories and updates play on the loading screen, in percent of the normal speed.",
                         "The screen waits for the text to finish once the world is ready, so slower text can mean a",
                         "longer wait (Space skips it).")
                .defineInRange("loadingTextSpeedPercent", DEFAULT_LOADING_TEXT_SPEED, MIN_LOADING_TEXT_SPEED, MAX_LOADING_TEXT_SPEED);
        ModConfigSpec.BooleanValue eventReminders = b
                .comment("Event reminders: chat lines 24 hours, 12 hours, 1 hour and 10 minutes before a community event on",
                         "dungeon.training/update, and when it starts. Synced to the server, which skips you when",
                         "this is off. On by default.")
                .define("eventReminders", true);
        ModConfigSpec.BooleanValue lowMemoryNoticeChat = b
                .comment("Once per game session, show a notice on the title screen and one chat line when Minecraft",
                         "has been given less than 5 GB of memory on a computer with 8 GB or more, suggesting you",
                         "allocate 6 GB or more in your launcher. Nothing is sent anywhere. On by default.")
                .define("lowMemoryNoticeChat", true);
        ModConfigSpec.EnumValue<LowDiskWarningMode> lowDiskWarning = b
                .comment("Which warnings show when the drive holding the game is nearly full. ALL: a chat line and a",
                         "popup under 5 GB and again under 1 GB. CRITICAL_ONLY: only under 1 GB. POPUP_ONLY: the",
                         "popup without the chat line. OFF: nothing. A full drive can crash the game. Default ALL.")
                .defineEnum("lowDiskWarning", LowDiskWarningMode.ALL);
        ModConfigSpec.ConfigValue<String> javaRceWarningDismissedFor = b
                .comment("Legacy: moved to config/mcjavasafetycheck-client.toml (warningDismissedFor).",
                         "Dungeon Train hands this value over once and then empties it.")
                .define("javaRceWarningDismissedFor", "");
        b.pop();

        b.push("discord");
        ModConfigSpec.BooleanValue discordRichPresence = b
                .comment("Discord status: show \"Playing Dungeon Train\" and where you are (the Overworld, the Nether,",
                         "the End, or riding the train) on your Discord profile. Talks only to the Discord app",
                         "running on this computer; nothing is sent anywhere else. On by default; turn it off in Options → Account.")
                .define("richPresence", true);
        b.pop();

        b.push("dev");
        ModConfigSpec.BooleanValue devHud = b
                .comment("Development builds only: draw the developer read-out (version, carriage, difficulty,",
                         "time, travel) in the top-left corner in-game. Release builds never draw it.",
                         "Toggle in-game via Options > Dungeon Train > General. On by default.")
                .define("devHud", true);
        b.pop();

        b.push("advancements");
        ModConfigSpec.BooleanValue hideOtherAdvancementTabs = b
                .comment("Show only Dungeon Train's tabs on the advancements screen (L). Minecraft's own tabs and",
                         "every other mod's are hidden; their advancements are still earned and still pop up.",
                         "Toggle in-game via Options > Dungeon Train. On by default.")
                .define("hideOtherTabs", true);
        ModConfigSpec.BooleanValue hideOtherAdvancementCards = b
                .comment("Only advancements in Dungeon Train's tabs pop up a card when earned. Minecraft's own and",
                         "every other mod's are still earned and still announced in chat, just without the card.",
                         "Toggle in-game via Options > Dungeon Train. On by default.")
                .define("hideOtherCards", true);
        b.pop();

        b.push("perks");
        ModConfigSpec.ConfigValue<String> starLayout = b
                .comment("How the stars round The Engine are arranged when you look at your perks in 3D. Only",
                         "changes your own view; the perks are the same. Set in Options > Dungeon Train > Train",
                         "(shown where perks are on). " + String.join(" | ", STAR_LAYOUT_IDS) + ". Default bands.")
                .define("starLayout", STAR_LAYOUT_IDS.get(0), v -> v instanceof String str && STAR_LAYOUT_IDS.contains(str));
        ModConfigSpec.BooleanValue solidSkyEdge = b
                .comment("Draw the edge of the perk sky as one still white line instead of moving sparks, which is",
                         "faster. Only changes your own view. Set in Options > Dungeon Train > Train (shown where",
                         "perks are on). Off by default.")
                .define("solidSkyEdge", false);
        ModConfigSpec.BooleanValue archiveReverseStars = b
                .comment("The Archive Bot's Reverse One Point menu shows the constellation instead of tiles.",
                         "Remembered from the last one you picked there.")
                .define("archiveReverseStars", false);
        ModConfigSpec.ConfigValue<String> perkView = b
                .comment("How a cosmic apple shows your perks: sky | 3d | 2d. A copy: your perk file has the real choice.",
                         "Set in Options > Dungeon Train > Train (shown where perks are on), or with /perks <view>.")
                .define("view", "sky");
        ModConfigSpec.BooleanValue perkViewWaiting = b
                .comment("The view was picked with no world open, and is told to the next one you join.")
                .define("viewWaiting", false);
        ModConfigSpec.BooleanValue fasterSky = b
                .comment("Draw the perk sky with less work: its edge moves 20 times a second instead of every frame.",
                         "Only changes your own view. Set in Options > Dungeon Train > Performance (shown where perks",
                         "are on). Off by default.")
                .define("fasterSky", false);
        ModConfigSpec.BooleanValue fasterSkyOffer = b
                .comment("Offer fasterSky in chat when the perk sky slows your game. The offer's No thanks button turns",
                         "this off. On by default.")
                .define("fasterSkyOffer", true);
        ModConfigSpec.ConfigValue<String> perkEffects = b
                .comment("How your perks show among your effects: one (the one Perks effect), each (one effect per",
                         "perk, its item icon, name and rank) or few (one per perk until you have "
                             + PerkEffectsView.COLLAPSE_AT + ", then the one",
                         "Perks effect). Only changes your own view. Set in Options > Dungeon Train > Train (shown",
                         "where perks are on). Default few.")
                .define("perkEffects", PerkEffectsView.DEFAULT,
                        v -> v instanceof String str && PerkEffectsView.IDS.contains(str));
        ModConfigSpec.ConfigValue<String> editorSettings = b
                .comment("Your editor Settings choices (Editor Menus, Welcome Panel, Frame, Redstone and the rest), kept",
                         "here so they follow you into every world. Written by the game as you change them in the",
                         "editor's Settings; empty until you have opened an editor world. Leave it to the game.")
                .define("editorSettings", "", v -> v instanceof String);
        ModConfigSpec.BooleanValue perkEffectsEach = b
                .comment("Replaced by perkEffects. True here still means each while perkEffects is the default;",
                         "changing perkEffects in game clears it.")
                .define("perkEffectsEach", DEFAULT_PERK_EFFECTS_EACH);
        b.pop();

        b.push("run");
        ModConfigSpec.ConfigValue<String> newRunDifficulty = b
                .comment("The difficulty every new world starts on: the title screen's New World, the reboard",
                         "after a death, and Minecraft's own Create New World screen. Each difficulty is its own",
                         "profile (gear, Ender Chest, advancements, advancement stats). Remembered from the last",
                         "difficulty you chose; changeable in Options > Dungeon Train > General.",
                         "peaceful | easy | normal | hard. Empty = not chosen yet: the reboard keeps the dying",
                         "world's difficulty (and remembers it), everything else starts on normal.")
                .define("newRunDifficulty", "", v -> v instanceof String str
                        && (str.isEmpty() || Difficulty.byName(str) != null));
        b.pop();

        return new Holder(allScale, worldspaceChannel, hudChannel, developerPopupShownBefore, developerPopupOptedOut, freePlayConfirmOptedOut,
                tributeLeaveConfirmOptedOut,
                stashScreenOptedOut,
                ownBookBoostConfirmOptedOut, devConsentGranted, devConsentGrantSession, devConsentLastMsgToDev,
                rideSnapshotsEnabled, rideSnapshotIntervalSeconds, rideSnapshotMaxStored, rideSnapshotChatLog,
                rideSnapshotMinFps, rideSnapshotMinTps,
                rideSnapshotDiskOffload, rideSnapshotFlushMinFps, rideSnapshotFlushMinTps, rideSnapshotMaxOnDisk,
                rideSnapshotMaxResolution,
                upsideDownHideDistantHorizons, upsideDownDistantHorizonsMargin,
                portalRoomHideDistantHorizons,
                chuncksHideDistantHorizons, spheresHideDistantHorizons, stacksHideDistantHorizons,
                sunkAtticHideDistantHorizons,
                voidBandsDistantHorizonsMargin, distantHorizonsPerformance, distantHorizonsPerformanceState,
                framerateThrottleEnabled, framerateThrottleFps, afkPauseEnabled, trainEngineVolume, windVolume, windScreenEffects, skyboxPunchEnabled, skyboxBlocksOn, portalCrossingFade, portalRoomSurfaceCoordinates, portalTwinSealCulling, shaderCrossingLift, shaderCrossfade, scribbleColorPickerVisible, scribbleFileButtonsVisible, scribbleInsertPageButtonVisible, betterXSuppressStartupScreens, cinematicHotkeyEnabled, deathRecordingEnabled, creativeShiftClickToHotbar,
                creativeModBlockTabs, creativeModBlocksInSearch, betterNetherTabs, jeiEnabled, deleteWorldOnReboard,
                builderTilesPerRow,
                menuRenderDistance,
                editorPlotLighting,
                sharedBooksRead, sharedBooksLanguages, sharedBooksGameLanguageWeight,
                deathScreenLastNps, deathFormAnsweredIds, deathFormMutedIds,
                npsRecommendedHigh, motyNominated, motyVoted, motyModNominated, motyModVoted,
                politicalFilter, contentMode, devChatEnabled, publicPosts, socialsOff, customContentPreference,
                customContentLastAnswer,
                configDeviationAcknowledged, dpiBypassWarningOptedOut, bookAuthorBurnChat, bookCopyButton, protectOwnPets, trainCrawl, trainCrawlFixed, tributeRoomShared, tributeRoomShareTold, tributeRoomShareToldBy, ragdollKey, confirmCountdowns, updateNoticeChat, loadingChangelog, loadingChangelogMoved, loadingTextSpeed, eventReminders,
                lowMemoryNoticeChat, lowDiskWarning, javaRceWarningDismissedFor, discordRichPresence, devHud, hideOtherAdvancementTabs, hideOtherAdvancementCards,
                starLayout, solidSkyEdge, archiveReverseStars, perkView, perkViewWaiting, fasterSky, fasterSkyOffer, perkEffects, editorSettings, perkEffectsEach,
                commandMenuSpace, templateBlocksMenuSpace, containerContentsMenuSpace, lootPercentMode,
                blockVariantMenuSpace,
                editorScreenTheme, placeholderCollision, waterBlockCollision,
                confirmBuildRestore, humanOnlyTranslations, newRunDifficulty);
    }

    /**
     * Client config loads early in the client lifecycle but isn't guaranteed
     * to be ready before the first frame draws (e.g. title-screen overlays
     * created during mod construction). Callers must guard reads through
     * the getters below; direct {@code SPEC.isLoaded()} use is fine for
     * write paths that should silently no-op pre-load.
     */
    public static boolean isLoaded() {
        return SPEC.isLoaded();
    }

    // ----- Effective getters: used by HUD overlays and world-space renderers.
    // Both fold the master multiplier in so callers don't have to. -----

    /** Effective scale for world-space UI: {@code worldspaceChannel * allScale}. */
    public static double getWorldspaceScale() {
        return getWorldspaceChannel() * getAllScale();
    }

    /** Effective scale for 2D HUD overlays: {@code hudChannel * allScale}. */
    public static double getHudScale() {
        return getHudChannel() * getAllScale();
    }

    // ----- Raw channel accessors: used by the Options menu so each slider
    // shows / mutates its own stored value without cross-channel coupling. -----

    public static double getAllScale() {
        return isLoaded() ? snapToTenth(ALL_SCALE.get()) : DEFAULT_ALL_SCALE;
    }

    public static double getWorldspaceChannel() {
        return isLoaded() ? snapToTenth(WORLDSPACE_CHANNEL.get()) : DEFAULT_WORLDSPACE_CHANNEL;
    }

    public static double getHudChannel() {
        return isLoaded() ? snapToTenth(HUD_CHANNEL.get()) : DEFAULT_HUD_CHANNEL;
    }

    public static void setAllScale(double value) {
        if (!isLoaded()) return;
        double snapped = snapToTenth(clamp(value));
        ALL_SCALE.set(snapped);
        ALL_SCALE.save();
    }

    public static void setWorldspaceChannel(double value) {
        if (!isLoaded()) return;
        double snapped = snapToTenth(clamp(value));
        WORLDSPACE_CHANNEL.set(snapped);
        WORLDSPACE_CHANNEL.save();
    }

    public static void setHudChannel(double value) {
        if (!isLoaded()) return;
        double snapped = snapToTenth(clamp(value));
        HUD_CHANNEL.set(snapped);
        HUD_CHANNEL.save();
    }

    private static double clamp(double value) {
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, value));
    }

    /**
     * Round to the nearest tenth so values are always multiples of {@link #STEP}
     * (0.1) — no 0.05/0.15/0.25/… lurking from float drift after repeated steps
     * or from a stale {@code dungeontrain-client.toml} written under an older
     * config schema. Read-side snapping ensures the menu and renderers never
     * see the in-between state; write-side snapping cleans up the file.
     */
    private static double snapToTenth(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    // ----- Developer welcome popup state -----

    /** Has the popup been shown at least once on this install? */
    public static boolean isDeveloperPopupShownBefore() {
        return isLoaded() && DEVELOPER_POPUP_SHOWN_BEFORE.get();
    }

    public static void setDeveloperPopupShownBefore(boolean value) {
        if (!isLoaded()) return;
        DEVELOPER_POPUP_SHOWN_BEFORE.set(value);
        DEVELOPER_POPUP_SHOWN_BEFORE.save();
    }

    /** Has the player permanently opted out of the popup? */
    public static boolean isDeveloperPopupOptedOut() {
        return isLoaded() && DEVELOPER_POPUP_OPTED_OUT.get();
    }

    public static void setDeveloperPopupOptedOut(boolean value) {
        if (!isLoaded()) return;
        DEVELOPER_POPUP_OPTED_OUT.set(value);
        DEVELOPER_POPUP_OPTED_OUT.save();
    }

    // ----- Free Play confirmation opt-out -----

    /** Has the player ticked "Don't show this again" on the Free Play confirmation? */
    public static boolean isFreePlayConfirmOptedOut() {
        return isLoaded() && FREE_PLAY_CONFIRM_OPTED_OUT.get();
    }

    public static void setFreePlayConfirmOptedOut(boolean value) {
        if (!isLoaded()) return;
        FREE_PLAY_CONFIRM_OPTED_OUT.set(value);
        FREE_PLAY_CONFIRM_OPTED_OUT.save();
    }

    // ----- Tribute room second confirmation opt-out (see client/menu/TributeLeaveConfirmScreen) -----

    /** Has the player ticked "Don't ask me this again" on the tribute room's second confirmation? */
    public static boolean isTributeLeaveConfirmOptedOut() {
        return isLoaded() && TRIBUTE_LEAVE_CONFIRM_OPTED_OUT.get();
    }

    public static void setTributeLeaveConfirmOptedOut(boolean value) {
        if (!isLoaded()) return;
        TRIBUTE_LEAVE_CONFIRM_OPTED_OUT.set(value);
        TRIBUTE_LEAVE_CONFIRM_OPTED_OUT.save();
    }

    // ----- Stash screen opt-out (see client/dungeonchest/TributeStashScreen) -----

    /** Has the player ticked "Don't ask again" on the stash screen? */
    public static boolean isStashScreenOptedOut() {
        return isLoaded() && STASH_SCREEN_OPTED_OUT.get();
    }

    public static void setStashScreenOptedOut(boolean value) {
        if (!isLoaded()) return;
        STASH_SCREEN_OPTED_OUT.set(value);
        STASH_SCREEN_OPTED_OUT.save();
    }

    // ----- Own-book boost confirmation opt-out (see client/BookBoostConfirm) -----

    /** Has the player ticked "Don't show this again" on the own-book boost confirmation? */
    public static boolean isOwnBookBoostConfirmOptedOut() {
        return isLoaded() && OWN_BOOK_BOOST_CONFIRM_OPTED_OUT.get();
    }

    public static void setOwnBookBoostConfirmOptedOut(boolean value) {
        if (!isLoaded()) return;
        OWN_BOOK_BOOST_CONFIRM_OPTED_OUT.set(value);
        OWN_BOOK_BOOST_CONFIRM_OPTED_OUT.save();
    }

    // ----- Config deviation prompt (see client/ConfigDeviationPromptHandler) -----

    /**
     * The deviation signature the player last chose to keep, or {@code ""} when they have never
     * dismissed the prompt. Compared against the CURRENT signature, so changing the config again
     * re-arms the prompt.
     */
    public static String getConfigDeviationAcknowledged() {
        return isLoaded() ? CONFIG_DEVIATION_ACKNOWLEDGED.get() : "";
    }

    /** Remember this exact deviation as "keep my changes". Pass {@code ""} to re-arm the prompt. */
    public static void setConfigDeviationAcknowledged(String signature) {
        if (!isLoaded()) return;
        if (CONFIG_DEVIATION_ACKNOWLEDGED.get().equals(signature)) return; // skip a needless TOML write
        CONFIG_DEVIATION_ACKNOWLEDGED.set(signature);
        CONFIG_DEVIATION_ACKNOWLEDGED.save();
    }

    // ----- DPI-bypass warning (see client/DpiBypassPromptHandler) -----

    /** Whether the player has told the DPI-bypass warning to stop appearing. */
    public static boolean isDpiBypassWarningOptedOut() {
        return isLoaded() && DPI_BYPASS_WARNING_OPTED_OUT.get();
    }

    /** Record "don't show again" (or clear it, to be warned once more next launch). */
    public static void setDpiBypassWarningOptedOut(boolean value) {
        if (!isLoaded()) return;
        if (DPI_BYPASS_WARNING_OPTED_OUT.get() == value) return; // skip a needless TOML write
        DPI_BYPASS_WARNING_OPTED_OUT.set(value);
        DPI_BYPASS_WARNING_OPTED_OUT.save();
    }

    // ----- Political content filter (see client/PoliticalFilterPrefs) -----

    /**
     * The player's RAW stored answer — {@code UNSET} when they have never been asked. Callers deciding
     * whether to actually filter want {@code PoliticalFilterPrefs.isEnabled()} instead, which resolves
     * {@code UNSET} against their client language. Reads {@code UNSET} before the config loads, which
     * is the same "not answered yet" the prompt keys off.
     */
    public static PoliticalFilter getPoliticalFilter() {
        return isLoaded() ? POLITICAL_FILTER.get() : PoliticalFilter.UNSET;
    }

    public static void setPoliticalFilter(PoliticalFilter value) {
        if (!isLoaded() || value == null) return;
        POLITICAL_FILTER.set(value);
        POLITICAL_FILTER.save();
    }

    // ----- Build restores (backup mode + retention live in Dungeon Backup: BackupSettings) -----

    /**
     * Whether the build-restore card is shown rather than the restore just running.
     *
     * <p>Falls back to {@code false} wherever the client spec is absent, which is the same answer as
     * the default: nowhere without a client spec has a title screen to show a card on.</p>
     */
    public static boolean isConfirmBuildRestore() {
        return isLoaded() && CONFIRM_BUILD_RESTORE.get();
    }

    public static void setConfirmBuildRestore(boolean value) {
        if (!isLoaded()) return;
        if (CONFIRM_BUILD_RESTORE.get() == value) return; // skip a needless TOML write
        CONFIRM_BUILD_RESTORE.set(value);
        CONFIRM_BUILD_RESTORE.save();
    }

    /**
     * Whether the player has asked for human translations only — machine-translated lines nobody
     * has reviewed fall back to English. {@code false} wherever the client spec is absent.
     */
    public static boolean isHumanOnlyTranslations() {
        return isLoaded() && HUMAN_ONLY_TRANSLATIONS.get();
    }

    public static void setHumanOnlyTranslations(boolean value) {
        if (!isLoaded()) return;
        if (HUMAN_ONLY_TRANSLATIONS.get() == value) return; // skip a needless TOML write
        HUMAN_ONLY_TRANSLATIONS.set(value);
        HUMAN_ONLY_TRANSLATIONS.save();
    }

    // ----- Developer-message consent state (see DevMessageConsentClient) -----

    /** Has the player ever accepted a Developer message (typed @Dev to a consent prompt)? */
    public static boolean isDevConsentGranted() {
        return isLoaded() && DEV_CONSENT_GRANTED.get();
    }

    /** Server session token (millis) consent was last granted in; {@code 0.0} if never. */
    public static double getDevConsentGrantSession() {
        return isLoaded() ? DEV_CONSENT_GRANT_SESSION.get() : 0.0;
    }

    /** Wall-clock millis of the player's last message to the dev; {@code 0.0} if never. */
    public static double getDevConsentLastMsgToDev() {
        return isLoaded() ? DEV_CONSENT_LAST_MSG_TO_DEV.get() : 0.0;
    }

    /** Persist the whole consent triple in one write (single {@code .save()}). No-op pre-load. */
    public static void setDevConsentState(boolean granted, double grantSession, double lastMsgToDevMs) {
        if (!isLoaded()) return;
        DEV_CONSENT_GRANTED.set(granted);
        DEV_CONSENT_GRANT_SESSION.set(grantSession);
        DEV_CONSENT_LAST_MSG_TO_DEV.set(lastMsgToDevMs);
        DEV_CONSENT_GRANTED.save();
    }

    /** The player's most recent NPS ("recommend") answer (0-10), or -1 if never answered. */
    public static int getLastNpsScore() {
        return isLoaded() ? DEATH_SCREEN_LAST_NPS.get() : -1;
    }

    /** Persist the player's latest NPS answer. Idempotent — skips the TOML write when unchanged. */
    public static void setLastNpsScore(int value) {
        if (!isLoaded()) return;
        int clamped = Math.max(-1, Math.min(10, value));
        if (DEATH_SCREEN_LAST_NPS.get() == clamped) return;
        DEATH_SCREEN_LAST_NPS.set(clamped);
        DEATH_SCREEN_LAST_NPS.save();
    }

    /** Sticky "has ever answered the NPS question with 8-10". False before the config loads. */
    public static boolean isNpsRecommendedHigh() {
        return isLoaded() && NPS_RECOMMENDED_HIGH.get();
    }

    /** Latch the sticky high-NPS flag. Idempotent — skips the TOML write when already set. */
    public static void markNpsRecommendedHigh() {
        setFlag(NPS_RECOMMENDED_HIGH);
    }

    /**
     * What the player has already done for Mod of the Year (or said they have), for
     * {@code client.moty.ModOfTheYear#nextAsk}. All false before the config loads.
     */
    public static ModOfTheYear.Done motyDone() {
        if (!isLoaded()) return new ModOfTheYear.Done(false, false, false, false);
        return new ModOfTheYear.Done(
                MOTY_NOMINATED.get(), MOTY_MOD_NOMINATED.get(), MOTY_VOTED.get(), MOTY_MOD_VOTED.get());
    }

    /** Record that {@code ask} is done, so it is never asked again. */
    public static void markMotyDone(ModOfTheYear.Ask ask) {
        setFlag(switch (ask) {
            case NOMINATE_MODPACK -> MOTY_NOMINATED;
            case NOMINATE_MOD -> MOTY_MOD_NOMINATED;
            case VOTE_MODPACK -> MOTY_VOTED;
            case VOTE_MOD -> MOTY_MOD_VOTED;
        });
    }

    private static void setFlag(ModConfigSpec.BooleanValue flag) {
        if (!isLoaded() || flag.get()) return;
        flag.set(true);
        flag.save();
    }

    /**
     * The death-screen forms this player has already answered at least once. Empty (never null)
     * before the config loads. Read once per death screen and held as a snapshot, so answering a
     * form doesn't grow its own opt-out checkbox halfway through the same death.
     */
    public static Set<String> answeredDeathForms() {
        return readIdList(DEATH_FORM_ANSWERED_IDS);
    }

    /** The death-screen forms the player has muted. Empty (never null) before the config loads. */
    public static Set<String> mutedDeathForms() {
        return readIdList(DEATH_FORM_MUTED_IDS);
    }

    /**
     * Record that this player has submitted the death-screen form with this id. Idempotent — skips
     * the TOML write when the id is already known. Returns true when it was newly added.
     */
    public static boolean markDeathFormAnswered(String id) {
        return addId(DEATH_FORM_ANSWERED_IDS, id);
    }

    /**
     * Mute or unmute a death-screen form. Written through immediately rather than on screen close,
     * so a player who ticks the box and quits straight from the death screen still gets their wish.
     * Returns true when the stored set changed.
     */
    public static boolean setDeathFormMuted(String id, boolean muted) {
        return muted ? addId(DEATH_FORM_MUTED_IDS, id) : removeId(DEATH_FORM_MUTED_IDS, id);
    }

    /** Shared reader for the two death-form id lists: blank / non-string entries are skipped. */
    private static Set<String> readIdList(ModConfigSpec.ConfigValue<List<? extends String>> value) {
        Set<String> out = new LinkedHashSet<>();
        if (!isLoaded()) return out;
        for (String s : value.get()) {
            if (s == null || s.isBlank()) continue;
            out.add(s.trim());
        }
        return out;
    }

    private static boolean addId(ModConfigSpec.ConfigValue<List<? extends String>> value, String id) {
        if (!isLoaded() || id == null || id.isBlank()) return false;
        Set<String> ids = readIdList(value);
        if (!ids.add(id.trim())) return false; // already recorded — no write
        value.set(new ArrayList<>(ids));
        value.save();
        return true;
    }

    private static boolean removeId(ModConfigSpec.ConfigValue<List<? extends String>> value, String id) {
        if (!isLoaded() || id == null || id.isBlank()) return false;
        Set<String> ids = readIdList(value);
        if (!ids.remove(id.trim())) return false; // not there — no write
        value.set(new ArrayList<>(ids));
        value.save();
        return true;
    }

    /**
     * Put every "you have seen this once already" client flag back to its first-run value: the
     * developer-popup, Free Play and tribute-room confirm opt-outs, and the last NPS
     * answer. Used by the Video Tools profile reset, whose whole job is making the mod behave as if
     * this install had never been played.
     *
     * <p>Deliberately narrow: display preferences the player tuned (snapshots, framerate, filters)
     * are choices, not progress, and are left alone. One {@code .save()} covers the whole TOML.</p>
     */
    /**
     * True when any first-run flag has moved off its fresh-install value — i.e. there is something
     * for {@link #resetFirstRunFlags} to do. Lets the reset screen say "nothing to reset" honestly.
     */
    public static boolean hasFirstRunFlagsSet() {
        if (!isLoaded()) return false;
        return DEVELOPER_POPUP_OPTED_OUT.get()
            || FREE_PLAY_CONFIRM_OPTED_OUT.get()
            || TRIBUTE_LEAVE_CONFIRM_OPTED_OUT.get()
            || STASH_SCREEN_OPTED_OUT.get()
            || DEATH_SCREEN_LAST_NPS.get() >= 0
            || !DEATH_FORM_ANSWERED_IDS.get().isEmpty()
            || !DEATH_FORM_MUTED_IDS.get().isEmpty()
            || NPS_RECOMMENDED_HIGH.get()
            || MOTY_NOMINATED.get()
            || MOTY_VOTED.get()
            || MOTY_MOD_NOMINATED.get()
            || MOTY_MOD_VOTED.get();
    }

    public static void resetFirstRunFlags() {
        if (!isLoaded()) return;
        DEVELOPER_POPUP_OPTED_OUT.set(false);
        FREE_PLAY_CONFIRM_OPTED_OUT.set(false);
        TRIBUTE_LEAVE_CONFIRM_OPTED_OUT.set(false);
        DEATH_SCREEN_LAST_NPS.set(-1);
        DEATH_FORM_ANSWERED_IDS.set(List.<String>of());
        DEATH_FORM_MUTED_IDS.set(List.<String>of());
        NPS_RECOMMENDED_HIGH.set(false);
        MOTY_NOMINATED.set(false);
        MOTY_VOTED.set(false);
        MOTY_MOD_NOMINATED.set(false);
        MOTY_MOD_VOTED.set(false);
        DEVELOPER_POPUP_OPTED_OUT.save();
    }

    // ----- Ride snapshots (third-person photos used as death-screen backgrounds) -----

    /** Capture + death-screen backdrops on? Defaults to {@code true} (also pre-load). */
    public static boolean isRideSnapshotsEnabled() {
        return !isLoaded() || RIDE_SNAPSHOTS_ENABLED.get();
    }

    /** Baseline seconds between scenic ride photos. */
    public static int getRideSnapshotIntervalSeconds() {
        return isLoaded() ? RIDE_SNAPSHOT_INTERVAL_SECONDS.get() : 30;
    }

    /** Max photos held in memory per run (oldest evicted first). */
    public static int getRideSnapshotMaxStored() {
        return isLoaded() ? RIDE_SNAPSHOT_MAX_STORED.get() : 12;
    }

    /** Log each ride photo to chat as it's taken? Toggled from the X menu → Options. */
    public static boolean isRideSnapshotChatLogEnabled() {
        return isLoaded() && RIDE_SNAPSHOT_CHAT_LOG.get();
    }

    public static void setRideSnapshotChatLog(boolean value) {
        if (!isLoaded()) return;
        RIDE_SNAPSHOT_CHAT_LOG.set(value);
        RIDE_SNAPSHOT_CHAT_LOG.save();
    }

    /**
     * Print "The book by X burns" in chat each time a Dungeon Train book catches fire? Off by
     * default. Toggled from Options &gt; Dungeon Train and the X menu &rarr; Options.
     *
     * <p>The burn itself is decided server-side, so the setter also pushes the new value over
     * {@link games.brennan.dungeontrain.net.BookAuthorChatSyncPacket} — see
     * {@link games.brennan.dungeontrain.client.BookAuthorChatSyncClient}.</p>
     */
    public static boolean isBookAuthorBurnChatEnabled() {
        return isLoaded() && BOOK_AUTHOR_BURN_CHAT.get();
    }

    /**
     * Has the player switched on the book screen's Copy button? Defaults to {@code false}. Only half the
     * gate: {@link games.brennan.dungeontrain.client.BookCopyButton} also needs
     * {@link games.brennan.dungeontrain.client.support.SupporterStatus#isSupporter()}.
     */
    public static boolean isBookCopyButtonEnabled() {
        return isLoaded() && BOOK_COPY_BUTTON.get();
    }

    /** Persist the Copy-button toggle. Idempotent: skips the TOML write when unchanged. */
    public static void setBookCopyButton(boolean value) {
        if (!isLoaded()) return;
        if (BOOK_COPY_BUTTON.get() == value) return;
        BOOK_COPY_BUTTON.set(value);
        BOOK_COPY_BUTTON.save();
    }

    public static void setBookAuthorBurnChat(boolean value) {
        if (!isLoaded()) return;
        BOOK_AUTHOR_BURN_CHAT.set(value);
        BOOK_AUTHOR_BURN_CHAT.save();
        BookAuthorChatSyncClient.syncNow();
    }

    /** Whether a new-release chat line may print mid-session. On by default. */
    /**
     * Are this player's own pets safe from their hits? On by default. Toggled from
     * Options &gt; Dungeon Train &gt; General.
     *
     * <p>The hit is decided server-side, so the setter also pushes the new value over
     * {@link games.brennan.dungeontrain.net.PetProtectionSyncPacket} — see
     * {@link PetProtectionSyncClient}. Unloaded reads as on, matching the server's default.</p>
     */
    public static boolean isProtectOwnPetsEnabled() {
        return !isLoaded() || PROTECT_OWN_PETS.get();
    }

    /** May other players meet this player's tribute rooms? Unloaded reads as on, the default. */
    public static boolean isTributeRoomShared() {
        return !isLoaded() || TRIBUTE_ROOM_SHARED.get();
    }

    public static void setTributeRoomShared(boolean value) {
        if (!isLoaded()) return;
        TRIBUTE_ROOM_SHARED.set(value);
        TRIBUTE_ROOM_SHARED.save();
        games.brennan.dungeontrain.client.TributeRoomShareClient.sync();
    }

    /** What the relay was last told about it. */
    public static boolean isTributeRoomShareTold() {
        return !isLoaded() || TRIBUTE_ROOM_SHARE_TOLD.get();
    }

    /** What the relay was last told, per account ({@code TributeRoomShareTold}); empty pre-load. */
    public static List<String> tributeRoomShareToldBy() {
        return isLoaded() ? List.copyOf(TRIBUTE_ROOM_SHARE_TOLD_BY.get()) : List.of();
    }

    public static void setTributeRoomShareToldBy(List<String> entries) {
        if (!isLoaded() || tributeRoomShareToldBy().equals(entries)) return;
        TRIBUTE_ROOM_SHARE_TOLD_BY.set(List.copyOf(entries));
        TRIBUTE_ROOM_SHARE_TOLD_BY.save();
    }

    /** Is Sable: Ragdolls' self-ragdoll key on? Off by default; unloaded reads as off. */
    public static boolean isRagdollKeyEnabled() {
        return isLoaded() && RAGDOLL_KEY.get();
    }

    public static void setRagdollKeyEnabled(boolean value) {
        if (!isLoaded()) return;
        RAGDOLL_KEY.set(value);
        RAGDOLL_KEY.save();
    }

    public static void setProtectOwnPets(boolean value) {
        if (!isLoaded()) return;
        PROTECT_OWN_PETS.set(value);
        PROTECT_OWN_PETS.save();
        PetProtectionSyncClient.syncNow();
    }

    /**
     * May low blocks on the train drop this player into a crawl? True for {@link TrainCrawlMode#ON}
     * and {@link TrainCrawlMode#FIXED}; off keeps them standing whenever they fit.
     */
    public static boolean isTrainCrawlEnabled() {
        return getTrainCrawlMode().crawls();
    }

    /**
     * This player's Train Crawl choice. ON by default. Saved as two switches so a choice made
     * before FIXED existed still reads as it was. Mirrored to the server by
     * {@link TrainCrawlSyncClient}. Unloaded reads as ON, matching the server's default.
     */
    public static TrainCrawlMode getTrainCrawlMode() {
        if (!isLoaded()) return TrainCrawlMode.ON;
        return TrainCrawlMode.of(TRAIN_CRAWL.get(), TRAIN_CRAWL_FIXED.get());
    }

    public static void setTrainCrawlMode(TrainCrawlMode mode) {
        if (!isLoaded() || mode == null) return;
        TRAIN_CRAWL.set(mode.crawls());
        TRAIN_CRAWL_FIXED.set(mode == TrainCrawlMode.FIXED);
        TRAIN_CRAWL.save();
        TrainCrawlSyncClient.syncNow();
    }

    /**
     * Do the red buttons of the "Step off the train?" and "Board a new train?" screens count down before
     * they work? On by default. Toggled from Options &gt; Dungeon Train &gt; General.
     */
    public static boolean isConfirmCountdowns() {
        return !isLoaded() || CONFIRM_COUNTDOWNS.get();
    }

    public static void setConfirmCountdowns(boolean value) {
        if (!isLoaded()) return;
        CONFIRM_COUNTDOWNS.set(value);
        CONFIRM_COUNTDOWNS.save();
    }

    public static boolean isUpdateNoticeChatEnabled() {
        return isLoaded() && UPDATE_NOTICE_CHAT.get();
    }

    public static void setUpdateNoticeChat(boolean value) {
        if (!isLoaded()) return;
        UPDATE_NOTICE_CHAT.set(value);
        UPDATE_NOTICE_CHAT.save();
    }

    /** What the loading screen's story line shows. Pre-load, {@link LoadingChangelogMode#OFF}. */
    public static LoadingChangelogMode getLoadingChangelogMode() {
        return isLoaded() ? LOADING_CHANGELOG.get() : LoadingChangelogMode.OFF;
    }

    public static void setLoadingChangelogMode(LoadingChangelogMode value) {
        if (!isLoaded() || value == null || LOADING_CHANGELOG.get() == value) return;
        LOADING_CHANGELOG.set(value);
        LOADING_CHANGELOG.save();
    }

    /** Range and default of {@link #getLoadingTextSpeedPercent()}. */
    public static final int MIN_LOADING_TEXT_SPEED = 50;
    public static final int MAX_LOADING_TEXT_SPEED = 300;
    public static final int DEFAULT_LOADING_TEXT_SPEED = 100;

    /** {@code percent} held to the range the loading text speed can have. */
    public static int clampLoadingTextSpeed(int percent) {
        return Math.max(MIN_LOADING_TEXT_SPEED, Math.min(MAX_LOADING_TEXT_SPEED, percent));
    }

    /** How fast the loading screen's stories and updates play, in percent; the default before the config loads. */
    public static int getLoadingTextSpeedPercent() {
        return isLoaded() ? clampLoadingTextSpeed(LOADING_TEXT_SPEED.get()) : DEFAULT_LOADING_TEXT_SPEED;
    }

    public static void setLoadingTextSpeedPercent(int percent) {
        if (!isLoaded()) return;
        int clamped = clampLoadingTextSpeed(percent);
        if (LOADING_TEXT_SPEED.get() == clamped) return;
        LOADING_TEXT_SPEED.set(clamped);
        LOADING_TEXT_SPEED.save();
    }

    /** Once per install: an OFF saved while OFF was the default becomes DEFAULT. No-op pre-load and after the first time. */
    public static void moveLoadingChangelogToDefault() {
        if (!isLoaded() || LOADING_CHANGELOG_MOVED.get()) return;
        setLoadingChangelogMode(LOADING_CHANGELOG.get().movedToDefault(false));
        LOADING_CHANGELOG_MOVED.set(true);
        LOADING_CHANGELOG_MOVED.save();
    }

    /**
     * The Event reminders switch (Options row): whether the server sends this player the community-event
     * countdown lines. Defaults on, including pre-load, so the countdown keeps reaching everyone who has
     * not opted out.
     */
    public static boolean isEventReminders() {
        return !isLoaded() || EVENT_REMINDERS.get();
    }

    /** Persist the Event reminders switch. Idempotent; no-op pre-load. */
    public static void setEventReminders(boolean value) {
        if (!isLoaded() || EVENT_REMINDERS.get() == value) return;
        EVENT_REMINDERS.set(value);
        EVENT_REMINDERS.save();
    }

    /**
     * The Discord status switch (Options row, Account tab): whether this client shows its game on the
     * player's Discord profile through the local Discord app. On by default, but off until the config has
     * loaded, so nothing reaches Discord before the player's own setting is known.
     */
    public static boolean isDiscordRichPresence() {
        return isLoaded() && DISCORD_RICH_PRESENCE.get();
    }

    /** Persist the Discord status switch. Idempotent; no-op pre-load. */
    public static void setDiscordRichPresence(boolean value) {
        if (!isLoaded() || DISCORD_RICH_PRESENCE.get() == value) return;
        DISCORD_RICH_PRESENCE.set(value);
        DISCORD_RICH_PRESENCE.save();
    }

    /**
     * Whether the advancements screen hides every tab outside the {@code dungeontrain} namespace. On
     * by default, pre-load included, so the screen never flashes the vanilla tabs before the config
     * loads. Read each time the screen is opened — see {@code AdvancementTabGate}.
     */
    public static boolean isHideOtherAdvancementTabs() {
        return !isLoaded() || HIDE_OTHER_ADVANCEMENT_TABS.get();
    }

    public static void setHideOtherAdvancementTabs(boolean value) {
        if (!isLoaded()) return;
        HIDE_OTHER_ADVANCEMENT_TABS.set(value);
        HIDE_OTHER_ADVANCEMENT_TABS.save();
    }

    /**
     * Whether advancements outside Dungeon Train's tabs skip the earned card (the chat line stays). On
     * by default, pre-load included. Read on every earn — see {@code AdvancementTabGate#shouldSuppressCard}.
     */
    public static boolean isHideOtherAdvancementCards() {
        return !isLoaded() || HIDE_OTHER_ADVANCEMENT_CARDS.get();
    }

    /** The 3D Engine Star's layout id (one of {@link #STAR_LAYOUT_IDS}); the default until the config loads. */
    public static String getStarLayout() {
        if (!isLoaded()) return STAR_LAYOUT_IDS.get(0);
        String id = STAR_LAYOUT.get();
        return STAR_LAYOUT_IDS.contains(id) ? id : STAR_LAYOUT_IDS.get(0);
    }

    /**
     * How perks show among the effects (a {@link PerkEffectsView} id); the default until the config loads. A player
     * who turned on the old per-perk switch and has not picked since still gets each.
     */
    public static String getPerkEffects() {
        if (!isLoaded()) return PerkEffectsView.DEFAULT;
        String id = PERK_EFFECTS.get();
        if (!PerkEffectsView.IDS.contains(id)) id = PerkEffectsView.DEFAULT;
        if (PerkEffectsView.DEFAULT.equals(id) && PERK_EFFECTS_EACH.get()) return PerkEffectsView.EACH;
        return id;
    }

    /**
     * The player's saved editor Settings choices as {@code EditorPrefs} text; empty until the config
     * loads or before anything was saved, which means "change nothing".
     */
    public static String getEditorSettings() {
        if (!isLoaded()) return "";
        String text = EDITOR_SETTINGS.get();
        return text == null ? "" : text;
    }

    /** Persist the editor Settings choices. Skips the TOML write when unchanged. */
    public static void setEditorSettings(String text) {
        if (!isLoaded() || text == null) return;
        if (text.equals(EDITOR_SETTINGS.get())) return;
        EDITOR_SETTINGS.set(text);
        EDITOR_SETTINGS.save();
    }

    /** Persist the perk-effects choice and retire the old switch. Skips the TOML write when unchanged. */
    public static void setPerkEffects(String id) {
        if (!isLoaded() || !PerkEffectsView.IDS.contains(id)) return;
        if (!id.equals(PERK_EFFECTS.get())) {
            PERK_EFFECTS.set(id);
            PERK_EFFECTS.save();
        }
        setCreativeFlag(PERK_EFFECTS_EACH, false);
    }

    /** The id of the view a cosmic apple shows, as far as this client knows ({@code client/PerkViewClient}). */
    public static String getPerkView() {
        return isLoaded() ? PERK_VIEW.get() : "sky";
    }

    /** Does the server still have to be told {@link #getPerkView()}? */
    public static boolean isPerkViewWaiting() {
        return isLoaded() && PERK_VIEW_WAITING.get();
    }

    public static void setPerkView(String id, boolean waiting) {
        if (!isLoaded()) return;
        PERK_VIEW.set(id);
        PERK_VIEW_WAITING.set(waiting);
        PERK_VIEW.save();
    }

    /** Is the perk sky's edge one still line (faster), not moving sparks? Off until the config loads. */
    public static boolean isSolidSkyEdge() {
        return isLoaded() && SOLID_SKY_EDGE.get();
    }

    /** Does the Archive Bot's Reverse One Point menu show the constellation, not tiles? Tiles until picked. */
    public static boolean isArchiveReverseStars() {
        return isLoaded() && ARCHIVE_REVERSE_STARS.get();
    }

    public static void setArchiveReverseStars(boolean value) {
        if (!isLoaded() || ARCHIVE_REVERSE_STARS.get() == value) return;
        ARCHIVE_REVERSE_STARS.set(value);
        ARCHIVE_REVERSE_STARS.save();
    }

    public static void setSolidSkyEdge(boolean value) {
        if (!isLoaded()) return;
        SOLID_SKY_EDGE.set(value);
        SOLID_SKY_EDGE.save();
    }

    /** The Distant Horizons performance choice; AUTO until the config loads. */
    public static DhPerformanceMode getDistantHorizonsPerformance() {
        return isLoaded() ? DISTANT_HORIZONS_PERFORMANCE.get() : DhPerformanceMode.AUTO;
    }

    /**
     * Sets the choice. Picking a value also forgets where AUTO had settled, so choosing AUTO again
     * measures this machine afresh.
     */
    public static void setDistantHorizonsPerformance(DhPerformanceMode mode) {
        if (!isLoaded() || mode == null) return;
        DISTANT_HORIZONS_PERFORMANCE.set(mode);
        DISTANT_HORIZONS_PERFORMANCE_STATE.set("");
        DISTANT_HORIZONS_PERFORMANCE.save();
    }

    /** Where AUTO settled, as {@code DhPerformanceController} wrote it; empty when it has not. */
    public static String getDistantHorizonsPerformanceState() {
        return isLoaded() ? DISTANT_HORIZONS_PERFORMANCE_STATE.get() : "";
    }

    public static void setDistantHorizonsPerformanceState(String state) {
        if (!isLoaded() || state == null || state.equals(DISTANT_HORIZONS_PERFORMANCE_STATE.get())) return;
        DISTANT_HORIZONS_PERFORMANCE_STATE.set(state);
        DISTANT_HORIZONS_PERFORMANCE_STATE.save();
    }

    /** Does the perk sky's edge creep in steps (faster), not every frame? Off until the config loads. */
    public static boolean isFasterSky() {
        return isLoaded() && FASTER_SKY.get();
    }

    public static void setFasterSky(boolean value) {
        if (!isLoaded()) return;
        FASTER_SKY.set(value);
        FASTER_SKY.save();
    }

    /** May chat offer {@link #isFasterSky() the faster sky}: it is off, and the player has not said no? */
    public static boolean mayOfferFasterSky() {
        return isLoaded() && !FASTER_SKY.get() && FASTER_SKY_OFFER.get();
    }

    /** The player said no thanks: never offer it again. */
    public static void stopOfferingFasterSky() {
        if (!isLoaded()) return;
        FASTER_SKY_OFFER.set(false);
        FASTER_SKY_OFFER.save();
    }

    public static void setStarLayout(String id) {
        if (!isLoaded() || !STAR_LAYOUT_IDS.contains(id)) return;
        STAR_LAYOUT.set(id);
        STAR_LAYOUT.save();
    }

    public static void setHideOtherAdvancementCards(boolean value) {
        if (!isLoaded()) return;
        HIDE_OTHER_ADVANCEMENT_CARDS.set(value);
        HIDE_OTHER_ADVANCEMENT_CARDS.save();
    }

    public static boolean isLowMemoryNoticeChatEnabled() {
        return isLoaded() && LOW_MEMORY_NOTICE_CHAT.get();
    }

    public static void setLowMemoryNoticeChat(boolean value) {
        if (!isLoaded()) return;
        LOW_MEMORY_NOTICE_CHAT.set(value);
        LOW_MEMORY_NOTICE_CHAT.save();
    }

    /** Which low-storage warnings show. Pre-load, {@link LowDiskWarningMode#ALL}. */
    public static LowDiskWarningMode getLowDiskWarningMode() {
        return isLoaded() ? LOW_DISK_WARNING.get() : LowDiskWarningMode.ALL;
    }

    public static void setLowDiskWarningMode(LowDiskWarningMode value) {
        if (!isLoaded() || value == null || LOW_DISK_WARNING.get() == value) return;
        LOW_DISK_WARNING.set(value);
        LOW_DISK_WARNING.save();
    }

    public static String getJavaRceWarningDismissedFor() {
        return isLoaded() ? JAVA_RCE_WARNING_DISMISSED_FOR.get() : "";
    }

    public static void setJavaRceWarningDismissedFor(String runtimeVersion) {
        if (!isLoaded()) return;
        JAVA_RCE_WARNING_DISMISSED_FOR.set(runtimeVersion);
        JAVA_RCE_WARNING_DISMISSED_FOR.save();
    }

    /** Whether a dev build draws its top-left developer read-out. On by default, and before the config loads. */
    public static boolean isDevHudEnabled() {
        return !isLoaded() || DEV_HUD.get();
    }

    public static void setDevHud(boolean value) {
        if (!isLoaded()) return;
        DEV_HUD.set(value);
        DEV_HUD.save();
    }

    /** Minimum client FPS required to take a ride photo; {@code 0} disables the FPS gate. */
    public static int getRideSnapshotMinFps() {
        return isLoaded() ? RIDE_SNAPSHOT_MIN_FPS.get() : 30;
    }

    /** Minimum (single-player) server TPS required to take a ride photo; {@code 0} disables the TPS gate. */
    public static int getRideSnapshotMinTps() {
        return isLoaded() ? RIDE_SNAPSHOT_MIN_TPS.get() : 18;
    }

    /**
     * Offload ride photos to disk to free memory during a run? Deliberately {@code false} until
     * the config is loaded — unlike {@link #isRideSnapshotsEnabled()} this must NOT default-on
     * pre-load, so nothing writes to disk before the retention caps are known.
     */
    public static boolean isRideSnapshotDiskOffloadEnabled() {
        return isLoaded() && RIDE_SNAPSHOT_DISK_OFFLOAD.get();
    }

    /** Minimum client FPS required to offload a photo to disk ("high" perf); {@code 0} disables the FPS gate. */
    public static int getRideSnapshotFlushMinFps() {
        return isLoaded() ? RIDE_SNAPSHOT_FLUSH_MIN_FPS.get() : 50;
    }

    /** Minimum (single-player) server TPS required to offload a photo to disk; {@code 0} disables the TPS gate. */
    public static int getRideSnapshotFlushMinTps() {
        return isLoaded() ? RIDE_SNAPSHOT_FLUSH_MIN_TPS.get() : 19;
    }

    /** Max photos retained per run across memory + disk; never less than the in-memory cap {@link #getRideSnapshotMaxStored()}. */
    public static int getRideSnapshotMaxOnDisk() {
        int floor = getRideSnapshotMaxStored();
        return Math.max(floor, isLoaded() ? RIDE_SNAPSHOT_MAX_ON_DISK.get() : 64);
    }

    /**
     * Ceiling (long-edge px) for ride-photo capture; {@code 0} = AUTO (the adaptive
     * DH+shaders/Fabulous logic in {@code RideSnapshotCapture}). A positive value caps the chosen edge.
     * Defaults to {@code 0} (AUTO) pre-load so behaviour matches the shipped adaptive default.
     */
    public static int getRideSnapshotMaxResolution() {
        return isLoaded() ? RIDE_SNAPSHOT_MAX_RESOLUTION.get() : 0;
    }

    /** Set the ride-photo resolution ceiling ({@code 0} = AUTO). Toggled from the X menu → Options; no-op pre-load. */
    public static void setRideSnapshotMaxResolution(int value) {
        if (!isLoaded()) return;
        RIDE_SNAPSHOT_MAX_RESOLUTION.set(value);
        RIDE_SNAPSHOT_MAX_RESOLUTION.save();
    }

    // ----- Idle framerate throttle (paused / unfocused / minimised) -----

    /**
     * Throttle the render framerate while idle? Defaults to {@code true}, but deliberately
     * {@code false} pre-load: {@link #isLoaded()} is already checked by the mixin, and defaulting
     * off here means a config that never loads simply leaves vanilla's behaviour alone.
     */
    public static boolean isFramerateThrottleEnabled() {
        return isLoaded() && FRAMERATE_THROTTLE_ENABLED.get();
    }

    /**
     * Open the pause menu when AFK is detected? Defaults to {@code true}; {@code false} pre-load so
     * a config that never loads leaves the game unpaused.
     */
    public static boolean isAfkPauseEnabled() {
        return isLoaded() && AFK_PAUSE_ENABLED.get();
    }

    /**
     * Persist the idle-throttle toggle. Idempotent: skips the {@code .save()} (a TOML write) when
     * the value is unchanged. Driven by {@code /framerate-throttle on|off}.
     */
    public static void setFramerateThrottleEnabled(boolean value) {
        if (!isLoaded()) return;
        if (FRAMERATE_THROTTLE_ENABLED.get() == value) return;
        FRAMERATE_THROTTLE_ENABLED.set(value);
        FRAMERATE_THROTTLE_ENABLED.save();
    }

    /** Framerate to cap to while idle. Only ever lowers the rate — see {@link FramerateThrottle#decide}. */
    public static int getFramerateThrottleFps() {
        return isLoaded() ? FRAMERATE_THROTTLE_FPS.get() : FramerateThrottle.DEFAULT_THROTTLE_FPS;
    }

    /** Persist the idle-throttle cap. Clamped to {@link FramerateThrottle}'s configurable range. */
    public static void setFramerateThrottleFps(int value) {
        if (!isLoaded()) return;
        int clamped = Math.max(FramerateThrottle.MIN_THROTTLE_FPS,
                Math.min(FramerateThrottle.MAX_THROTTLE_FPS, value));
        if (FRAMERATE_THROTTLE_FPS.get() == clamped) return;
        FRAMERATE_THROTTLE_FPS.set(clamped);
        FRAMERATE_THROTTLE_FPS.save();
    }

    // ----- Train engine volume (see client/sound/TrainEngineVolume) -----

    /**
     * How loud the train engine loop plays: {@code 0.0} (off) to {@code 1.0} (the computed curve,
     * unscaled). Multiplies what {@code TrainEngineSound} works out from the player's distance to the
     * nearest carriage.
     *
     * <p>Defaults to {@link #DEFAULT_TRAIN_ENGINE_VOLUME} ({@code 1.0}) <b>including pre-load</b>, and
     * that direction matters: {@code 0.0} is a real setting meaning silence, so a config that hasn't
     * loaded yet must read as full rather than accidentally muting the engine for the first ticks of a
     * world. The opposite fail-safe to {@link #isFramerateThrottleEnabled()}, for the same reason it is
     * the opposite there — a missing config should leave behaviour alone, and here "alone" is loud.</p>
     */
    public static double getTrainEngineVolume() {
        return isLoaded() ? snapToTenth(TRAIN_ENGINE_VOLUME.get()) : DEFAULT_TRAIN_ENGINE_VOLUME;
    }

    /**
     * Persist the engine volume, clamped and snapped to a tenth like the display scales.
     *
     * <p>Idempotent, and here that is load-bearing rather than tidiness: the vanilla-style slider on
     * the sound screen calls this continuously while it is dragged. Snapping to tenths bounds a whole
     * drag to eleven distinct values, and skipping the unchanged write bounds it to eleven TOML
     * writes.</p>
     */
    public static void setTrainEngineVolume(double value) {
        if (!isLoaded()) return;
        double snapped = snapToTenth(Math.max(MIN_TRAIN_ENGINE_VOLUME,
                Math.min(MAX_TRAIN_ENGINE_VOLUME, value)));
        if (TRAIN_ENGINE_VOLUME.get() == snapped) return;
        TRAIN_ENGINE_VOLUME.set(snapped);
        TRAIN_ENGINE_VOLUME.save();
        // "Sound Check" — the server can't see a client-config change, so tell it.
        // Loaded lazily here: this setter only ever runs on a client (the spec is a
        // CLIENT config), so a dedicated server never touches the client class.
        games.brennan.dungeontrain.client.sound.TrainVolumeAdvancement.onVolumeChanged();
    }

    // ----- Wind volume (see client/wind/WindSound) -----

    /**
     * How loud the train wind plays: {@code 0.0} (off) to {@code 1.0} (unscaled), multiplying both the breeze
     * and the gust layer. Full before the config loads, for the same reason as {@link #getTrainEngineVolume()}.
     */
    public static double getWindVolume() {
        return isLoaded() ? snapToTenth(WIND_VOLUME.get()) : DEFAULT_TRAIN_ENGINE_VOLUME;
    }

    /** Persist the wind volume, clamped and snapped to a tenth; skips unchanged writes (sliders call this live). */
    public static void setWindVolume(double value) {
        if (!isLoaded()) return;
        double snapped = snapToTenth(Math.max(MIN_TRAIN_ENGINE_VOLUME, Math.min(MAX_TRAIN_ENGINE_VOLUME, value)));
        if (WIND_VOLUME.get() == snapped) return;
        WIND_VOLUME.set(snapped);
        WIND_VOLUME.save();
    }

    // ----- Wind screen effects (see client/wind/WindFeelOverlay) -----

    /** Default and top tier of {@link #getWindScreenEffects()}. */
    public static final int DEFAULT_WIND_SCREEN_EFFECTS = 3;
    public static final int MAX_WIND_SCREEN_EFFECTS = 6;

    /**
     * How strongly the wind's on-screen effects draw: {@code 0} off, {@code 1} (faint) to
     * {@link #MAX_WIND_SCREEN_EFFECTS}; {@link #DEFAULT_WIND_SCREEN_EFFECTS} before the config loads.
     */
    public static int getWindScreenEffects() {
        if (!isLoaded()) return DEFAULT_WIND_SCREEN_EFFECTS;
        return Math.max(0, Math.min(MAX_WIND_SCREEN_EFFECTS, WIND_SCREEN_EFFECTS.get()));
    }

    /** Persist the wind screen-effects tier, clamped; skips unchanged writes (sliders call this live). */
    public static void setWindScreenEffects(int tier) {
        if (!isLoaded()) return;
        int clamped = Math.max(0, Math.min(MAX_WIND_SCREEN_EFFECTS, tier));
        if (WIND_SCREEN_EFFECTS.get() == clamped) return;
        WIND_SCREEN_EFFECTS.set(clamped);
        WIND_SCREEN_EFFECTS.save();
    }

    // ----- Delete old world on reboard (death-screen trash toggle) -----

    /**
     * Should Skybox Blocks punch a hole to the sky? Defaults to {@code true}, and to
     * {@code true} pre-load as well — the block is inert without it, so the safe
     * fallback is the effect being on.
     */
    public static boolean isSkyboxPunchEnabled() {
        return !isLoaded() || SKYBOX_PUNCH_ENABLED.get();
    }

    /**
     * Are Skybox Blocks there at all?
     *
     * <p>Off is the authoring escape hatch: they stop drawing and stop colliding together, because
     * an invisible wall you cannot walk through is worse than either on its own — the reason to hide
     * them is to get behind them.</p>
     *
     * <p>{@code true} pre-load and on a dedicated server, which is what makes turning them off a
     * client-side convenience rather than a change to the world: the server keeps its own answer,
     * and in single player that server is this process, so the walk-through is real.</p>
     */
    public static boolean areSkyboxBlocksOn() {
        return !isLoaded() || SKYBOX_BLOCKS_ON.get();
    }

    /** Persist the Skybox Blocks toggle. Idempotent: skips the TOML write when unchanged. */
    public static void setSkyboxBlocksOn(boolean value) {
        if (!isLoaded() || SKYBOX_BLOCKS_ON.get() == value) return;
        SKYBOX_BLOCKS_ON.set(value);
        SKYBOX_BLOCKS_ON.save();
    }

    /**
     * Should a portal corridor's lighting fade into a flat hold across its crossing? Defaults to
     * {@code true}, and to {@code true} pre-load as well, on the same rule as the flag above: the
     * effect is what stops the swap from popping, so the safe fallback while the TOML is still
     * loading is the effect being on.
     *
     * <p>Read once per lightmap rebuild by {@code LightTexturePortalCrossingMixin} — about 20 times
     * a second, which is why it is a plain flag read and not a listener.</p>
     */
    public static boolean isPortalCrossingFadeEnabled() {
        return !isLoaded() || PORTAL_CROSSING_FADE.get();
    }

    /**
     * Under a shader pack, draw the corridor lift as a screen-space pass too? Defaults to
     * {@code false}: packs that read the lightmap already show the lift, and doubling it is worse
     * than missing it. Read once per frame by {@code PostFogPass}.
     */
    public static boolean isShaderCrossingLiftEnabled() {
        return isLoaded() && SHADER_CROSSING_LIFT.get();
    }

    /**
     * Under a shader pack, render both worlds and blend while a band or carriage fades, rather than
     * cutting at the midpoint? Defaults to {@code true}, pre-load too — the fade is the intended
     * look. Read once per frame by {@code ShaderWorldCrossfade}.
     */
    public static boolean isShaderCrossfadeEnabled() {
        return !isLoaded() || SHADER_CROSSFADE.get();
    }

    /**
     * Show Scribble's colour-swatch grid on the book-writing screen? Defaults to {@code false}.
     *
     * <p>Note this reads {@code isLoaded() &&}, not the {@code !isLoaded() ||} form used by the
     * defaults-on flags above: the hidden default has to hold on the very first frame too, before
     * the client TOML is loaded, or the swatches would flash in on a fresh install.</p>
     *
     * <p>Read by {@link games.brennan.dungeontrain.client.ScribbleColorPickerToggle}. Inert
     * without the Scribble mod, which is a modpack companion rather than a dependency.</p>
     */
    public static boolean isScribbleColorPickerVisible() {
        return isLoaded() && SCRIBBLE_COLOR_PICKER_VISIBLE.get();
    }

    /**
     * Persist the Scribble colour-picker toggle. Idempotent: skips the {@code .save()} (a TOML
     * write) when the value is unchanged. Currently only reachable by editing the TOML; see ScribbleColorPickerToggle.SHOW_TOGGLE_BUTTON.
     */
    public static void setScribbleColorPickerVisible(boolean value) {
        if (!isLoaded()) return;
        if (SCRIBBLE_COLOR_PICKER_VISIBLE.get() == value) return;
        SCRIBBLE_COLOR_PICKER_VISIBLE.set(value);
        SCRIBBLE_COLOR_PICKER_VISIBLE.save();
    }

    /**
     * Keep Scribble's save-to-file / load-from-file buttons on the book screen? Defaults to
     * {@code false}; read by {@link games.brennan.dungeontrain.client.ScribbleBookButtonsToggle}.
     * Same {@code isLoaded() &&} form as {@link #isScribbleColorPickerVisible()}, so the hidden
     * default holds before the config file loads.
     */
    public static boolean isScribbleFileButtonsVisible() {
        return isLoaded() && SCRIBBLE_FILE_BUTTONS_VISIBLE.get();
    }

    /** Persist the file-buttons toggle. Idempotent: skips the TOML write when unchanged. */
    public static void setScribbleFileButtonsVisible(boolean value) {
        if (!isLoaded()) return;
        if (SCRIBBLE_FILE_BUTTONS_VISIBLE.get() == value) return;
        SCRIBBLE_FILE_BUTTONS_VISIBLE.set(value);
        SCRIBBLE_FILE_BUTTONS_VISIBLE.save();
    }

    /**
     * Keep Scribble's insert-page button on the book screen? Defaults to {@code false}; read by
     * {@link games.brennan.dungeontrain.client.ScribbleBookButtonsToggle}.
     */
    public static boolean isScribbleInsertPageButtonVisible() {
        return isLoaded() && SCRIBBLE_INSERT_PAGE_BUTTON_VISIBLE.get();
    }

    /** Persist the insert-page toggle. Idempotent: skips the TOML write when unchanged. */
    public static void setScribbleInsertPageButtonVisible(boolean value) {
        if (!isLoaded()) return;
        if (SCRIBBLE_INSERT_PAGE_BUTTON_VISIBLE.get() == value) return;
        SCRIBBLE_INSERT_PAGE_BUTTON_VISIBLE.set(value);
        SCRIBBLE_INSERT_PAGE_BUTTON_VISIBLE.save();
    }

    /**
     * Does the cinematographer hotkey replay the cinematic? Defaults to {@code true}, and to
     * {@code true} pre-load as well — the key doing nothing until the config lands would read as
     * a dead binding rather than as a setting.
     */
    public static boolean isCinematicHotkeyEnabled() {
        return !isLoaded() || CINEMATIC_HOTKEY_ENABLED.get();
    }

    /**
     * Is the death cinematic saved to a video ({@code client.live.deathrec.DeathRecorder})? Off by
     * default and pre-load: recording costs an always-running encoder, so it is strictly opt-in.
     */
    public static boolean isDeathRecordingEnabled() {
        return isLoaded() && DEATH_RECORDING_ENABLED.get();
    }

    /** Persist the death-recording toggle. Idempotent: skips the TOML write when unchanged. */
    public static void setDeathRecordingEnabled(boolean value) {
        if (!isLoaded()) return;
        if (DEATH_RECORDING_ENABLED.get() == value) return;
        DEATH_RECORDING_ENABLED.set(value);
        DEATH_RECORDING_ENABLED.save();
    }

    /** Persist the cinematic-hotkey toggle. Idempotent: skips the TOML write when unchanged. */
    public static void setCinematicHotkeyEnabled(boolean value) {
        if (!isLoaded()) return;
        if (CINEMATIC_HOTKEY_ENABLED.get() == value) return;
        CINEMATIC_HOTKEY_ENABLED.set(value);
        CINEMATIC_HOTKEY_ENABLED.save();
    }

    /**
     * Does a repeat shift-click in the creative menu send the stack to the hotbar? Defaults to
     * {@code true}, and to {@code true} pre-load as well — the creative menu can be open before
     * the config lands, and the feature silently missing reads worse than it being on.
     */
    public static boolean isCreativeShiftClickToHotbar() {
        return !isLoaded() || CREATIVE_SHIFT_CLICK_TO_HOTBAR.get();
    }

    /**
     * Are the biome mods' own creative tabs drawn? Defaults to
     * {@link #DEFAULT_CREATIVE_MOD_BLOCK_TABS}, pre-load included. Read when the tabs are built —
     * see {@code compat.DisabledModCreativeTabs}.
     */
    public static boolean isCreativeModBlockTabs() {
        return isLoaded() ? CREATIVE_MOD_BLOCK_TABS.get() : DEFAULT_CREATIVE_MOD_BLOCK_TABS;
    }

    /**
     * Are the contents of the biome mods' creative tabs listed in the creative search? Defaults to
     * {@link #DEFAULT_CREATIVE_MOD_BLOCKS_IN_SEARCH}, pre-load included. Independent of
     * {@link #isCreativeModBlockTabs()}.
     */
    public static boolean isCreativeModBlocksInSearch() {
        return isLoaded() ? CREATIVE_MOD_BLOCKS_IN_SEARCH.get() : DEFAULT_CREATIVE_MOD_BLOCKS_IN_SEARCH;
    }

    /** Persist the mod-tabs preference. Idempotent — skips the TOML write when unchanged. */
    public static void setCreativeModBlockTabs(boolean on) {
        setCreativeFlag(CREATIVE_MOD_BLOCK_TABS, on);
    }

    /**
     * Are BetterNether's creative tabs drawn, and their contents listed in the creative search? Defaults to
     * {@link #DEFAULT_BETTER_NETHER_TABS}, pre-load included. Independent of the two settings above.
     */
    public static boolean isBetterNetherTabs() {
        return isLoaded() ? BETTER_NETHER_TABS.get() : DEFAULT_BETTER_NETHER_TABS;
    }

    /** Persist the BetterNether-tabs preference. Idempotent — skips the TOML write when unchanged. */
    public static void setBetterNetherTabs(boolean on) {
        setCreativeFlag(BETTER_NETHER_TABS, on);
    }

    /** Persist the mod-blocks-in-search preference. Idempotent — skips the TOML write when unchanged. */
    public static void setCreativeModBlocksInSearch(boolean on) {
        setCreativeFlag(CREATIVE_MOD_BLOCKS_IN_SEARCH, on);
    }

    /**
     * Is Just Enough Items shown? Defaults to {@link #DEFAULT_JEI_ENABLED}, pre-load included. Read by
     * {@code compat.jei.JeiGate}, which hides JEI's overlays and recipe screens while this is off.
     */
    public static boolean isJeiEnabled() {
        return isLoaded() ? JEI_ENABLED.get() : DEFAULT_JEI_ENABLED;
    }

    /** Persist the JEI preference. Idempotent — skips the TOML write when unchanged. */
    public static void setJeiEnabled(boolean on) {
        setCreativeFlag(JEI_ENABLED, on);
    }

    private static void setCreativeFlag(ModConfigSpec.BooleanValue slot, boolean on) {
        if (!isLoaded()) return;
        if (slot.get() == on) return;
        slot.set(on);
        slot.save();
    }

    /**
     * Delete the old world's save when reboarding? Defaults to {@code true} (also pre-load) —
     * Dungeon Train is a new-world-per-run game, so abandoned run saves are cleaned up unless
     * the player opts out via the death screen's trash toggle. The delete path itself carries
     * a second guard: only auto-generated {@code "Dungeon Train <timestamp>"} saves are removed.
     */
    public static boolean isDeleteWorldOnReboard() {
        return !isLoaded() || DELETE_WORLD_ON_REBOARD.get();
    }

    /**
     * Persist the reboard-delete toggle. Idempotent: skips the {@code .save()} (a TOML write)
     * when the value is unchanged. Driven by the death screen's trash chip.
     */
    public static void setDeleteWorldOnReboard(boolean value) {
        if (!isLoaded()) return;
        if (DELETE_WORLD_ON_REBOARD.get() == value) return;
        DELETE_WORLD_ON_REBOARD.set(value);
        DELETE_WORLD_ON_REBOARD.save();
    }

    // ----- Train Builder Open screen: tiles per row -----

    /**
     * Tiles per row in the Open screen's template grid. Defaults to 3 — today's fixed count — both
     * before the config loads and when it never does, so a client with no config file draws the
     * grid it has always drawn.
     *
     * <p>The player's raw choice, which is not necessarily what is on screen: a narrow window or a
     * high GUI scale can hold fewer columns than this, and {@code BuilderTemplateGridLayout} clamps
     * to what fits. Storing the ask rather than the clamped result is deliberate — a count saturated
     * away by a small window comes back when the window grows again.</p>
     */
    public static int getBuilderTilesPerRow() {
        return isLoaded() ? BUILDER_TILES_PER_ROW.get() : 3;
    }

    /**
     * Persist the tiles-per-row choice. Idempotent — skips the TOML write when unchanged, because
     * this is driven by a button a player clicks repeatedly while watching the grid reflow.
     */
    public static void setBuilderTilesPerRow(int value) {
        if (!isLoaded()) return;
        int clamped = Math.max(2, Math.min(6, value));
        if (BUILDER_TILES_PER_ROW.get() == clamped) return;
        BUILDER_TILES_PER_ROW.set(clamped);
        BUILDER_TILES_PER_ROW.save();
    }

    // ----- Editor world-space menu render distance -----

    /**
     * How far the editor's world-space menus keep drawing, in blocks. Falls back to
     * {@link #DEFAULT_MENU_RENDER_DISTANCE} before the config loads and when it never does, so a
     * client with no config file behaves like one that has just accepted the default.
     *
     * <p>This is the cap that applies everywhere — in a template or between plots, in Auto or On.
     * Auto layers its own tighter in-template rule on top; whichever is smaller wins.</p>
     */
    public static int getMenuRenderDistance() {
        return isLoaded() ? MENU_RENDER_DISTANCE.get() : DEFAULT_MENU_RENDER_DISTANCE;
    }

    /**
     * Persist the menu render distance. Idempotent — skips the TOML write when unchanged, because
     * this is driven by a button the player clicks repeatedly while watching panels appear and
     * disappear around them.
     */
    public static void setMenuRenderDistance(int value) {
        if (!isLoaded()) return;
        int clamped = Math.max(MIN_MENU_RENDER_DISTANCE, Math.min(MAX_MENU_RENDER_DISTANCE, value));
        if (MENU_RENDER_DISTANCE.get() == clamped) return;
        MENU_RENDER_DISTANCE.set(clamped);
        MENU_RENDER_DISTANCE.save();
    }

    /**
     * The next value up from {@code current}, snapped to a multiple of
     * {@link #MENU_RENDER_DISTANCE_STEP}.
     *
     * <p>Snapping rather than plain addition so the numbers the player lands on read cleanly:
     * from the {@link #MIN_MENU_RENDER_DISTANCE} floor of 5 the first step goes to 8, then 16, 24,
     * and so on, instead of the 13 / 21 / 29 an offset-by-five ladder would give.</p>
     */
    public static int stepMenuRenderDistanceUp(int current) {
        int next = (current / MENU_RENDER_DISTANCE_STEP + 1) * MENU_RENDER_DISTANCE_STEP;
        return Math.min(MAX_MENU_RENDER_DISTANCE, next);
    }

    /** The next value down from {@code current}, snapped the same way, floored at the minimum. */
    public static int stepMenuRenderDistanceDown(int current) {
        int down = current % MENU_RENDER_DISTANCE_STEP == 0
            ? current - MENU_RENDER_DISTANCE_STEP
            : (current / MENU_RENDER_DISTANCE_STEP) * MENU_RENDER_DISTANCE_STEP;
        return Math.max(MIN_MENU_RENDER_DISTANCE, down);
    }

    // ----- Editor plot lighting -----

    /**
     * Whether a portal room on its editor plot is lit by its own Sky setting.
     *
     * <p>Defaults to {@link #DEFAULT_EDITOR_PLOT_LIGHTING} before the config loads and when it never
     * does, so a client with no config file behaves like one that has just accepted the default.</p>
     *
     * <p><b>The editor plot only.</b> A live dimensional carriage and a {@code /dt portal test}
     * session are lit by the room's Sky whatever this says — the room's lighting is a property of
     * the room, and this is a preference about looking at it while you build. The server sends the
     * plot's box either way and the flag on {@code PortalRoomSkyPacket} is what separates the
     * two.</p>
     */
    public static boolean isEditorPlotLighting() {
        return isLoaded() ? EDITOR_PLOT_LIGHTING.get() : DEFAULT_EDITOR_PLOT_LIGHTING;
    }

    /**
     * Whether the debug screen reports a surface Y while the camera is inside a dimensional carriage.
     *
     * <p>Defaults to {@link #DEFAULT_PORTAL_ROOM_SURFACE_COORDINATES} before the config loads and
     * when it never does, so a client with no config file behaves like one that has just accepted the
     * default. Read per frame through {@code ClientPortalRoomDepth.shiftAt}, so switching it takes
     * effect immediately and with nothing re-sent from the server.</p>
     */
    public static boolean isPortalRoomSurfaceCoordinates() {
        return isLoaded() ? PORTAL_ROOM_SURFACE_COORDINATES.get()
            : DEFAULT_PORTAL_ROOM_SURFACE_COORDINATES;
    }

    /**
     * Whether the world beyond a twin's seal stops being drawn while the camera is inside one.
     *
     * <p>Defaults to {@link #DEFAULT_PORTAL_TWIN_SEAL_CULLING} before the config loads and when it
     * never does, so a client with no config file behaves like one that has just accepted the
     * default. Read once a frame through {@code ClientPortalSeal.beginFrame}, so switching it takes
     * effect on the next frame with nothing re-sent from the server.</p>
     */
    public static boolean isPortalTwinSealCulling() {
        return isLoaded() ? PORTAL_TWIN_SEAL_CULLING.get() : DEFAULT_PORTAL_TWIN_SEAL_CULLING;
    }

    /**
     * Whether WorldWeaver's title-screen popups (welcome / updates) and the online version check
     * behind them are skipped. Read by {@code WoverStartupScreensMixin}, which runs before any world
     * exists, so this is a per-install choice rather than a per-world one. {@code true} before the
     * config loads, matching the default.
     */
    public static boolean isBetterXStartupScreensSuppressed() {
        return !isLoaded() || BETTERX_SUPPRESS_STARTUP_SCREENS.get();
    }

    /** Persist the editor plot lighting preference. Idempotent — skips the TOML write when unchanged. */
    public static void setEditorPlotLighting(boolean on) {
        if (!isLoaded()) return;
        if (EDITOR_PLOT_LIGHTING.get() == on) return;
        EDITOR_PLOT_LIGHTING.set(on);
        EDITOR_PLOT_LIGHTING.save();
    }

    // ----- Content mode (Adult / Kid) — see ContentMode -----

    /**
     * Which tier of other-players' content this client accepts. Defaults to {@link ContentMode#ADULT},
     * including before the config loads.
     *
     * <p>Note this is the opposite of the fail-safe direction the SERVER mirror uses: there, an unknown
     * player reads as KID so a missing sync can never leak adult content. Here the value IS the local
     * setting rather than an assumption about a stranger — defaulting a pre-load read to KID would blink
     * the title-screen chat affordance off and back on during startup for every adult player.</p>
     */
    public static ContentMode getContentMode() {
        return isLoaded() ? CONTENT_MODE.get() : ContentMode.ADULT;
    }

    /** Convenience for the gate call sites: is this client in Kid mode? */
    public static boolean isKidMode() {
        return getContentMode().isKid();
    }

    /**
     * Persist the content mode. Idempotent — skips the TOML write when unchanged. Driven by the
     * first-launch consent card and by the Options row; no-op pre-load.
     */
    public static void setContentMode(ContentMode mode) {
        if (!isLoaded() || mode == null) return;
        if (CONTENT_MODE.get() == mode) return;
        CONTENT_MODE.set(mode);
        CONTENT_MODE.save();
    }

    /**
     * The Developer chat switch (consent card, Options row). A preference layered under the Kid rule:
     * {@code RelayChatClient.canConnect} and the inbound sync both still require Adult mode.
     * Defaults on, including pre-load, so an unanswered install behaves as before.
     */
    public static boolean isDevChatEnabled() {
        return !isLoaded() || DEV_CHAT_ENABLED.get();
    }

    /** Persist the Developer chat switch. Idempotent; no-op pre-load. */
    public static void setDevChatEnabled(boolean value) {
        if (!isLoaded() || DEV_CHAT_ENABLED.get() == value) return;
        DEV_CHAT_ENABLED.set(value);
        DEV_CHAT_ENABLED.save();
    }

    /**
     * The Public posts switch (consent card, Options row): whether this player's photos and deaths may be
     * posted to Discord and the socials. Defaults on, including pre-load, so an unanswered install behaves
     * as before; the consent card sets the per-mode default (off for Kid).
     */
    public static boolean isPublicPosts() {
        return !isLoaded() || PUBLIC_POSTS.get();
    }

    /** Persist the Public posts switch. Idempotent; no-op pre-load. */
    public static void setPublicPosts(boolean value) {
        if (!isLoaded() || PUBLIC_POSTS.get() == value) return;
        PUBLIC_POSTS.set(value);
        PUBLIC_POSTS.save();
    }

    /** The platform switches that are off ({@code SocialPlatform#key}); empty pre-load, like an untouched install. */
    public static List<String> socialsOff() {
        return isLoaded() ? List.copyOf(SOCIALS_OFF.get()) : List.of();
    }

    /** Persist the platform switches that are off. Idempotent; no-op pre-load. */
    public static void setSocialsOff(List<String> off) {
        if (!isLoaded() || socialsOff().equals(off)) return;
        SOCIALS_OFF.set(List.copyOf(off));
        SOCIALS_OFF.save();
    }

    // ----- Custom Train Editor content prompt (see CustomContentPromptClient) -----

    /**
     * This client's remembered answer to the custom-content prompt. Defaults to
     * {@link CustomContentPreference#DISABLE}, including before the config loads: Free Play is off
     * until the player turns it on, and a pre-load read must never turn it on for them.
     */
    public static CustomContentPreference getCustomContentPreference() {
        return isLoaded() ? CUSTOM_CONTENT_PREFERENCE.get() : CustomContentPreference.DISABLE;
    }

    /**
     * Persist the remembered answer. Idempotent — skips the TOML write when unchanged. Driven by
     * the prompt's "Remember decision" checkbox and by the Options row; no-op pre-load.
     */
    public static void setCustomContentPreference(CustomContentPreference preference) {
        if (!isLoaded() || preference == null) return;
        if (CUSTOM_CONTENT_PREFERENCE.get() == preference) return;
        CUSTOM_CONTENT_PREFERENCE.set(preference);
        CUSTOM_CONTENT_PREFERENCE.save();
    }

    /**
     * The difficulty the next new world starts on, or {@code null} when the player has never chosen
     * one (or pre-load). Null lets the reboard keep the dying world's difficulty, so a player who was
     * already playing Hard before this setting existed stays on Hard.
     */
    public static Difficulty getNewRunDifficultyOrNull() {
        if (!isLoaded()) return null;
        String raw = NEW_RUN_DIFFICULTY.get();
        return raw == null || raw.isEmpty() ? null : Difficulty.byName(raw);
    }

    /** {@link #getNewRunDifficultyOrNull()}, falling back to Normal — vanilla's own new-world default. */
    public static Difficulty getNewRunDifficulty() {
        Difficulty d = getNewRunDifficultyOrNull();
        return d != null ? d : Difficulty.NORMAL;
    }

    /**
     * Remember {@code difficulty} for every new world from here on. Written by the Options row, the
     * difficulty-change prompt (both answers), and any difficulty change that commits in a
     * singleplayer world. Idempotent; no-op pre-load.
     */
    public static void setNewRunDifficulty(Difficulty difficulty) {
        if (!isLoaded() || difficulty == null) return;
        String key = difficulty.getKey();
        if (key.equals(NEW_RUN_DIFFICULTY.get())) return;
        NEW_RUN_DIFFICULTY.set(key);
        NEW_RUN_DIFFICULTY.save();
    }

    /**
     * The last answer the player actually gave the prompt, recorded on every answer rather than
     * only on "Remember decision". {@link CustomContentPreference#ASK} means never answered.
     *
     * <p>Exists because the remembered <em>preference</em> can't serve this: it is only written
     * when the checkbox is ticked, so a player who answers each world individually has no recorded
     * answer at all — and the automatic reboard has no menu to ask from.</p>
     */
    public static CustomContentPreference getLastCustomContentAnswer() {
        return isLoaded() ? CUSTOM_CONTENT_LAST_ANSWER.get() : CustomContentPreference.ASK;
    }

    /** Record an answer. Idempotent; no-op pre-load. */
    public static void setLastCustomContentAnswer(CustomContentPreference answer) {
        if (!isLoaded() || answer == null) return;
        if (CUSTOM_CONTENT_LAST_ANSWER.get() == answer) return;
        CUSTOM_CONTENT_LAST_ANSWER.set(answer);
        CUSTOM_CONTENT_LAST_ANSWER.save();
    }

    // ----- Global client-side community-book read history (see SharedBookReadSyncClient / SharedBookReadMirror) -----

    /**
     * The relay pool ids of community books this player has read, parsed from the persisted string list.
     * Empty (never null) before the config loads or when nothing has been read. Non-numeric or non-positive
     * stored entries are skipped defensively (a hand-edited file can't crash the read path).
     */
    public static Set<Integer> readSharedIds() {
        Set<Integer> out = new LinkedHashSet<>();
        if (!isLoaded()) return out;
        for (String s : SHARED_BOOKS_READ.get()) {
            if (s == null) continue;
            try {
                int id = Integer.parseInt(s.trim());
                if (id > 0) out.add(id);
            } catch (NumberFormatException ignored) {
                // hand-edited / stale entry — skip, don't crash
            }
        }
        return out;
    }

    /** The extra reading languages, cleaned against {@code gameLocale}. Empty before the config loads. */
    public static List<ReadingLanguages.Entry> readingLanguages(String gameLocale) {
        if (!isLoaded()) return List.of();
        return ReadingLanguages.parseAll(SHARED_BOOKS_LANGUAGES.get(), gameLocale);
    }

    /** The game language's reading weight; the default before the config loads. */
    public static int gameLanguageWeight() {
        if (!isLoaded()) return ReadingLanguages.DEFAULT_WEIGHT;
        return SHARED_BOOKS_GAME_LANGUAGE_WEIGHT.get();
    }

    /** Persist the reading-language settings (cleaned by the caller). No-op pre-load. */
    public static void setReadingLanguages(int gameWeight, List<ReadingLanguages.Entry> extras) {
        if (!isLoaded()) return;
        List<String> stored = new ArrayList<>(extras.size());
        for (ReadingLanguages.Entry e : extras) stored.add(e.encode());
        SHARED_BOOKS_LANGUAGES.set(stored);
        SHARED_BOOKS_GAME_LANGUAGE_WEIGHT.set(ReadingLanguages.clampWeight(gameWeight));
        SHARED_BOOKS_LANGUAGES.save();
    }

    /**
     * Record that this player has read the community book with relay pool {@code id}, persisting it to
     * {@code dungeontrain-client.toml}. Idempotent — skips the TOML write when the id is already present.
     * No-op pre-load or for a non-positive id. Returns {@code true} when it was newly added.
     */
    public static boolean markSharedRead(int id) {
        if (!isLoaded() || id <= 0) return false;
        Set<Integer> ids = readSharedIds();
        if (!ids.add(id)) return false; // already recorded — no write
        List<String> stored = new ArrayList<>(ids.size());
        for (int v : ids) stored.add(Integer.toString(v));
        SHARED_BOOKS_READ.set(stored);
        SHARED_BOOKS_READ.save();
        return true;
    }

    // ----- Where each editor menu draws (see EditorMenuSpace) -----

    /**
     * Where the X command menu draws. Falls back to this menu's own shipped default pre-load —
     * these are read from the render thread, which can run before the client config is ready.
     */
    public static EditorMenuSpace getCommandMenuSpace() {
        return isLoaded() ? COMMAND_MENU_SPACE.get() : DEFAULT_COMMAND_MENU_SPACE;
    }

    /** Where the V (template blocks) menu draws. See {@link #getCommandMenuSpace()}. */
    public static EditorMenuSpace getTemplateBlocksMenuSpace() {
        return isLoaded() ? TEMPLATE_BLOCKS_MENU_SPACE.get() : DEFAULT_TEMPLATE_BLOCKS_MENU_SPACE;
    }

    /** Where the C (container contents) menu draws. See {@link #getCommandMenuSpace()}. */
    public static EditorMenuSpace getContainerContentsMenuSpace() {
        return isLoaded() ? CONTAINER_CONTENTS_MENU_SPACE.get() : DEFAULT_CONTAINER_CONTENTS_MENU_SPACE;
    }

    /** Where the Z (block variant) menu draws. See {@link #getCommandMenuSpace()}. */
    public static EditorMenuSpace getBlockVariantMenuSpace() {
        return isLoaded() ? BLOCK_VARIANT_MENU_SPACE.get() : DEFAULT_BLOCK_VARIANT_MENU_SPACE;
    }

    /** How the inventory-style editor X menu is painted. Pre-load, its shipped default. */
    public static EditorScreenTheme getEditorScreenTheme() {
        return isLoaded() ? EDITOR_SCREEN_THEME.get() : DEFAULT_EDITOR_SCREEN_THEME;
    }

    /**
     * How solid the block-variant editor's empty-cell markers are. Pre-load, and on a dedicated
     * server (which never loads the client config), {@link PlaceholderCollision#DEFAULT}.
     */
    public static PlaceholderCollision getPlaceholderCollision() {
        return isLoaded() ? PLACEHOLDER_COLLISION.get() : PlaceholderCollision.DEFAULT;
    }

    /** Persist the empty-marker collision mode. Idempotent: skips the TOML write when unchanged. */
    public static void setPlaceholderCollision(PlaceholderCollision value) {
        if (!isLoaded() || value == null) return;
        if (PLACEHOLDER_COLLISION.get() == value) return;
        PLACEHOLDER_COLLISION.set(value);
        PLACEHOLDER_COLLISION.save();
    }

    /**
     * How solid liquids are in the train editor ({@code EditorWaterBlocks} decides where that applies);
     * {@link PlaceholderCollision#AIR} is ordinary water. Pre-load, and on a dedicated server, the default.
     */
    public static PlaceholderCollision getWaterBlockCollision() {
        return isLoaded() ? WATER_BLOCK_COLLISION.get() : DEFAULT_WATER_BLOCK_COLLISION;
    }

    /** Persist the editor's water mode. Idempotent: skips the TOML write when unchanged. */
    public static void setWaterBlockCollision(PlaceholderCollision value) {
        if (!isLoaded() || value == null) return;
        if (WATER_BLOCK_COLLISION.get() == value) return;
        WATER_BLOCK_COLLISION.set(value);
        WATER_BLOCK_COLLISION.save();
    }

    /** Persist the editor screen's theme. Idempotent: skips the TOML write when unchanged. */
    public static void setEditorScreenTheme(EditorScreenTheme value) {
        if (!isLoaded() || value == null) return;
        if (EDITOR_SCREEN_THEME.get() == value) return;
        EDITOR_SCREEN_THEME.set(value);
        EDITOR_SCREEN_THEME.save();
    }

    /** Persist the Z menu's space. Idempotent: skips the TOML write when unchanged. */
    public static void setBlockVariantMenuSpace(EditorMenuSpace value) {
        setMenuSpace(BLOCK_VARIANT_MENU_SPACE, value);
    }

    /** Persist the X menu's space. Idempotent: skips the TOML write when unchanged. */
    public static void setCommandMenuSpace(EditorMenuSpace value) {
        setMenuSpace(COMMAND_MENU_SPACE, value);
    }

    /** Persist the V menu's space. Idempotent: skips the TOML write when unchanged. */
    public static void setTemplateBlocksMenuSpace(EditorMenuSpace value) {
        setMenuSpace(TEMPLATE_BLOCKS_MENU_SPACE, value);
    }

    /** Persist the C menu's space. Idempotent: skips the TOML write when unchanged. */
    public static void setContainerContentsMenuSpace(EditorMenuSpace value) {
        setMenuSpace(CONTAINER_CONTENTS_MENU_SPACE, value);
    }

    /** The C menu's % cell mode. Pre-load, {@link LootPercentMode#TIER}. */
    public static LootPercentMode getLootPercentMode() {
        return isLoaded() ? LOOT_PERCENT_MODE.get() : LootPercentMode.TIER;
    }

    /** Persist the C menu's % cell mode. Idempotent: skips the TOML write when unchanged. */
    public static void setLootPercentMode(LootPercentMode value) {
        if (!isLoaded() || value == null || LOOT_PERCENT_MODE.get() == value) return;
        LOOT_PERCENT_MODE.set(value);
        LOOT_PERCENT_MODE.save();
    }

    /** Shared body of the three setters above — the three differ only in which value they write. */
    private static void setMenuSpace(ModConfigSpec.EnumValue<EditorMenuSpace> slot, EditorMenuSpace value) {
        if (!isLoaded() || value == null) return;
        if (slot.get() == value) return;
        slot.set(value);
        slot.save();
    }

    private record Holder(
            ModConfigSpec.DoubleValue allScale,
            ModConfigSpec.DoubleValue worldspaceChannel,
            ModConfigSpec.DoubleValue hudChannel,
            ModConfigSpec.BooleanValue developerPopupShownBefore,
            ModConfigSpec.BooleanValue developerPopupOptedOut,
            ModConfigSpec.BooleanValue freePlayConfirmOptedOut,
            ModConfigSpec.BooleanValue tributeLeaveConfirmOptedOut,
            ModConfigSpec.BooleanValue stashScreenOptedOut,
            ModConfigSpec.BooleanValue ownBookBoostConfirmOptedOut,
            ModConfigSpec.BooleanValue devConsentGranted,
            ModConfigSpec.DoubleValue devConsentGrantSession,
            ModConfigSpec.DoubleValue devConsentLastMsgToDev,
            ModConfigSpec.BooleanValue rideSnapshotsEnabled,
            ModConfigSpec.IntValue rideSnapshotIntervalSeconds,
            ModConfigSpec.IntValue rideSnapshotMaxStored,
            ModConfigSpec.BooleanValue rideSnapshotChatLog,
            ModConfigSpec.IntValue rideSnapshotMinFps,
            ModConfigSpec.IntValue rideSnapshotMinTps,
            ModConfigSpec.BooleanValue rideSnapshotDiskOffload,
            ModConfigSpec.IntValue rideSnapshotFlushMinFps,
            ModConfigSpec.IntValue rideSnapshotFlushMinTps,
            ModConfigSpec.IntValue rideSnapshotMaxOnDisk,
            ModConfigSpec.IntValue rideSnapshotMaxResolution,
            ModConfigSpec.BooleanValue upsideDownHideDistantHorizons,
            ModConfigSpec.IntValue upsideDownDistantHorizonsMargin,
            ModConfigSpec.BooleanValue portalRoomHideDistantHorizons,
            ModConfigSpec.BooleanValue chuncksHideDistantHorizons,
            ModConfigSpec.BooleanValue spheresHideDistantHorizons,
            ModConfigSpec.BooleanValue stacksHideDistantHorizons,
            ModConfigSpec.BooleanValue sunkAtticHideDistantHorizons,
            ModConfigSpec.IntValue voidBandsDistantHorizonsMargin,
            ModConfigSpec.EnumValue<DhPerformanceMode> distantHorizonsPerformance,
            ModConfigSpec.ConfigValue<String> distantHorizonsPerformanceState,
            ModConfigSpec.BooleanValue framerateThrottleEnabled,
            ModConfigSpec.IntValue framerateThrottleFps,
            ModConfigSpec.BooleanValue afkPauseEnabled,
            ModConfigSpec.DoubleValue trainEngineVolume,
            ModConfigSpec.DoubleValue windVolume,
            ModConfigSpec.IntValue windScreenEffects,
            ModConfigSpec.BooleanValue skyboxPunchEnabled,
            ModConfigSpec.BooleanValue skyboxBlocksOn,
            ModConfigSpec.BooleanValue portalCrossingFade,
            ModConfigSpec.BooleanValue portalRoomSurfaceCoordinates,
            ModConfigSpec.BooleanValue portalTwinSealCulling,
            ModConfigSpec.BooleanValue shaderCrossingLift,
            ModConfigSpec.BooleanValue shaderCrossfade,
            ModConfigSpec.BooleanValue scribbleColorPickerVisible,
            ModConfigSpec.BooleanValue scribbleFileButtonsVisible,
            ModConfigSpec.BooleanValue scribbleInsertPageButtonVisible,
            ModConfigSpec.BooleanValue betterXSuppressStartupScreens,
            ModConfigSpec.BooleanValue cinematicHotkeyEnabled,
            ModConfigSpec.BooleanValue deathRecordingEnabled,
            ModConfigSpec.BooleanValue creativeShiftClickToHotbar,
            ModConfigSpec.BooleanValue creativeModBlockTabs,
            ModConfigSpec.BooleanValue creativeModBlocksInSearch,
            ModConfigSpec.BooleanValue betterNetherTabs,
            ModConfigSpec.BooleanValue jeiEnabled,
            ModConfigSpec.BooleanValue deleteWorldOnReboard,
            ModConfigSpec.IntValue builderTilesPerRow,
            ModConfigSpec.IntValue menuRenderDistance,
            ModConfigSpec.BooleanValue editorPlotLighting,
            ModConfigSpec.ConfigValue<List<? extends String>> sharedBooksRead,
            ModConfigSpec.ConfigValue<List<? extends String>> sharedBooksLanguages,
            ModConfigSpec.IntValue sharedBooksGameLanguageWeight,
            ModConfigSpec.IntValue deathScreenLastNps,
            ModConfigSpec.ConfigValue<List<? extends String>> deathFormAnsweredIds,
            ModConfigSpec.ConfigValue<List<? extends String>> deathFormMutedIds,
            ModConfigSpec.BooleanValue npsRecommendedHigh,
            ModConfigSpec.BooleanValue motyNominated,
            ModConfigSpec.BooleanValue motyVoted,
            ModConfigSpec.BooleanValue motyModNominated,
            ModConfigSpec.BooleanValue motyModVoted,
            ModConfigSpec.EnumValue<PoliticalFilter> politicalFilter,
            ModConfigSpec.EnumValue<ContentMode> contentMode,
            ModConfigSpec.BooleanValue devChatEnabled,
            ModConfigSpec.BooleanValue publicPosts,
            ModConfigSpec.ConfigValue<List<? extends String>> socialsOff,
            ModConfigSpec.EnumValue<CustomContentPreference> customContentPreference,
            ModConfigSpec.EnumValue<CustomContentPreference> customContentLastAnswer,
            ModConfigSpec.ConfigValue<String> configDeviationAcknowledged,
            ModConfigSpec.BooleanValue dpiBypassWarningOptedOut,
            ModConfigSpec.BooleanValue bookAuthorBurnChat,
            ModConfigSpec.BooleanValue bookCopyButton,
            ModConfigSpec.BooleanValue protectOwnPets,
            ModConfigSpec.BooleanValue trainCrawl,
            ModConfigSpec.BooleanValue trainCrawlFixed,
            ModConfigSpec.BooleanValue tributeRoomShared,
            ModConfigSpec.BooleanValue tributeRoomShareTold,
            ModConfigSpec.ConfigValue<List<? extends String>> tributeRoomShareToldBy,
            ModConfigSpec.BooleanValue ragdollKey,
            ModConfigSpec.BooleanValue confirmCountdowns,
            ModConfigSpec.BooleanValue updateNoticeChat,
            ModConfigSpec.EnumValue<LoadingChangelogMode> loadingChangelog,
            ModConfigSpec.BooleanValue loadingChangelogMoved,
            ModConfigSpec.IntValue loadingTextSpeed,
            ModConfigSpec.BooleanValue eventReminders,
            ModConfigSpec.BooleanValue lowMemoryNoticeChat,
            ModConfigSpec.EnumValue<LowDiskWarningMode> lowDiskWarning,
            ModConfigSpec.ConfigValue<String> javaRceWarningDismissedFor,
            ModConfigSpec.BooleanValue discordRichPresence,
            ModConfigSpec.BooleanValue devHud,
            ModConfigSpec.BooleanValue hideOtherAdvancementTabs,
            ModConfigSpec.BooleanValue hideOtherAdvancementCards,
            ModConfigSpec.ConfigValue<String> starLayout,
            ModConfigSpec.BooleanValue solidSkyEdge,
            ModConfigSpec.BooleanValue archiveReverseStars,
            ModConfigSpec.ConfigValue<String> perkView,
            ModConfigSpec.BooleanValue perkViewWaiting,
            ModConfigSpec.BooleanValue fasterSky,
            ModConfigSpec.BooleanValue fasterSkyOffer,
            ModConfigSpec.ConfigValue<String> perkEffects,
            ModConfigSpec.ConfigValue<String> editorSettings,
            ModConfigSpec.BooleanValue perkEffectsEach,
            ModConfigSpec.EnumValue<EditorMenuSpace> commandMenuSpace,
            ModConfigSpec.EnumValue<EditorMenuSpace> templateBlocksMenuSpace,
            ModConfigSpec.EnumValue<EditorMenuSpace> containerContentsMenuSpace,
            ModConfigSpec.EnumValue<LootPercentMode> lootPercentMode,
            ModConfigSpec.EnumValue<EditorMenuSpace> blockVariantMenuSpace,
            ModConfigSpec.EnumValue<EditorScreenTheme> editorScreenTheme,
            ModConfigSpec.EnumValue<PlaceholderCollision> placeholderCollision,
            ModConfigSpec.EnumValue<PlaceholderCollision> waterBlockCollision,
            ModConfigSpec.BooleanValue confirmBuildRestore,
            ModConfigSpec.BooleanValue humanOnlyTranslations,
            ModConfigSpec.ConfigValue<String> newRunDifficulty
    ) {}
}
