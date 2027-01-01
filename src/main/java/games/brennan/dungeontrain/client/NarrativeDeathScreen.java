package games.brennan.dungeontrain.client;

import games.brennan.dungeonperks.client.perks.draw.DeathScreenText;
import games.brennan.dungeonperks.client.perks.state.PerkClientLives;
import games.brennan.discordpresence.client.SurveyClientState;
import games.brennan.discordpresence.network.DPNetwork;
import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.discordpresence.survey.SurveyKeys;
import games.brennan.discordpresence.survey.SurveyRegistry;
import games.brennan.discordpresence.network.SurveySubmitPayload;
import games.brennan.dungeontrain.client.moty.ModOfTheYearPopupHandler;
import games.brennan.dungeontrain.client.nap.NapQuit;
import games.brennan.dungeontrain.client.nap.NapSky;
import games.brennan.dungeontrain.client.nap.NapSkyLives;
import games.brennan.dungeontrain.client.nap.NapSkyPainter;
import games.brennan.dungeontrain.client.nap.NapSkyStars;
import games.brennan.dungeontrain.narrative.LocaleOrdinalWords;
import games.brennan.dungeontrain.client.survey.KnownFeature;
import games.brennan.dungeontrain.client.survey.KnownFeatureDetector;
import games.brennan.dungeontrain.client.survey.KnownFeatureNotes;
import games.brennan.dungeontrain.client.analytics.UiAnalytics;
import games.brennan.dungeontrain.client.bugresponse.BugIssueClassifier;
import games.brennan.dungeontrain.narrative.PluralRules;
import games.brennan.dungeontrain.client.bugresponse.BugResponseCard;
import games.brennan.dungeontrain.client.version.compare.FullSemver;
import games.brennan.dungeontrain.client.version.compare.InstalledVersion;
import games.brennan.dungeontrain.client.version.compare.Platform;
import games.brennan.dungeontrain.client.version.compare.NewestRelease;
import games.brennan.dungeontrain.client.version.compare.UpdatePage;
import games.brennan.dungeontrain.client.version.compare.VersionCompareState;
import games.brennan.dungeontrain.client.links.OfficialLinks;
import games.brennan.dungeontrain.client.support.DevHours;
import games.brennan.dungeontrain.client.support.DonateCards;
import games.brennan.dungeontrain.client.support.DonateExperiment;
import games.brennan.dungeontrain.client.support.FundingGoals;
import games.brennan.dungeontrain.client.support.LastActive;
import games.brennan.dungeontrain.client.support.UpdateStats;
import games.brennan.dungeontrain.net.relay.DonationSummaryClient.Goal;
import games.brennan.dungeontrain.client.deathphotos.DeathPhoto;
import games.brennan.dungeontrain.client.deathphotos.DeathPhotoSet;
import games.brennan.dungeontrain.client.deathphotos.PhotoStripPage;
import games.brennan.dungeontrain.client.deathphotos.PhotoViewerOverlay;
import games.brennan.dungeontrain.client.deathpages.EchoPage;
import games.brennan.dungeontrain.client.live.deathpages.BroadcastPage;
import games.brennan.dungeontrain.client.live.deathpages.CrowdPage;
import games.brennan.dungeontrain.client.live.deathpages.LiveDeathChrome;
import games.brennan.dungeontrain.client.live.life.LiveLifeEvents;
import games.brennan.dungeontrain.client.live.life.LiveLifeStats;
import games.brennan.dungeontrain.client.support.RewardsLink;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.DeathNarrative;
import games.brennan.dungeontrain.net.relay.DonationSummaryClient;
import games.brennan.dungeontrain.net.DeathPhotoPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.RideGalleryPacket;
import games.brennan.dungeontrain.client.sound.TrainEngineSound;
import games.brennan.dungeontrain.client.snapshot.DeathBackgroundAssigner;
import games.brennan.dungeontrain.client.snapshot.DeathPhotoUploads;
import games.brennan.dungeontrain.client.live.DeathClipBackground;
import games.brennan.dungeontrain.client.live.LiveStreamController;
import games.brennan.dungeontrain.client.snapshot.DeathBackgroundPainter;
import games.brennan.dungeontrain.client.snapshot.RideGalleryScreen;
import games.brennan.dungeontrain.client.snapshot.RideSnapshot;
import games.brennan.dungeontrain.client.snapshot.RideSnapshotGallery;
import games.brennan.dungeontrain.client.snapshot.SnapshotTag;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.DeathStatsPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.resources.ResourceLocation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The paginated "the Dungeon Train asks" death screen — a guided, single-button
 * narrative the train tells about the passenger. Replaces the vanilla
 * {@code DeathScreen} on singleplayer DT worlds (see
 * {@link DeathScreenLayoutHandler}).
 *
 * <p>Pages, in order: <b>the fall</b> (this-life headline stats) → <b>the
 * broadcast</b> and <b>the crowd</b> (only on a life that went out on the Live Eye) → <b>the
 * deeds</b> (this-life combat + carried loadout) → <b>the cargo</b> (this-life
 * loot + advancements) → <b>all your lives</b> (cross-world lifetime totals) →
 * one page per unanswered feedback-survey question (driven by the bundled
 * Discord Presence survey, submitted through its public API) → <b>support the
 * line</b> (the donation ledger, flow-gated) → <b>the view from the line</b> (this run's
 * photos, when there are any) → <b>the platform</b> (Board anew
 * / Leave). A single centered
 * <i>Next Screen</i> advances; a bare back-arrow returns; <i>reboard</i> and
 * <i>leave the line</i> sit in the top corner throughout.</p>
 *
 * <p>Moving between pages plays a slow transition: the chrome + text + vignette
 * fade out over the held photo (fully revealing it), the bare photo holds for a
 * beat, then the next page's UI fades in while the photo dips to black and the
 * next one rises from black beneath it. Settled pages darken the vignette for
 * legibility; the bare-photo hold drops it entirely. A click or Space skips a
 * running fade. Driven by per-frame {@link #uiAlpha} + the photo dip
 * ({@link #photoBlack}/{@link #photoNew}) and a wall-clock timer.</p>
 *
 * <p>All per-run + lifetime numbers and the rolled narrative come from the
 * cached {@link DeathStatsPacket} ({@link DeathStatsCache}); the screen reads
 * it live each frame so a one-tick-late packet simply fills in. The survey
 * page set is rebuilt if the cached questions arrive after the screen opens.</p>
 *
 * <p><b>Nap mode</b> ({@link #afterNap}): after a nap is saved ({@code nap/NapService}) the same
 * screen shows "a life ongoing" first, then the feedback questions and the Contribute page, with Main Menu in place of
 * Board anew / Leave. It pauses the world, sends no death photos and no death-funnel analytics, and
 * leaves through {@code NapQuit#leaveNow}, which deletes the napped world.</p>
 */
public final class NarrativeDeathScreen extends Screen {

    private enum Kind { FALL, ECHO, BROADCAST, CROWD, DEEDS, GEAR, LIVES, SURVEY, BUG_RESPONSE, NOTE, DONATE, PHOTOS, PLATFORM, ONGOING }

    /** {@code slot} is which of its form's notes a NOTE page shows (see {@link #notes}); 0 elsewhere. */
    private record Page(Kind kind, SurveyQuestionPayload.Entry survey, int slot) {
        static Page of(Kind k) { return new Page(k, null, 0); }
        static Page survey(SurveyQuestionPayload.Entry e) { return new Page(Kind.SURVEY, e, 0); }
        static Page note(SurveyQuestionPayload.Entry e, int slot) { return new Page(Kind.NOTE, e, slot); }
    }

    private record Rect(int x, int y, int w, int h) {
        boolean has(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    /** A resolved advancement on the GEAR page: vanilla display data + its on-screen rect (for hover). */
    private record AdvIcon(ItemStack icon, Component title, Component description, AdvancementType type, Rect rect) {}

    // ---- Palette (ARGB) ----
    private static final int OVERLAY        = DeathScreenText.OVERLAY;
    // Dark-blue wash laid over the DONATE page's backdrop ONLY (translucent, so the ride photo
    // still shows) — a colder mood for the donation page without touching the other pages.
    private static final int DONATE_WASH    = 0x40081830;
    private static final int TILE_BG        = 0x14FFFFFF;
    private static final int TILE_BORDER    = 0x33D6C496;
    private static final int VALUE          = 0xFFE6D6B0;
    private static final int LABEL          = 0xFF9A8F74;
    private static final int QUESTION       = DeathScreenText.QUESTION;
    private static final int NARR           = DeathScreenText.NARR;
    private static final int KICKER         = DeathScreenText.KICKER;
    private static final int SUBLINE        = DeathScreenText.SUBLINE;
    private static final int RED            = 0xFFFF5555;
    private static final int SLOT_BG        = 0xFF211E1A;
    private static final int SLOT_LIGHT     = 0xFF3A352D;
    private static final int SLOT_DARK      = 0xFF100E0B;
    private static final int CHIP_RB_BORDER = 0xFF34503A;
    private static final int CHIP_RB_TEXT   = 0xFF7FAE84;
    // Shift held on reboard preserves the current game mode instead of forcing
    // Survival — blue instead of green signals "mode carries over".
    private static final int CHIP_RB_SHIFT_BORDER = 0xFF343A50;
    private static final int CHIP_RB_SHIFT_TEXT   = 0xFF7F84AE;
    private static final int CHIP_LV_BORDER = 0xFF2A2D33;
    private static final int CHIP_LV_TEXT   = 0xFF8A909A;
    // Shift-held "Quit Game" variant of the leave chip: darker bg, lighter border + text.
    private static final int CHIP_LV_QUIT_BG     = 0x99000000;
    private static final int CHIP_LV_QUIT_BORDER = 0xFF6A6F78;
    private static final int CHIP_LV_QUIT_TEXT   = 0xFFD8DCE2;
    private static final int CHIP_PH_BORDER = 0xFF5A5236;
    private static final int CHIP_PH_TEXT   = 0xFFC9B98A;
    private static final int BTN_BG         = 0xFF585B5E;
    private static final int BTN_LIGHT      = 0xFF76797D;
    private static final int BTN_DARK       = 0xFF1E1F21;
    private static final int BTN_TEXT       = 0xFFEAEAEA;
    // Shift-held "Quit Game" variant of the bevel button: darker bg, lighter bevel + text.
    private static final int BTN_QUIT_BG    = 0xFF3A3C3F;
    private static final int BTN_QUIT_LIGHT = 0xFF9CA0A6;
    private static final int BTN_QUIT_DARK  = 0xFF26272A;
    private static final int BTN_QUIT_TEXT  = 0xFFFFFFFF;
    private static final int BTN_PRI_BG     = 0xFF3C6B41;
    private static final int BTN_PRI_LIGHT  = 0xFF5C9162;
    // Shift held on "Board anew" preserves the current game mode instead of
    // forcing Survival — blue instead of green signals "mode carries over".
    private static final int BTN_PRI_SHIFT_BG    = 0xFF3C416B;
    private static final int BTN_PRI_SHIFT_LIGHT = 0xFF5C6291;
    // Update-to-latest (gold) and Modrinth (green) buttons: the bug-report card and the platform page.
    private static final int BTN_UPD_BG     = 0xFF7A6324;
    private static final int BTN_UPD_LIGHT  = 0xFFB0913C;
    private static final int BTN_MR_BG      = 0xFF1B7A4C;
    private static final int BTN_MR_LIGHT   = 0xFF2FB36F;
    // Red "Submit Bug" shortcut button (start page, beside Next Screen).
    private static final int BTN_BUG_BG     = 0xFF8B3A3A;
    private static final int BTN_BUG_LIGHT  = 0xFFB45C5C;
    private static final int BTN_BUG_TEXT   = 0xFFFFFFFF;
    // Faded-green "Bug Submitted" status variant: the primary-green bevel at ~80% alpha
    // (0xCC). drawBevel→fade() then scales by uiAlpha, so it lands at ~80% once settled.
    private static final int BTN_DONE_BG    = 0xCC3C6B41;
    private static final int BTN_DONE_LIGHT = 0xCC5C9162;
    private static final int BTN_DONE_DARK  = 0xCC1E1F21;
    private static final int BTN_DONE_TEXT  = 0xCCFFFFFF;
    // Dark-orange tint for the monthly-cost figure — signals money going OUT (a cost, not raised).
    private static final int COST           = 0xFFE07B39;
    // Ticked-off funding goals above the ledger grid: the primary green, muted so a line of past
    // wins reads as settled background rather than competing with the Contribute button.
    private static final int GOAL_DONE      = 0xFF6E9973;
    // A funded goal's figure — the blue of the shift-modified buttons, brightened for tile text.
    // Deliberately NOT the cost orange: this bill is settled, not one still being asked for.
    private static final int GOAL_MET       = 0xFF7B93D8;
    // The ✓ on a paid-off tile, and the progress bar along the bottom of the current goal's tile.
    private static final int GOAL_CHECK     = 0xFF6DBF7A;
    private static final int GOAL_BAR_FILL  = 0xFF5C9162;
    private static final int GOAL_BAR_TRACK = 0x33FFFFFF;
    private static final int SCORE_BG       = 0xFF1A1813;
    private static final int SCORE_BORDER   = 0xFF4A443C;
    private static final int SCORE_TEXT     = 0xFFCDBB95;

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final int MAX_CONTENT_W = 360;
    private static final int SLOT = 18;

    // DEEDS-page portrait of the befriended/killed PlayerMob, drawn beside the stat grid.
    private static final int PORTRAIT_W = 64;
    private static final int PORTRAIT_GUTTER = 8;
    private static final int PORTRAIT_RESERVE = PORTRAIT_W + PORTRAIT_GUTTER;
    /** Below this content width the portrait is skipped (grid stays full-width). */
    private static final int PORTRAIT_MIN_CONTENT_W = 260;

    // ---- Page-to-page transition ----
    // Each page change plays: fade the UI out over the held photo, hold the bare
    // photo, then fade the new UI in while the photo dips to black and rises back.
    private static final long T_FADE = 350L;       // length of each UI fade (out, then in)
    private static final long T_HOLD = 500L;       // bare-photo hold between the two fades
    private static final long T_DIP_DOWN = T_FADE;  // photo dims to black, synced with the UI fade-in
    private static final long T_DIP_UP   = 10_000L; // photo rises back in from black — a slow 10s reveal
    // uiAlpha at/above this counts as "settled": elements that can't take an
    // alpha tint (item icons, the comment box) only show once the page is settled.
    private static final float SETTLED = 0.95f;
    // Below this UI alpha the UI is skipped entirely (see render): Minecraft's font
    // renderer forces text with alpha < ~4/255 to fully opaque, so drawing it at ~0
    // alpha flashes it solid. Above this the lowest text alpha drawn is a safe ~5/255.
    private static final float UI_EPS = 0.02f;

    // The bug-report survey question (data-driven dp_surveys/bug_report.json): a multiple-choice
    // question whose non-"No" answers trigger client-side log collection + a BugReportLogsPacket.
    // The id and the collect-and-ship logic live in the shared {@link BugLogReporter} (also used
    // by the on-demand /bug + /feedback survey).
    private static final String BUG_REPORT_ID = BugLogReporter.BUG_REPORT_ID;
    /** NOTE pages after each question: one per note an answer can earn. */
    private static final int KNOWN_FEATURE_NOTE_PAGES = KnownFeatureDetector.MAX_NOTES;

    // Which death-screen forms this player has answered before, and which they have asked not to be
    // shown again. Read ONCE, at construction: buildPages() and the opt-out checkbox both consult
    // these, and init() re-runs on every rebuildWidgets(), so reading the live config instead would
    // make the current page vanish under the player the moment they tick the box — and would pop the
    // checkbox onto a form the moment it was answered, in the same death that first asked it.
    private final Set<String> answeredForms = ClientDisplayConfig.answeredDeathForms();
    // What was muted when this screen opened. buildPages() reads THIS one, so ticking the box
    // never pulls the page out from under the player mid-death.
    private final Set<String> deckMutedForms = ClientDisplayConfig.mutedDeathForms();
    // Live tick state for the checkbox, seeded from the same snapshot and toggled by clicks.
    private final Set<String> mutedForms = new HashSet<>(deckMutedForms);

    private final Map<String, Integer> scores = new HashMap<>();
    private final Map<String, String> comments = new HashMap<>();
    private final Set<String> submitted = new HashSet<>();

    private List<Page> pages = List.of();
    private int currentPage = 0;
    private int lastSurveyCount = -1;
    // Death-screen funnel analytics: the page whose dwell we're currently timing (a UiAnalytics
    // PAGE_* id, or null when nothing is open), its survey questionId (SURVEY pages only — the
    // screen has one page per question, so page="survey" alone can't tell them apart), and when it
    // opened. Fed to UiAnalytics on each page change (startTransition) and terminal exit — see
    // openPageAnalytics/leavePageAnalytics.
    private String openedPage = null;
    private String openedQuestionId = null;
    private long pageOpenedAtMs = 0L;
    /** "a life ongoing": how far a click has fast-forwarded the page's animation clock, in millis. */
    private long ongoingSkipMs = 0L;
    // Plea variants shown above the 2nd (and any later) survey question. The 1st question keeps the
    // calm "ledger" intro; the 2nd swaps to one of these urgent pleas, chosen at random per death
    // (see surveyIntro2Choice).
    private static final String[] SURVEY_INTRO_2_KEYS = {
            "gui.dungeontrain.death.narr.survey_intro_2_1",
            "gui.dungeontrain.death.narr.survey_intro_2_2",
            "gui.dungeontrain.death.narr.survey_intro_2_3",
            "gui.dungeontrain.death.narr.survey_intro_2_4",
            "gui.dungeontrain.death.narr.survey_intro_2_5",
            "gui.dungeontrain.death.narr.survey_intro_2_6",
            "gui.dungeontrain.death.narr.survey_intro_2_7",
    };
    // Index into SURVEY_INTRO_2_KEYS. Picked once, lazily, the first time a 2nd survey page renders —
    // deliberately NOT reset in init(), so it stays stable across paging / re-renders within one
    // death (a new death = new screen instance = fresh pick). -1 = not yet picked.
    private int surveyIntro2Choice = -1;
    private EditBox commentBox;
    /** Kept free as the survey comment box grows: the log notice appearing once an option is picked. */
    private static final int COMMENT_ROOM_SLACK = 12;
    // ---- Photo page (PHOTOS): this run's camera shots + ride photos, before the final page ----
    private final PhotoStripPage photoStrip = new PhotoStripPage();
    // Fullscreen view of one photo; while open it takes every click, key and wheel event.
    private final PhotoViewerOverlay photoViewer = new PhotoViewerOverlay();
    /** True only while {@link #openChild} swaps in a screen that returns here, so removed() keeps the engine fade. */
    private boolean openingChild;
    // Photo count the page set was built with — camera frames ride in the death packet, which can
    // land a tick after the screen opens, so tick() rebuilds when this goes stale.
    private int lastPhotoCount = -1;
    private boolean lastPhotoStats;
    // ---- Live Eye pages (BROADCAST, CROWD): only on a life that was broadcast at all ----
    // The life this death screen tells, fixed at construction: the server's new life id lands on
    // respawn, while the stream may still be running through these pages.
    private String liveLifeId = LiveLifeEvents.lifeForScreen();
    // Dev preview (LiveDeathPagesPreview): open on "the broadcast" instead of the fall.
    private boolean openOnLivePages = false;
    // Another player's last death, replayed on their tribute room's TV: the stats come from the saved
    // report, nothing is sent, answered or ended from here, and the run-end controls stay hidden.
    @Nullable
    private DeathStatsPacket reportOverride;
    private boolean foreign;
    private String foreignTitle = "";
    private final long diedAtMs = System.currentTimeMillis();
    private BroadcastPage broadcastPage;
    private CrowdPage crowdPage;
    private boolean opened = false;
    private boolean photoSent = false;
    private boolean gallerySent = false;

    // Transition state. transStartMs == 0 means "settled, nothing animating".
    private long transStartMs = 0L;
    private int pendingPage = -1;          // page to switch to once the fade-out ends
    private boolean swapped = false;       // page switch already applied this transition
    private boolean pendingInitialFade = false; // seed the opening fade-in on first frame
    private RideSnapshot fromShot, toShot; // held (old) photo, and the one we switch to
    // The pages fromShot/toShot belong to, and the page the recap opened on: a live streamer's death
    // clip (DeathClipBackground) loops behind the opening page in place of its photo.
    private int fromPage = -1, toPage = -1, openingPage = -1;
    private float uiAlpha = 0.0f;          // 0..1 — how present the chrome/text is this frame
    private float photoBlack = 0.0f;       // 0..1 — black fill laid over the photo (the dip)
    private boolean photoNew = false;      // show the incoming photo (true) vs the held one (false)
    // A skip during the UI fade hands the still-dark photo to a quick reveal
    // (fast-track) rather than the full T_DIP_UP or an instant snap.
    private long imgFinishMs = 0L;         // start of the fast image reveal (0 = none)
    private float imgFinishFrom = 0.0f;    // photoBlack when the fast reveal began
    // True only while the chrome is mid-fade (fade-out / hold / fade-in). The slow
    // image rise afterwards is NOT busy: a click then advances rather than skipping.
    private boolean uiBusy = false;
    // photoBlack a transition inherits at its start; if it's > 0 (advancing mid-rise)
    // the photo finishes rising in during the fade-out instead of snapping to full.
    private float dipStartBlack = 0.0f;
    private boolean initialRise = false;   // first open: the backdrop rises from full black, not a page switch

    // One ride photo per page, assigned up-front (unused-first) so pages don't
    // repeat a shot. Empty when the feature is off / no photos were captured.
    private static final RideSnapshot[] NO_BACKGROUNDS = new RideSnapshot[0];
    private RideSnapshot[] pageBackgrounds = NO_BACKGROUNDS;

    /** Renders the DEEDS-page befriended/killed PlayerMob portrait; cleared on removal. */
    private final DeathPortraitRenderer portrait = new DeathPortraitRenderer();
    /** The echo page, drawn with this screen's fade and bevels; its portrait is cleared on removal. */
    private EchoPage echoPage;
    /** Whether the deck was last built with an echo page (rebuilt when the packet's echo lands). */
    private boolean lastHasEcho;

    // Clickable regions, recomputed each render() and read by mouseClicked().
    private Rect reboardRect, leaveRect, continueRect, backRect, boardAnewRect, platformLeaveRect, fullscreenRect;
    // DONATE page: the in-body Contribute button (opens the Revolut donate link), the per-tile
    // hover-tooltip regions, and the scrollable supporter-name list state.
    private Rect donateRect;
    // Top-bar "$" chip — final (platform) page only, jumps to the donation page. It is what
    // keeps the ledger reachable on the deaths where donateInFlow gated the page out of the
    // normal flow.
    private Rect dollarRect;
    // Top-bar envelope chip — final (platform) page only, jumps to the first feedback question.
    // The way back in for someone who muted a form: the muted page still draws its (ticked)
    // "Don't ask me this again" row, so reaching it is also how it gets un-muted.
    private Rect envelopeRect;
    // Top-bar "✦" chip — final (platform) page of the tribute visit's own recap only: the perks
    // menu back on the TV (TributeTvVisit.showPerks), whose Next Screen starts the recap over.
    private Rect perksRect;
    // Ticks since the screen opened, for the respawn hold-off (see runEndReady).
    private int ticksOpen;
    /** Vanilla's death-screen button delay — one second before an exit control may fire. */
    private static final int RESPAWN_DELAY_TICKS = 20;
    // Whether the donation page appears in the normal Next-Screen flow this death (the gate). When
    // false it's skipped in-flow but still reachable via the top-bar "$" chip.
    private boolean donateInFlow;
    // When a page was opened via a top-bar chip ("$" or the envelope), the page index to return
    // to on Next Screen / back (-1 = none).
    private int chipReturnPage = -1;
    // True while the player is walking every survey question via the envelope chip (X/10, bugs,
    // suggestions — muted ones included). Not reset in init() for the same reason as
    // chipReturnPage: init() re-runs on every page swap.
    private boolean surveyTour;
    /**
     * A tile's hover region and the tooltip it shows. The tip is a resolved {@link Component}
     * rather than a key because some of them quote a figure ("244 updates in the last 30 days").
     */
    private record TileTip(Rect rect, Component tip) {}
    private final List<TileTip> donateTips = new ArrayList<>();
    // Smooth scroll: the wheel nudges donateScrollTarget; the drawn offset (donateScroll) eases
    // toward it each frame so the list glides rather than jumping a row per notch.
    private float donateScroll = 0f;        // current (eased) vertical offset (px) of the supporter list
    private float donateScrollTarget = 0f;  // where the wheel wants it
    private int donateListMaxScroll = 0;    // scroll clamp bound, set during drawDonate
    // This player's A/B arm for the donation page, resolved on first paint and then held: the
    // layout must not change under the cursor, and the telemetry must report one arm per visit.
    private DonateExperiment.Assignment donateAssignment = null;
    // The card pair actually drawn this visit: the assigned arm's own, or — in the rotating arm —
    // this death's rung of the cycle. Non-null once resolved, which is also the resolve-once latch.
    private DonateCards.Arm donatePair = null;
    private Rect donateListViewport;        // supporter-list scroll viewport (hover / scroll hit-test)
    private Rect photosRect;
    // Trash toggle left of the reboard chip: delete the old world's save on reboard?
    private Rect deleteWorldRect;
    /** The "Don't ask me this again" checkbox on an already-answered form page; null when absent. */
    private Rect dontShowRect;
    // Red "Submit Bug" shortcut (start page only); null when absent or shown as the
    // non-clickable green "Bug Submitted" status.
    private Rect bugReportRect;
    private Rect noteActionRect;            // a NOTE page's button (AI Policy, Key Binds, roadmap)
    /**
     * The notes each submitted answer earned ({@link KnownFeatureNotes#forAnswer}), by form id. A
     * NOTE page joins the flow once its form has a note in its slot; changing the answer clears them.
     */
    private final Map<String, List<KnownFeature>> notes = new HashMap<>();
    // Set when the bug page is opened via the shortcut, so the next Next Screen on that
    // page returns to the start page instead of advancing forward.
    private boolean returnToStartAfterBug = false;
    // The response shown on the bug page once a real bug has been submitted ("already fixed",
    // known multiplayer issue, lag tips, update nudge); null until then, and cleared when the
    // answer changes so the edited report gets a fresh response.
    private BugResponseCard bugCard;
    // Platform page: "Update to vX" beside Board anew, shown only while behind on this launcher.
    private Rect updateRect;
    private final List<Rect> scoreRects = new ArrayList<>();

    // ---- Cargo (GEAR) page: inline cargo icons + scrollable advancements row ----
    private int gearAdvScroll = 0;          // horizontal scroll offset (px) of the advancements row
    private int gearAdvMaxScroll = 0;       // scroll clamp bound, set during drawGear
    private int cargoRowY = -1;             // top y of row 1 (equipment + cargo icons), for tooltips
    private int cargoSx = -1;               // start x of the equipment slots, for tooltips
    private Rect containersRect, booksRect, writtenRect, tamedRect; // chest / book / written-book / tamed cargo-icon hover regions (tooltips)
    /** All-lives (LIVES) page icon-row hover regions + their tooltip keys, rebuilt each frame in {@link #drawLives}. */
    private record LifeStat(Rect rect, String tipKey) {}
    private final List<LifeStat> lifeStats = new ArrayList<>();
    /** Vanilla full-heart HUD sprite — the "hearts lost" icon (no heart item exists). */
    private static final ResourceLocation HEART_SPRITE = ResourceLocation.withDefaultNamespace("hud/heart/full");
    private Rect seeAllRect;                // "see all advancements" button
    private Rect advViewport;               // advancements scroll viewport (hover / scroll hit-test)
    private final List<AdvIcon> gearAdvIcons = new ArrayList<>();  // resolved this frame, for hover

    /** The napped world's save folder in nap mode ({@link #afterNap}); null on a death. */
    private String napLevelId = null;
    /** The tribute room farewell's ways out ({@link #afterTribute}); null otherwise. */
    private Runnable tributeLeaveTitle = null;
    private Runnable tributeLeaveQuit = null;
    /** The space under a page's kicker, now that the train rides in the top bar ({@link #drawTopTrain}). */
    private static final int TRAIN_GAP = 10;
    private static final int TOP_TRAIN_MARGIN = 14, TOP_TRAIN_MIN_W = 80;
    /** Halo behind the nap sky's text: rings out, each ring's alpha, and the eight directions. */
    private static final int HALO_RINGS = 3;
    /** Where every page starts (its kicker), and the gap kept above the footer's buttons when centring. */
    private static final int CONTENT_TOP_Y = 40, CENTRE_FOOT_Y = 40;
    /** How much lower the pages start for a streamer still on air, whose status line sits under the top bar. */
    private static final int LIVE_HUD_DROP = 3;
    /** Room between the bottom of the donation page's supporter list and the footer's buttons. */
    private static final int DONATE_LIST_FOOT_GAP = 8;
    private static final float[] HALO_ALPHA = {1.0f, 0.55f, 0.25f};
    private static final int[][] HALO_DIRS = {{-1, -1}, {0, -1}, {1, -1}, {-1, 0}, {1, 0}, {-1, 1}, {0, 1}, {1, 1}};
    /** Set once a nap-mode exit has started, so a second click can't leave twice. */
    private boolean napLeaving = false;
    /** The "a life ongoing" sky (nap mode), made once the lifetime stats arrive. */
    private NapSkyPainter napSky = null;
    /** The nap sky's band: from this far down the screen to this far above its bottom edge. */
    private static final int NAP_SKY_TOP = 44, NAP_SKY_BOTTOM_GAP = 34;
    /** The bottom question / answer line under the nap sky. */
    private static final int NAP_SKY_TEXT = 0xFFD8C79A;

    public NarrativeDeathScreen() {
        this(Component.translatable("gui.dungeontrain.death.narr.title"));
    }

    private NarrativeDeathScreen(Component title) {
        super(title);
        // The bug-report response and the platform page's Update button read the launcher
        // listings + changelog; start (or reuse) that fetch now so it has landed by then.
        VersionCompareState.ensureFetched();
    }

    /**
     * Another player's last death, as their tribute room's TV replays it: their saved stats, their
     * death message as the fall title, the story pages only — no survey, no donation, no Board anew,
     * nothing sent anywhere.
     */
    public static NarrativeDeathScreen foreignReport(DeathStatsPacket stats, String ownerName, String deathMessage) {
        NarrativeDeathScreen screen = new NarrativeDeathScreen();
        screen.reportOverride = stats;
        screen.foreign = true;
        screen.foreignTitle = deathMessage == null || deathMessage.isBlank() ? ownerName : deathMessage;
        return screen;
    }

    /** The stats this screen tells: a replayed report's, else this client's own last death. */
    @Nullable
    private DeathStatsPacket stats() {
        return reportOverride != null ? reportOverride : DeathStatsCache.get();
    }

    /**
     * The nap farewell: "a life ongoing", the feedback questions and the Contribute page, shown once the nap is saved
     * and before the player leaves {@code levelId} for the title screen.
     */
    public static NarrativeDeathScreen afterNap(String levelId) {
        NarrativeDeathScreen screen = new NarrativeDeathScreen(Component.translatable("gui.dungeontrain.nap.main_menu"));
        screen.napLevelId = levelId;
        return screen;
    }

    /**
     * The tribute room farewell: the feedback questions and the Contribute page, shown when the
     * player leaves the tribute room for the title screen, the way a nap's farewell is shown on
     * Save and Quit. No "a life ongoing": that run is over. Its way out is {@code leaveTitle}, or
     * {@code leaveQuit} with Shift held.
     */
    public static NarrativeDeathScreen afterTribute(Runnable leaveTitle, Runnable leaveQuit) {
        NarrativeDeathScreen screen = new NarrativeDeathScreen(Component.translatable("gui.dungeontrain.nap.main_menu"));
        screen.tributeLeaveTitle = leaveTitle;
        screen.tributeLeaveQuit = leaveQuit;
        return screen;
    }

    /** True for the nap farewell rather than a death. */
    private boolean nap() {
        return napLevelId != null;
    }

    /** True for the tribute room farewell ({@link #afterTribute}). */
    private boolean tributeFarewell() {
        return tributeLeaveTitle != null;
    }

    /** A leaving deck (nap or tribute room), not a death: questions, Contribute, then out. */
    private boolean farewell() {
        return nap() || tributeFarewell();
    }

    /**
     * Leave a farewell: the napped run (world deleted), or the tribute room through its own way out. To the title screen, or with Shift held
     * out to the desktop: render and click both poll {@link Screen#hasShiftDown()}, so the action
     * matches the drawn "Main Menu" / "Quit Game" label ({@link #napLeaveLabel}).
     */
    private void leaveNap() {
        if (napLeaving) return;
        napLeaving = true;
        if (tributeFarewell()) {
            (Screen.hasShiftDown() ? tributeLeaveQuit : tributeLeaveTitle).run();
            return;
        }
        NapQuit.leaveNow(napLevelId, Screen.hasShiftDown());
    }

    /** The nap farewell's way out: "Quit Game" while Shift is held, else "Main Menu". */
    private static Component napLeaveLabel() {
        return Component.translatable(Screen.hasShiftDown() ? "menu.quit" : "gui.dungeontrain.nap.main_menu");
    }

    /** Dev builds only: a death screen telling {@code lifeId}'s Live Eye pages, opened on "the broadcast". */
    public static NarrativeDeathScreen livePreview(String lifeId) {
        NarrativeDeathScreen screen = new NarrativeDeathScreen();
        screen.liveLifeId = lifeId;
        screen.openOnLivePages = true;
        return screen;
    }

    /** Dev preview: page to "the crowd" (true) or "the broadcast" (false). */
    public void previewLivePage(boolean crowd) {
        Kind want = crowd ? Kind.CROWD : Kind.BROADCAST;
        for (int i = 0; i < pages.size(); i++) {
            if (pages.get(i).kind() == want && i != currentPage) { startTransition(i); return; }
        }
    }

    /**
     * Dev preview: show {@code feature}'s note page as if the first question's answer had earned it.
     * False when the survey sent no question that can carry a note.
     */
    public boolean previewNote(KnownFeature feature) {
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            if (p.kind() == Kind.NOTE && p.slot() == 0) {
                notes.put(p.survey().id(), List.of(feature));
                if (i == currentPage) init(this.minecraft, this.width, this.height);
                else startTransition(i);
                return true;
            }
        }
        return false;
    }

    private List<Page> buildPages() {
        if (farewell()) return buildNapPages();
        List<Page> list = new ArrayList<>();
        list.add(Page.of(Kind.FALL));
        // "The broadcast" and "the crowd" — straight after the fall, on a life that went out on the
        // Live Eye at all (any stint, even one that ended long before the death).
        if (liveStats().broadcast()) {
            list.add(Page.of(Kind.BROADCAST));
            list.add(Page.of(Kind.CROWD));
        }
        list.add(Page.of(Kind.DEEDS));
        list.add(Page.of(Kind.GEAR));
        // "The echo" — the echo this death left behind, after the cargo it now carries, when
        // PlayerMob captured one (the death packet carries it; it can land a tick after the screen opens).
        lastHasEcho = hasEcho();
        if (lastHasEcho) {
            list.add(Page.of(Kind.ECHO));
        }
        list.add(Page.of(Kind.LIVES));
        addSurveyPages(list);
        // "Support the line" — the donation ledger. Always in the list (so the "$" chip can always
        // reach it); whether it appears in the normal Next-Screen flow is gated by donateInFlow
        // (see shouldShowDonate). advance()/back() find it by kind(), not index, so the pages
        // after it can move freely.
        list.add(Page.of(Kind.DONATE));
        // The photo page shows off this run's photos and photo stats, right before the final page,
        // only when there are photos or any of the stats is above zero.
        lastPhotoCount = photoSet().size();
        lastPhotoStats = hasPhotoStats(stats());
        if (lastPhotoCount > 0 || lastPhotoStats) list.add(Page.of(Kind.PHOTOS));
        list.add(Page.of(Kind.PLATFORM));
        if (foreign) {
            // Another player's replayed report: the story pages only, nothing that asks or sends.
            list.removeIf(p -> switch (p.kind()) {
                case ECHO, SURVEY, BUG_RESPONSE, NOTE, DONATE, BROADCAST, CROWD, PHOTOS -> true;
                default -> false;
            });
        }
        return list;
    }

    /** One page per feedback question, each followed by its bug-response or note pages. */
    private void addSurveyPages(List<Page> list) {
        for (SurveyQuestionPayload.Entry e : SurveyClientState.questions()) {
            // A muted form stays in the deck but sits out of the normal Next-Screen flow (see
            // outOfFlow), exactly like the gated-out donation page — that keeps it reachable
            // through the envelope chip, which is where it gets un-muted.
            list.add(Page.survey(e));
            // The answer to a submitted bug report gets its own page straight after the question.
            // Always in the deck, but out of flow until a real bug has been sent (see outOfFlow).
            if (BUG_REPORT_ID.equals(e.id())) {
                list.add(Page.of(Kind.BUG_RESPONSE));
            } else {
                // "You already have this" notes, out of flow until the answer earns one (see notes).
                for (int slot = 0; slot < KNOWN_FEATURE_NOTE_PAGES; slot++) list.add(Page.note(e, slot));
            }
        }
    }

    /** A farewell's deck (nap or tribute room): on a nap "a life ongoing" first, then the feedback questions (with their answer pages), then Contribute. */
    private List<Page> buildNapPages() {
        List<Page> list = new ArrayList<>();
        // "A life ongoing" belongs to a nap; the tribute room's run is over.
        if (nap()) list.add(Page.of(Kind.ONGOING));
        addSurveyPages(list);
        list.add(Page.of(Kind.DONATE));
        // Kept in step with what tick() compares, so it doesn't rebuild every tick.
        lastPhotoCount = photoSet().size();
        lastPhotoStats = hasPhotoStats(DeathStatsCache.get());
        return list;
    }

    /** The form id a page carries, or null for the pages that aren't forms. */
    private String formId(Page p) {
        return p.survey() != null ? p.survey().id() : null;
    }

    /**
     * Whether a page is skipped by the normal Next-Screen / back walk this death: the donation
     * page on the deaths its gate keeps it out of, and any form the player has muted. Both stay
     * in the deck and stay reachable through their top-bar chip. PLATFORM is never out of flow,
     * so paging forward always terminates.
     */
    private boolean outOfFlow(Page p) {
        if (p.kind() == Kind.DONATE) return !donateInFlow;
        if (p.kind() == Kind.BUG_RESPONSE) return bugCard == null;
        if (p.kind() == Kind.NOTE) return noteFor(p) == null;
        String id = formId(p);
        return id != null && deckMutedForms.contains(id);
    }

    /** The note a NOTE page shows, or null while its form has earned none in that slot. */
    private KnownFeature noteFor(Page p) {
        if (p.survey() == null) return null;
        List<KnownFeature> earned = notes.getOrDefault(p.survey().id(), List.of());
        return p.slot() < earned.size() ? earned.get(p.slot()) : null;
    }

    /** Index of the first feedback-survey page, or -1 when the survey sent no questions. */
    private int firstSurveyPageIndex() {
        for (int i = 0; i < pages.size(); i++) if (pages.get(i).kind() == Kind.SURVEY) return i;
        return -1;
    }

    /**
     * The next SURVEY page from {@code from} walking by {@code step} (+1 forward, -1 back), or -1
     * when there is none that way. Deliberately ignores {@link #outOfFlow}: the envelope's walk is
     * where a muted question is revisited (and un-muted).
     */
    private int nextSurveyPage(int from, int step) {
        for (int i = from + step; i >= 0 && i < pages.size(); i += step) {
            if (pages.get(i).kind() == Kind.SURVEY) return i;
        }
        return -1;
    }

    private int donatePageIndex() {
        for (int i = 0; i < pages.size(); i++) if (pages.get(i).kind() == Kind.DONATE) return i;
        return -1;
    }

    // When the donation page appears: a warm recommender, a long session, or every Nth run.
    private static final int DONATE_NPS_THRESHOLD = 7;                  // recommend score strictly above this
    private static final long DONATE_PLAYTIME_TICKS = 40L * 60L * 20L;  // 40 minutes, in ticks
    private static final int DONATE_EVERY_N_RUNS = 3;                   // a run ends at death

    /**
     * Whether the donation page appears in the normal Next-Screen flow this death. Shows when ANY
     * of: the player's last NPS ("recommend") answer is &gt; 7, this run lasted over 40 minutes, or
     * it's every 3rd run — but NOT the first run unless one of the other two holds. "Runs" is the
     * lifetime death count (a run ends at death). Keyed off the cached stats packet, which lands
     * with the screen; either way it's always reachable via the platform "$" chip.
     */
    private boolean shouldShowDonate() {
        if (ClientDisplayConfig.getLastNpsScore() > DONATE_NPS_THRESHOLD) return true;
        DeathStatsPacket s = stats();
        if (s == null) return false;
        if (s.trainTimeTicks() > DONATE_PLAYTIME_TICKS) return true;
        long runs = s.lifeDeaths();
        return runs >= DONATE_EVERY_N_RUNS && runs % DONATE_EVERY_N_RUNS == 0; // 3rd, 6th… never the first
    }

    @Override
    protected void init() {
        // Freeze the gallery for as long as the death screen is up: no flush / eviction / texture
        // release may run while we're blitting these photos (a released texture would blank a page).
        if (!foreign) RideSnapshotGallery.freeze();
        if (broadcastPage == null) {
            broadcastPage = new BroadcastPage(liveChrome);
            crowdPage = new CrowdPage(liveChrome);
            echoPage = new EchoPage(liveChrome);
        }
        pages = buildPages();
        donateInFlow = farewell() || shouldShowDonate();
        // chipReturnPage is deliberately NOT reset here: init() re-runs on every page swap, so
        // clearing it would wipe the return index between a chip click and the page landing —
        // Next Screen then paged forward instead of going back where the chip was pressed. A new
        // death is a new screen instance, which is what the field initializer covers.
        if (!opened && openOnLivePages) {
            for (int i = 0; i < pages.size(); i++) if (pages.get(i).kind() == Kind.BROADCAST) { currentPage = i; break; }
        }
        if (currentPage >= pages.size()) currentPage = pages.size() - 1;
        if (currentPage < 0) currentPage = 0;
        assignBackgrounds();
        if (!foreign && !farewell()) {
            // Death-report photos: a nap is not a death, and a replayed tribute report is not ours.
            maybeSendRidePhoto();
            maybeSendRideGallery();
        }
        if (!foreign) kickDonationFetch();
        lastSurveyCount = SurveyClientState.questions().size();
        gearAdvScroll = 0;
        donateScroll = 0f;
        donateScrollTarget = 0f;
        commentBox = null;
        LOGGER.info("[DungeonTrain] NarrativeDeathScreen: page {}/{}, surveyQuestions={}, statsCached={}",
                currentPage, pages.size(), lastSurveyCount, stats() != null);

        Page p = pages.get(currentPage);
        if (p.kind() == Kind.SURVEY && p.survey() != null && p.survey().allowComment()) {
            // Grows into a text box once the answer no longer fits on one line.
            commentBox = new games.brennan.dungeontrain.client.widget.ExpandingEditBox(this.font, 0, 0, 100, 16,
                    Component.translatable("gui.dungeontrain.death.narr.comment"));
            commentBox.setMaxLength(games.brennan.discordpresence.survey.SurveyLimits.MAX_COMMENT);
            String qid = p.survey().id();
            commentBox.setValue(comments.getOrDefault(qid, ""));
            // Editing an already-sent answer clears its "Sent" badge so the new text
            // re-submits on Next Screen. setValue above runs before this responder is
            // attached, so re-entering the page doesn't spuriously fire it.
            commentBox.setResponder(s -> {
                comments.put(qid, s);
                submitted.remove(qid);
                notes.remove(qid);
                if (qid.equals(BUG_REPORT_ID)) bugCard = null;
            });
            // The bug question asks for a detailed free-text description; otherwise a text question
            // (no rating scale) makes the box the sole answer (prompt for it directly), and a scale
            // question's comment just explains the score.
            String hintKey;
            if (qid.equals(BUG_REPORT_ID)) {
                hintKey = "gui.dungeontrain.death.narr.bug_comment_hint";
            } else {
                boolean hasScale = p.survey().scaleMax() >= p.survey().scaleMin();
                hintKey = hasScale
                        ? "gui.dungeontrain.death.narr.comment"
                        : "gui.dungeontrain.death.narr.answer";
            }
            commentBox.setHint(Component.translatable(hintKey));
            addRenderableWidget(commentBox);
        }

        if (p.kind() != Kind.PHOTOS) {
            photoViewer.close();
            photoStrip.resetScroll();
        }

        // First appearance: fade the opening page's UI up over its photo instead
        // of popping in. Just the fade-in (no fade-out, no hold, no photo switch);
        // the timer is seeded on the first rendered frame so a hitch between
        // opening and that frame can't eat the fade. Done once — later
        // rebuildWidgets() (the deferred swap, survey arrival) must not retrigger
        // it or it would reset an in-flight transition.
        if (!opened) {
            opened = true;
            pendingInitialFade = true;
            initialRise = true;
            swapped = true;
            pendingPage = -1;
            fromShot = bgFor(currentPage);
            toShot = null;
            openingPage = currentPage;
            fromPage = currentPage;
            // Funnel: the opening page's first view (usually FALL). Fired once — inside !opened —
            // so a later rebuildWidgets/init doesn't re-log it. Page changes go through
            // startTransition; close through removed().
            openPageAnalytics(pages.get(currentPage));
        }
    }

    /**
     * Once per death, hand this run's scenic fall-page ride photo to the server ({@link DeathPhotoPacket})
     * so the top-level manifest death report can use it as its image. Sent on ALL builds (the manifest
     * now posts to the public channel on release builds, not just the dev channel) — the server only
     * uses it when it has a pending top-level report (legit deaths), so a stray send is harmless. Sends
     * an empty array when there's no photo so the server posts promptly with its gear-composite fallback
     * rather than waiting out the timeout.
     */
    private void maybeSendRidePhoto() {
        if (photoSent) return;
        photoSent = true;
        DeathPhotoUploads.sendFallPhoto(bgFor(0)); // page 0 is FALL, assigned a SCENIC shot
    }

    /**
     * Once per death, upload the full tagged death-screen gallery to the relay's Photos page
     * ({@link RideGalleryPacket} → the server's {@code ShotUploadClient}): every photo shown across
     * the death pages, each carrying its {@code SnapshotTag} and capture-time context. Encoded off the
     * client thread by {@link DeathPhotoUploads}. Inherits the ride-snapshot config gate:
     * {@link #assignBackgrounds()} leaves {@code pageBackgrounds} empty when snapshots are off.
     */
    private void maybeSendRideGallery() {
        if (gallerySent) return;
        gallerySent = true;
        DeathPhotoUploads.sendGallery(pageBackgrounds);
    }

    /**
     * A death that goes straight to the tribute room ({@code InstantRespawnReboard}): what the death moment
     * does for the death itself rather than for its scene. The run is over as far as crash recovery goes,
     * the photos are held for the recap on the TV, and the death report gets its photo.
     */
    public static void noteDeathWithoutScreens() {
        games.brennan.dungeontrain.client.crash.CrashRunTracker.runEnded();
        games.brennan.dungeontrain.client.live.deathrec.DeathRecorder.markDeath();
        RideSnapshotGallery.freeze();
        RideSnapshot[] photos = provisionalBackgrounds();
        DeathPhotoUploads.sendFallPhoto(photos.length > 0 ? photos[0] : null);
    }

    /**
     * The photos this screen will most likely assign, worked out before it exists so the death
     * moment ({@link DeathMomentScreen}) can start decoding them. Uses the page deck as it stands at
     * death; later pages (a late survey, the mod page) only ever add wildcard pages, so page 0 —
     * the fall photo — always matches what {@link #assignBackgrounds()} will pick.
     */
    static RideSnapshot[] provisionalBackgrounds() {
        if (!ClientDisplayConfig.isRideSnapshotsEnabled() || RideSnapshotGallery.isEmpty()) return NO_BACKGROUNDS;
        List<List<SnapshotTag>> chains = new ArrayList<>();
        for (Kind k : List.of(Kind.FALL, Kind.DEEDS, Kind.GEAR, Kind.LIVES)) chains.add(chainFor(k));
        for (int i = 0; i < SurveyClientState.questions().size(); i++) chains.add(chainFor(Kind.SURVEY));
        chains.add(chainFor(Kind.DONATE));
        chains.add(chainFor(Kind.PLATFORM));
        return DeathBackgroundAssigner.assign(chains, RideSnapshotGallery.all());
    }

    @Override
    public void tick() {
        ticksOpen++;
        if (foreign) return; // a replayed report never changes under the screen
        // The death packet + survey questions arrive a tick or two after the
        // screen opens. If the survey set changed, rebuild so the pages match.
        if (SurveyClientState.questions().size() != lastSurveyCount
                || photoSet().size() != lastPhotoCount
                || hasPhotoStats(stats()) != lastPhotoStats
                || (!farewell() && hasEcho() != lastHasEcho)) {
            this.rebuildWidgets();
        }
    }

    /**
     * True when this death does not end the world: on a remote (LAN / dedicated) server, or on our own
     * world while other players are on it ({@link DeathScreenLayoutHandler#ownsWorld}). The player
     * respawns; there is no new run to board.
     */
    private static boolean remote() {
        return !DeathScreenLayoutHandler.ownsWorld();
    }

    /**
     * The run-ending control's label. On our own world it reboards — a fresh run in a fresh
     * save. On a server the world isn't ours to recreate, so it becomes vanilla's own respawn
     * action, borrowing vanilla's strings (already translated everywhere, and the wording a
     * player expects from a server death). {@code shortForm} picks the top-bar chip's label.
     */
    private static Component runEndLabel(boolean shortForm) {
        if (!remote()) {
            return Component.translatable(shortForm
                    ? "gui.dungeontrain.death.reboard"
                    : "gui.dungeontrain.death.board_anew");
        }
        Minecraft mc = Minecraft.getInstance();
        boolean hardcore = mc.level != null && mc.level.getLevelData().isHardcore();
        return Component.translatable(hardcore ? "deathScreen.spectate" : "deathScreen.respawn");
    }

    /**
     * Whether the run-ending control may fire yet. Vanilla holds its death-screen exit buttons
     * inactive for the first second ({@code DeathScreen.delayTicker}) so a click already in
     * flight when the player died can't skip the screen entirely; the same reasoning applies
     * to a respawn, which here IS that exit. Reboard is unaffected — it hands off to a world
     * load that the player can't have queued a click for.
     */
    private boolean runEndReady() {
        return !remote() || ticksOpen >= RESPAWN_DELAY_TICKS;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        hoverX = mouseX;
        hoverY = mouseY;
        // Advance the transition first: it may apply the deferred page switch
        // (and rebuild widgets) when the fade-out ends, so everything below sees
        // the right page.
        long now = Util.getMillis();
        if (pendingInitialFade) {
            // Seed the opening fade-in here (not in init) so a hitch between the
            // screen opening and the first frame can't eat the fade. Offsetting by
            // T_FADE + T_HOLD starts straight in the fade-in phase.
            pendingInitialFade = false;
            transStartMs = now - (T_FADE + T_HOLD);
        }
        updateTransition(now);
        // The fullscreen photo viewer sits over everything: the page beneath gets no hover.
        int viewerMouseX = mouseX, viewerMouseY = mouseY;
        if (photoViewer.isOpen()) {
            mouseX = Integer.MIN_VALUE / 2;
            mouseY = Integer.MIN_VALUE / 2;
        }

        DeathStatsPacket stats = stats();
        DeathNarrative narr = stats != null ? stats.narrative() : DeathNarrative.EMPTY;
        Page page = pages.isEmpty() ? Page.of(Kind.FALL) : pages.get(currentPage);

        // Backdrop: this run's third-person ride photos, one assigned per page
        // (preferring photos not used on another page). The photo draws fully
        // opaque (blit alpha is unreliable for the framebuffer textures); the
        // dip-to-black is a black fill laid over it, and the old->new swap happens
        // under full black so it isn't seen. Falls back to the solid overlay when
        // the feature is off or no photos were captured this run.
        RideSnapshot photo = photoNew && toShot != null
                ? toShot
                : (fromShot != null ? fromShot : bgFor(currentPage));
        int backdropPage = photoNew && toShot != null ? toPage : (fromShot != null ? fromPage : currentPage);
        // A live streamer's death clip loops behind the opening page, under the same dip-to-black.
        boolean clip = !foreign && !farewell() && backdropPage == openingPage && openingPage >= 0
            && DeathClipBackground.draw(g, this.width, this.height, ticksOpen, partialTick);
        if (clip || photo != null) {
            // A photo still decoding draws nothing: the solid overlay stands in for those frames.
            if (!clip && !DeathBackgroundPainter.drawPhoto(g, photo, this.width, this.height)) {
                g.fill(0, 0, this.width, this.height, OVERLAY);
            }
            if (photoBlack > 0.0f) {
                int a = Math.min(255, Math.round(photoBlack * 255.0f));
                g.fill(0, 0, this.width, this.height, a << 24);
            }
            DeathBackgroundPainter.drawVignette(g, this.width, this.height, uiAlpha);
        } else {
            // No photo to reveal — keep the solid overlay fully opaque (don't lay
            // bare the frozen world); the chrome still fades out/in against it.
            g.fill(0, 0, this.width, this.height, OVERLAY);
            if (photoBlack > 0.0f) {
                int a = Math.min(255, Math.round(photoBlack * 255.0f));
                g.fill(0, 0, this.width, this.height, a << 24);
            }
        }
        // The donation page (only) gets a cold dark-blue wash over its backdrop.
        if (!pages.isEmpty() && pages.get(currentPage).kind() == Kind.DONATE) {
            g.fill(0, 0, this.width, this.height, DONATE_WASH);
        }
        // "a life ongoing" (nap): the perks sky, its paths traced out from the Engine.
        if (nap() && !pages.isEmpty() && pages.get(currentPage).kind() == Kind.ONGOING) {
            drawNapSky(g, now);
        }

        // Train engine: full on the first screen (as if aboard), fading evenly to
        // silence by the last screen — and rising again if the player steps back.
        if (!farewell()) {
            TrainEngineSound.deathScreenActive = true;
            TrainEngineSound.deathFade = pages.size() > 1
                    ? Math.max(0.0f, 1.0f - (float) currentPage / (pages.size() - 1))
                    : 1.0f;
        }

        // Clickable regions are set by the page body / footer each frame; clear
        // any from last frame so a page that doesn't draw one can't be clicked.
        boardAnewRect = null;
        updateRect = null;
        platformLeaveRect = null;
        donateRect = null;
        dollarRect = null;
        envelopeRect = null;
        perksRect = null;
        donateTips.clear();
        donateListViewport = null;
        deleteWorldRect = null;
        dontShowRect = null;
        continueRect = null;
        backRect = null;
        bugReportRect = null;
        noteActionRect = null;
        containersRect = null;
        booksRect = null;
        writtenRect = null;
        tamedRect = null;
        lifeStats.clear();
        seeAllRect = null;
        advViewport = null;
        gearAdvIcons.clear();

        int contentW = Math.min(MAX_CONTENT_W, this.width - 40);
        int cx = this.width / 2;
        int left = cx - contentW / 2;

        // UI content (chrome + text + widgets). Skipped entirely while the page is
        // essentially invisible: Minecraft's font renderer forces text with alpha
        // < ~4/255 to fully opaque, so drawing it at ~0 alpha would flash it solid
        // during the hold and at the tail of each fade. The photo + vignette above
        // (drawn with fill, which has no such quirk) keep showing.
        if (commentBox != null) commentBox.visible = settled();
        if (uiAlpha > UI_EPS) {
            drawTopBar(g, mouseX, mouseY);
            drawTopTrain(g);

            // The kicker stays at the top; everything under it is centred in the room above the
            // footer, using where this page's content ended last frame (measured unshifted).
            contentShift = centredShift(page);
            int y = contentTop() + contentShift;
            switch (page.kind()) {
                case FALL -> y = drawFall(g, stats, narr, left, contentW, cx, y, mouseX, mouseY);
                case ECHO -> y = drawEcho(g, stats, cx, contentW, y, mouseX, mouseY);
                case DEEDS -> y = drawDeeds(g, stats, narr, left, contentW, cx, y, partialTick);
                case GEAR -> y = drawGear(g, stats, narr, left, contentW, cx, y, mouseX, mouseY);
                case LIVES -> y = drawLives(g, stats, narr, left, contentW, cx, y);
                case ONGOING -> y = drawOngoing(g, stats, left, contentW, cx, y);
                case SURVEY -> y = drawSurvey(g, page.survey(), left, contentW, cx, y);
                case BUG_RESPONSE -> y = drawBugResponse(g, left, contentW, cx, y);
                case NOTE -> y = drawNote(g, page, left, contentW, cx, y);
                case BROADCAST -> y = broadcastPage.draw(g, liveStats(), RewardsLink.rewards(), Util.getEpochMillis(),
                        diedAtMs, left, contentW, cx, y, this.height - 32);
                case CROWD -> y = crowdPage.draw(g, liveStats(), RewardsLink.rewards(), Util.getEpochMillis(),
                        diedAtMs, left, contentW, cx, y, this.height - 32);
                case DONATE -> y = drawDonate(g, left, contentW, cx, y, mouseX, mouseY);
                case PHOTOS -> y = drawPhotos(g, left, contentW, cx, y, mouseX, mouseY);
                case PLATFORM -> y = drawPlatform(g, narr, left, contentW, cx, y);
            }
            contentBottoms.put(currentPage, y - contentShift);
            contentShift = 0;

            drawFooter(g, page, mouseX, mouseY);

            // Widgets (the comment EditBox) render on top of the content.
            for (Renderable r : this.renderables) {
                r.render(g, mouseX, mouseY, partialTick);
            }

            // Cargo-page hover tooltips last, above everything — only when settled.
            if (page.kind() == Kind.GEAR && stats != null && settled()) {
                drawCargoTooltips(g, stats, mouseX, mouseY);
            }
            // Echo-page item and armour-bar tooltips (same "settled" gate).
            if (page.kind() == Kind.ECHO && settled()) {
                echoPage.drawTooltips(g, mouseX, mouseY);
            }
            // All-lives icon-row hover tooltips (same "settled" gate as the cargo row).
            if (page.kind() == Kind.LIVES && stats != null && settled()) {
                drawLivesTooltips(g, mouseX, mouseY);
            }
            // Per-tile "what is this number?" tooltips on the donation page — wrapped to at most
            // 60% of the screen width so a long description breaks onto new lines.
            if (page.kind() == Kind.DONATE && settled()) {
                for (TileTip t : donateTips) {
                    if (t.rect().has(mouseX, mouseY)) {
                        int maxW = (int) (this.width * 0.6);
                        g.renderTooltip(this.font, this.font.split(t.tip(), maxW), mouseX, mouseY);
                        break;
                    }
                }
            }
            // Trash-toggle hover tooltip (same "settled" gate) — states what will
            // happen to this world's save on reboard.
            if (settled() && deleteWorldRect != null && deleteWorldRect.has(mouseX, mouseY)) {
                g.renderTooltip(this.font, Component.translatable(
                        ClientDisplayConfig.isDeleteWorldOnReboard()
                                ? "gui.dungeontrain.death.delete_world.on"
                                : "gui.dungeontrain.death.delete_world.off"),
                        mouseX, mouseY);
            }
            // "$" chip hover — what it does.
            if (settled() && dollarRect != null && dollarRect.has(mouseX, mouseY)) {
                g.renderTooltip(this.font,
                        Component.translatable("gui.dungeontrain.death.narr.donate_chip_tip"), mouseX, mouseY);
            }
            // Perks chip hover — what it does.
            if (settled() && perksRect != null && perksRect.has(mouseX, mouseY)) {
                g.renderTooltip(this.font, Component.translatable("key.dungeontrain.perks"), mouseX, mouseY);
            }
            // Envelope chip hover — what it does.
            if (settled() && envelopeRect != null && envelopeRect.has(mouseX, mouseY)) {
                g.renderTooltip(this.font,
                        Component.translatable("gui.dungeontrain.death.narr.feedback_chip_tip"), mouseX, mouseY);
            }
        }
        photoViewer.render(g, this.font, photos(), this.width, this.height, viewerMouseX, viewerMouseY);
    }

    // ---- Transition / backdrop ----

    /** True once the page is settled enough to show non-fadeable elements. */
    private boolean settled() {
        return uiAlpha >= SETTLED;
    }

    /**
     * Assign one ride photo to each page up-front, preferring photos not yet used
     * on another page (so the pages don't repeat the same shot). Re-run whenever
     * the page set changes; the gallery is frozen at death, so the result is
     * stable across page navigation. Leaves {@link #pageBackgrounds} empty when
     * the feature is off or no photos were captured this run → the solid overlay
     * is used instead.
     */
    private void assignBackgrounds() {
        if (foreign || !ClientDisplayConfig.isRideSnapshotsEnabled() || RideSnapshotGallery.isEmpty() || pages.isEmpty()) {
            pageBackgrounds = NO_BACKGROUNDS;
            return;
        }
        List<List<SnapshotTag>> chains = new ArrayList<>(pages.size());
        for (Page p : pages) chains.add(chainFor(p.kind()));
        pageBackgrounds = DeathBackgroundAssigner.assign(chains, RideSnapshotGallery.all());
        // Start decoding now so each page's photo is ready by the time it is drawn. Only the decode
        // is started: reading a disk-backed photo here froze the screen for a second as it opened.
        // Only the assigned shots (≈ one per page) are touched, not the whole gallery.
        for (RideSnapshot s : pageBackgrounds) {
            if (s != null) s.preloadAsync(Util.backgroundExecutor());
        }
    }

    /** Each page's thematic fallback chain (tier 0 = preferred tag; empty = any shot). */
    private static List<SnapshotTag> chainFor(Kind kind) {
        return switch (kind) {
            case FALL     -> List.of(SnapshotTag.SCENIC);
            case ECHO     -> List.of(SnapshotTag.SOCIAL, SnapshotTag.SCENIC);
            case DEEDS    -> List.of(SnapshotTag.COMBAT, SnapshotTag.SCENIC);
            case GEAR     -> List.of(SnapshotTag.GEAR, SnapshotTag.SCENIC);
            case LIVES, ONGOING -> List.of(SnapshotTag.SOCIAL, SnapshotTag.TRIBUTE, SnapshotTag.SCENIC);
            case CROWD    -> List.of(SnapshotTag.TRIBUTE); // else any shot
            case BROADCAST, SURVEY, BUG_RESPONSE, NOTE, DONATE, PHOTOS, PLATFORM -> List.of();
        };
    }

    /** The photo assigned to {@code index}, or {@code null} if out of range / no photos. */
    private RideSnapshot bgFor(int index) {
        return (index >= 0 && index < pageBackgrounds.length) ? pageBackgrounds[index] : null;
    }

    /** Begin a transition toward {@code target}; the page swaps when its fade-out ends. */
    /** The UiAnalytics {@code page} id for a page kind (funnel dimension), or null if untracked. */
    private static String pageAnalyticsId(Kind kind) {
        return switch (kind) {
            case FALL -> UiAnalytics.PAGE_FALL;
            case DEEDS -> UiAnalytics.PAGE_DEEDS;
            case GEAR -> UiAnalytics.PAGE_GEAR;
            case LIVES -> UiAnalytics.PAGE_LIVES;
            case SURVEY, BUG_RESPONSE, NOTE -> UiAnalytics.PAGE_SURVEY;
            case BROADCAST -> UiAnalytics.PAGE_BROADCAST;
            case CROWD -> UiAnalytics.PAGE_CROWD;
            case DONATE -> UiAnalytics.PAGE_DONATE;
            case PLATFORM -> UiAnalytics.PAGE_PLATFORM;
            // Untracked: UiAnalytics PAGE_* ids are lock-step with the relay's ui-events.js.
            case PHOTOS, ECHO -> null;
            // Nap mode only, and nap mode sends no analytics.
            case ONGOING -> null;
        };
    }

    /** Start timing a newly-shown page and fire its {@code open} funnel event (consent-gated). */
    private void openPageAnalytics(Page page) {
        // Naps stay out of the death funnel (and the relay accepts no nap surface).
        openedPage = farewell() ? null : pageAnalyticsId(page.kind());
        openedQuestionId = page.kind() == Kind.SURVEY && page.survey() != null ? page.survey().id() : null;
        pageOpenedAtMs = Util.getMillis();
        ongoingSkipMs = 0L;
        if (openedPage == null || foreign) return; // untracked page — leavePageAnalytics skips it too
        UiAnalytics.pageOpen(UiAnalytics.SURFACE_DEATH_SCREEN, openedPage, openedQuestionId);
    }

    /** Close the currently-timed page: fire its {@code page_time} with the dwell so far. Idempotent. */
    private void leavePageAnalytics() {
        if (openedPage == null || foreign) return;
        UiAnalytics.pageTime(UiAnalytics.SURFACE_DEATH_SCREEN, openedPage, openedQuestionId,
                Util.getMillis() - pageOpenedAtMs);
        openedPage = null;
        openedQuestionId = null;
    }

    private void startTransition(int target) {
        // Funnel: close the page being left and open the one being entered. The visual swap is
        // deferred (updateTransition), but the navigation intent is now — the right moment to end
        // the old page's dwell and begin the new page's.
        if (target >= 0 && target < pages.size() && target != currentPage) {
            leavePageAnalytics();
            openPageAnalytics(pages.get(target));
        }
        imgFinishMs = 0L;               // cancel any in-flight fast reveal
        initialRise = false;
        dipStartBlack = photoBlack;     // carry current darkness (advancing mid-rise won't snap)
        fromShot = bgFor(currentPage);
        toShot = bgFor(target);
        fromPage = currentPage;
        toPage = target;
        pendingPage = target;
        swapped = false;
        transStartMs = Util.getMillis();
    }

    /**
     * A click / Space during a transition settles the UI and page immediately and
     * fast-tracks the photo: hands the still-dark shot to a quick reveal (over
     * {@link #T_FADE}) instead of finishing the slow rise — and not a hard snap.
     */
    private void skipTransition() {
        if (transStartMs == 0L) return;
        if (!swapped && pendingPage >= 0) {
            currentPage = Math.min(pendingPage, Math.max(0, pages.size() - 1));
            rebuildWidgets();
        }
        swapped = true;
        imgFinishFrom = photoBlack;       // wherever the dip is now...
        imgFinishMs = Util.getMillis();   // ...rises the rest of the way fast
        transStartMs = 0L;
        pendingPage = -1;
        fromShot = null;
        toShot = null;
        uiAlpha = 1.0f;
        photoNew = false;                 // render falls back to the settled page's photo
    }

    /**
     * Drive the transition clock: compute {@link #uiAlpha} and the photo dip
     * ({@link #photoBlack}/{@link #photoNew}) for this frame, apply the deferred
     * page swap when the fade-out ends, and settle when complete.
     */
    private void updateTransition(long now) {
        if (imgFinishMs != 0L) {
            // Fast-track reveal after a skip: ramp the black overlay from where the
            // dip was down to nothing over T_FADE; the UI/page are already settled.
            uiBusy = false;
            uiAlpha = 1.0f;
            photoNew = false;
            float t = Math.min(1.0f, (float) (now - imgFinishMs) / (float) T_FADE);
            photoBlack = imgFinishFrom * (1.0f - smooth(t));
            if (t >= 1.0f) {
                imgFinishMs = 0L;
                photoBlack = 0.0f;
            }
            return;
        }
        if (transStartMs == 0L) {
            // Before the screen has opened (init not yet run) stay transparent so a
            // stray pre-init frame can't flash the UI in fully rendered. Once open
            // and not transitioning, the page is fully present.
            uiBusy = false;
            uiAlpha = opened ? 1.0f : 0.0f;
            photoBlack = 0.0f;
            photoNew = false;
            return;
        }
        long elapsed = Math.max(0L, now - transStartMs);
        // On a real photo switch the dip runs during the fade-in: the old photo dims
        // to black with the UI fade (T_DIP_DOWN), then the new one rises back from
        // black slowly (T_DIP_UP). With no switch (initial open / same photo) there's
        // no dip and the fade-in just tracks the UI.
        boolean switching = toShot != null && toShot != fromShot; // identity: every capture is distinct
        // The first open rises from full black too — the screen must be opaque the frame it
        // appears over the live world — just with no old photo to dim first.
        long total = switching
                ? (T_FADE + T_HOLD + T_DIP_DOWN + T_DIP_UP)
                : initialRise ? (T_FADE + T_HOLD + T_DIP_UP)
                : (T_FADE + T_HOLD + T_FADE);
        // Busy through fade-out + hold + fade-in; the slow image rise after that is
        // settled, so a click then advances instead of skipping.
        uiBusy = elapsed < (T_FADE + T_HOLD + T_FADE);

        // Once the fade-out has finished (UI invisible), apply the deferred page
        // switch so the new page's widgets/stats rebuild unseen during the hold.
        if (!swapped && elapsed >= T_FADE && pendingPage >= 0) {
            currentPage = Math.min(pendingPage, Math.max(0, pages.size() - 1));
            swapped = true;
            rebuildWidgets();
        }

        if (elapsed >= total) {
            // Settle on the new page. Backgrounds are assigned per page up-front and
            // stable, so there's nothing to lock here.
            transStartMs = 0L;
            pendingPage = -1;
            fromShot = null;
            toShot = null;
            initialRise = false;
            uiAlpha = 1.0f;
            photoBlack = 0.0f;
            photoNew = false;
            return;
        }

        if (elapsed < T_FADE) {
            // Fade the old UI out; if the photo hadn't finished rising in yet, finish
            // it (dipStartBlack -> 0) in step with the fade-out so it's fully revealed
            // by the time the UI is gone.
            float k = (float) elapsed / (float) T_FADE;
            uiAlpha = smooth(1.0f - k);
            photoBlack = dipStartBlack * (1.0f - smooth(k));
            photoNew = false;
        } else if (elapsed < T_FADE + T_HOLD) {
            // Hold the now fully-revealed photo with no UI.
            uiAlpha = 0.0f;
            photoBlack = 0.0f;
            photoNew = false;
        } else {
            // Fade the new UI in (over T_FADE). The photo dims to black over
            // T_DIP_DOWN (with the UI fade), then rises back from black over the slow
            // T_DIP_UP; it swaps under full black at the bottom, so the cut isn't seen.
            long inMs = elapsed - T_FADE - T_HOLD;
            uiAlpha = smooth(Math.min(1.0f, (float) inMs / (float) T_FADE));
            if (initialRise) {
                // First open: start fully black and rise slowly, like a switched-in photo.
                photoBlack = smooth(1.0f - Math.min(1.0f, (float) inMs / (float) T_DIP_UP));
                photoNew = false;
            } else if (!switching) {
                // No real switch (same photo) — never dip.
                photoBlack = 0.0f;
                photoNew = false;
            } else if (inMs < T_DIP_DOWN) {
                photoNew = false;                                          // old photo...
                photoBlack = smooth((float) inMs / (float) T_DIP_DOWN);    // ...dimming to black
            } else {
                photoNew = true;                                          // new photo (swapped under black)...
                long upMs = inMs - T_DIP_DOWN;
                photoBlack = smooth(1.0f - Math.min(1.0f, (float) upMs / (float) T_DIP_UP)); // ...rising from black
            }
        }
    }

    /** Smoothstep ease for 0..1. */
    private static float smooth(float x) {
        if (x <= 0.0f) return 0.0f;
        if (x >= 1.0f) return 1.0f;
        return x * x * (3.0f - 2.0f * x);
    }

    /** Scale only the alpha byte of an ARGB colour by the current {@link #uiAlpha}. */
    private int fade(int argb) {
        if (uiAlpha >= 1.0f) return argb;
        int a = Math.round(((argb >>> 24) & 0xFF) * uiAlpha);
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    // ---- Page renderers. Each returns the y below its content. ----

    private int drawFall(GuiGraphics g, DeathStatsPacket s, DeathNarrative n,
                         int left, int w, int cx, int y, int mouseX, int mouseY) {
        // The fall-page title is the second-person death cause ("You fell from a high
        // place") when the server sent one, wrapped in the kicker style so a long cause
        // can't clip; otherwise the static "the fall" kicker.
        if (foreign && !foreignTitle.isEmpty()) {
            y = drawCentered(g, Component.literal(foreignTitle), cx, w, y - contentShift, KICKER) + 3 + contentShift;
        } else if (s != null && s.deathCause() != null && !s.deathCause().isEmpty()) {
            y = drawCentered(g, Component.literal(s.deathCause()), cx, w, y - contentShift, KICKER) + 3 + contentShift;
        } else {
            drawKicker(g, cx, y, "gui.dungeontrain.death.narr.kicker_fall");
            y += 14;
        }
        y += TRAIN_GAP;
        y = drawQuestion(g, n.fallQuestion(), cx, w, y);
        y = drawNarration(g, n.fallNarration(), cx, w, y);
        y += 10;
        if (s != null) {
            int third = w / 3;
            drawCell(g, left + third / 2, y, Integer.toString(s.cartsTravelled()), "gui.dungeontrain.death.narr.lbl_carriage");
            drawCell(g, left + third + third / 2, y, fmtDist(s.distanceBlocks()), "gui.dungeontrain.death.narr.lbl_distance");
            drawCell(g, left + 2 * third + third / 2, y, fmtTime(s.trainTimeTicks()), "gui.dungeontrain.death.narr.lbl_time");
        }
        return y + 34;
    }

    /** "The echo": kicker, question, then the inventory-style panel ({@link EchoPage}). */
    private int drawEcho(GuiGraphics g, DeathStatsPacket s, int cx, int w, int y, int mouseX, int mouseY) {
        drawKicker(g, cx, y, "gui.dungeontrain.death.echo.kicker");
        // No train gap here: the card takes that room to grow (it fills down to the footer).
        y += 14;
        y = drawQuestion(g, Component.translatable("gui.dungeontrain.death.echo.question").getString(), cx, w, y);
        y += 1;
        if (s == null || s.echo() == null) return y;
        return echoPage.draw(g, s.echo(), s.cartsTravelled(), cx, y, this.height - 32 + contentShift, w,
                mouseX, mouseY, settled());
    }

    /** Whether the death packet carries this death's echo (the echo page's subject). */
    private static boolean hasEcho() {
        DeathStatsPacket s = DeathStatsCache.get();
        return s != null && s.echo() != null;
    }

    private int drawDeeds(GuiGraphics g, DeathStatsPacket s, DeathNarrative n,
                          int left, int w, int cx, int y, float partialTick) {
        drawKicker(g, cx, y, "gui.dungeontrain.death.narr.kicker_deeds");
        y += 14;
        y += TRAIN_GAP;
        y = drawQuestion(g, n.deedsQuestion(), cx, w, y);
        y = drawNarration(g, n.deedsNarration(), cx, w, y);
        y += 10;
        if (s != null) {
            // A portrait of the PlayerMob this run was "about" — befriended (left)
            // or, failing that, killed (right) — sits beside the 3×2 stat grid,
            // which shrinks to make room. side 0 (neither) keeps the full-width grid.
            boolean showPortrait = s.side() != 0 && w >= PORTRAIT_MIN_CONTENT_W && portrait.available();
            int gridLeft = left;
            int gridW = w;
            if (showPortrait) {
                gridW = w - PORTRAIT_RESERVE;
                if (s.side() == 1) gridLeft = left + PORTRAIT_RESERVE; // friend → portrait on the left
                // side == 2 (killed) → portrait on the right; grid stays at left
            }
            int third = gridW / 3;
            int cw = Math.min(96, third - 8);
            // Row 1
            drawCell(g, gridLeft + third / 2, y, Integer.toString(s.mobKills()), "gui.dungeontrain.death.narr.lbl_mobs", cw);
            drawCell(g, gridLeft + third + third / 2, y, Integer.toString(s.playersEncountered()), "gui.dungeontrain.death.narr.lbl_met", cw);
            drawCell(g, gridLeft + 2 * third + third / 2, y, Integer.toString(s.playersKilled()), "gui.dungeontrain.death.narr.lbl_slain", cw);
            // Row 2
            int y2 = y + 30;
            drawCell(g, gridLeft + third / 2, y2, Integer.toString(s.playersBefriended()), "gui.dungeontrain.death.narr.lbl_befriended", cw);
            drawCell(g, gridLeft + third + third / 2, y2, fmtDmg(s.damageDealt()), "gui.dungeontrain.death.narr.lbl_dealt", cw);
            drawCell(g, gridLeft + 2 * third + third / 2, y2, fmtDmg(s.damageTaken()), "gui.dungeontrain.death.narr.lbl_taken", cw);
            // Full-body portrait beside the grid — drawn only once the page is settled
            // (the animated render can't take the UI's alpha tint); name labelled below.
            if (showPortrait && s.portrait() != null && settled()) {
                int feetY = y2 + 26;
                int px1 = s.side() == 1 ? left : left + gridW + PORTRAIT_GUTTER;
                int pcx = px1 + PORTRAIT_W / 2;
                portrait.render(g, s.portrait(), s.side(), pcx, feetY, partialTick);
                drawPortraitName(g, s.portrait().name(), pcx, feetY + 2, PORTRAIT_W + 2 * PORTRAIT_GUTTER);
            }
            y = y2 + 30;
        }
        return y;
    }

    private int drawGear(GuiGraphics g, DeathStatsPacket s, DeathNarrative n,
                         int left, int w, int cx, int y, int mouseX, int mouseY) {
        drawKicker(g, cx, y, "gui.dungeontrain.death.narr.kicker_gear");
        y += 14;
        y += TRAIN_GAP;
        y = drawQuestion(g, n.gearQuestion(), cx, w, y);
        y = drawNarration(g, n.gearNarration(), cx, w, y);
        y += 8;
        if (s == null) return y;
        boolean showItems = settled();

        // ---- Row 1: worn gear (weapon + 4 armor) + gathered cargo (chest + book + written book), one row.
        // The three cargo cells replace the old loot/books stat cells; their counts draw in the
        // native item-stack style via the renderItemDecorations text override.
        ItemStack[] gear = { s.mostUsedWeapon(), s.armorHead(), s.armorChest(), s.armorLegs(), s.armorFeet() };
        int gap = 6, cargoGap = 12;
        int equipW = gear.length * SLOT + (gear.length - 1) * gap;   // 5 worn slots
        int cargoW = 4 * SLOT + 3 * gap;                             // chest + book + written book + tamed
        int rowW = equipW + cargoGap + cargoW;
        int sx = left + (w - rowW) / 2;
        this.cargoRowY = y;
        this.cargoSx = sx;
        for (int i = 0; i < gear.length; i++) {
            int x = sx + i * (SLOT + gap);
            drawSlot(g, x, y);
            ItemStack stack = gear[i];
            if (!stack.isEmpty() && showItems) {
                g.renderItem(stack, x + 1, y + 1);
                g.renderItemDecorations(this.font, stack, x + 1, y + 1);
            }
        }
        int chestX = sx + equipW + cargoGap;
        int bookX = chestX + SLOT + gap;
        int writtenX = bookX + SLOT + gap;
        int tamedX = writtenX + SLOT + gap;
        drawSlot(g, chestX, y);
        drawSlot(g, bookX, y);
        drawSlot(g, writtenX, y);
        drawSlot(g, tamedX, y);
        if (showItems) {
            ItemStack chest = new ItemStack(Items.CHEST);
            ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
            ItemStack written = new ItemStack(Items.WRITABLE_BOOK); // book & quill — the writing item
            g.renderItem(chest, chestX + 1, y + 1);
            g.renderItemDecorations(this.font, chest, chestX + 1, y + 1, Integer.toString(s.containersOpened()));
            g.renderItem(book, bookX + 1, y + 1);
            g.renderItemDecorations(this.font, book, bookX + 1, y + 1, Integer.toString(s.booksRead()));
            g.renderItem(written, writtenX + 1, y + 1);
            g.renderItemDecorations(this.font, written, writtenX + 1, y + 1, Integer.toString(s.booksWritten()));
            ItemStack tamed = new ItemStack(Items.LEAD); // the taming item — animals you took in
            g.renderItem(tamed, tamedX + 1, y + 1);
            g.renderItemDecorations(this.font, tamed, tamedX + 1, y + 1, Integer.toString(s.tamedCount()));
        }
        this.containersRect = new Rect(chestX, y, SLOT, SLOT);
        this.booksRect = new Rect(bookX, y, SLOT, SLOT);
        this.writtenRect = new Rect(writtenX, y, SLOT, SLOT);
        this.tamedRect = new Rect(tamedX, y, SLOT, SLOT);
        y += SLOT + 12;

        // ---- Row 2: Dungeon Train advancements earned this life (scrollable) + see-all button.
        return drawAdvancements(g, s, left, w, y, showItems);
    }

    /**
     * The cargo page's second row: Dungeon Train advancements earned this life, tier-framed
     * and horizontally scrollable past 10, with a "see all" button outside the scroll viewport.
     * Resolves each earned id to its client-side {@link DisplayInfo}; ids the client can't resolve
     * (not synced / display-less) are skipped. Returns the y below the row.
     */
    private int drawAdvancements(GuiGraphics g, DeathStatsPacket s, int left, int w, int y, boolean showItems) {
        // Resolve each earned id to its client-side display (icon / title / description / type).
        List<AdvIcon> resolved = new ArrayList<>();
        var conn = Minecraft.getInstance().getConnection();
        if (conn != null) {
            for (ResourceLocation id : s.earnedAdvancements()) {
                AdvancementHolder h = conn.getAdvancements().get(id);
                if (h == null) continue;
                Optional<DisplayInfo> disp = h.value().display();
                if (disp.isEmpty()) continue;
                DisplayInfo d = disp.get();
                resolved.add(new AdvIcon(d.getIcon(), d.getTitle(), d.getDescription(), d.getType(), null));
            }
        }
        int count = resolved.size();

        // Vanilla advancement-box sizing: a 26×26 framed box per tier, icon inset 5px (matches the L screen).
        int box = 26, advGap = 4, pitch = box + advGap;
        int padX = 7, padY = 6;              // background-panel padding around the box row
        int btnGap = 10, btnW = 26, btnH = 26;
        // Visible cell count: as many as fit beside the button + panel padding, capped at 10.
        int avail = Math.max(pitch, w - btnW - btnGap - 2 * padX);
        int maxVisible = Math.min(10, Math.max(1, (avail + advGap) / pitch));
        int visible = Math.min(count, maxVisible);
        int viewportW = visible > 0 ? visible * pitch - advGap : 0;
        int contentRowW = count > 0 ? count * pitch - advGap : 0;
        boolean scroll = contentRowW > viewportW;
        int panelW = viewportW > 0 ? viewportW + 2 * padX : 0;
        int panelH = box + 2 * padY;
        int assemblyW = (panelW > 0 ? panelW + btnGap : 0) + btnW;
        int panelX = left + (w - assemblyW) / 2, panelY = y;
        int vpX = panelX + padX, vpY = panelY + padY;

        gearAdvMaxScroll = Math.max(0, contentRowW - viewportW);
        gearAdvScroll = Math.max(0, Math.min(gearAdvMaxScroll, gearAdvScroll));

        // The Dungeon Train advancements-tab background (the 16×16 texture the menu tiles behind
        // the tree) — resolved from the DT root advancement so it follows the data, with a fallback.
        ResourceLocation advBg = ResourceLocation.withDefaultNamespace("textures/gui/advancements/backgrounds/adventure.png");
        if (conn != null) {
            AdvancementHolder root = conn.getAdvancements().get(
                    ResourceLocation.fromNamespaceAndPath("dungeontrain", "dungeon_train/root"));
            if (root != null && root.value().display().isPresent()) {
                advBg = root.value().display().get().getBackground().orElse(advBg);
            }
        }

        if (viewportW > 0) {
            advViewport = new Rect(vpX, vpY, viewportW, box);
            float alpha = Math.min(1f, uiAlpha);
            // Texture draws (background tiles + frame boxes) fade with the page via setColor + blend
            // — the vanilla LoadingOverlay pattern. We blit the 26×26 obtained-frame textures
            // directly (blitSprite ignores setColor, so it can't fade).
            RenderSystem.enableBlend();
            g.setColor(1f, 1f, 1f, alpha);
            // Background panel: tile the DT tab texture across the padded panel (clipped).
            g.enableScissor(panelX, panelY, panelX + panelW, panelY + panelH);
            for (int ty = panelY; ty < panelY + panelH; ty += 16) {
                for (int tx = panelX; tx < panelX + panelW; tx += 16) {
                    g.blit(advBg, tx, ty, 0.0f, 0.0f, 16, 16, 16, 16);
                }
            }
            g.disableScissor();
            // Advancement frame boxes (per-tier), clipped to the inner viewport and scrolled.
            g.enableScissor(vpX, vpY, vpX + viewportW, vpY + box);
            for (int i = 0; i < count; i++) {
                int cxp = vpX + i * pitch - gearAdvScroll;
                if (cxp + box <= vpX || cxp >= vpX + viewportW) continue;  // fully outside viewport
                AdvIcon a = resolved.get(i);
                g.blit(frameTexture(a.type()), cxp, vpY, 0.0f, 0.0f, box, box, box, box);
                if (showItems) {
                    g.setColor(1f, 1f, 1f, 1f);                 // item icons can't alpha-fade
                    g.renderFakeItem(a.icon(), cxp + 5, vpY + 5);
                    g.setColor(1f, 1f, 1f, alpha);
                }
                gearAdvIcons.add(new AdvIcon(a.icon(), a.title(), a.description(), a.type(), new Rect(cxp, vpY, box, box)));
            }
            g.disableScissor();
            g.setColor(1f, 1f, 1f, 1f);
            // Border around the panel — a 2px frame in the advancements palette (drawBorder fades it).
            drawBorder(g, panelX, panelY, panelW, panelH, 0xFF120D08);
            drawBorder(g, panelX + 1, panelY + 1, panelW - 2, panelH - 2, 0xFF8A7355);
            if (scroll) {
                int trackY = panelY + panelH + 1;
                g.fill(vpX, trackY, vpX + viewportW, trackY + 2, fade(0xFF1C1D22));
                int thumbW = Math.max(12, (int) ((long) viewportW * viewportW / contentRowW));
                int thumbX = vpX + (gearAdvMaxScroll > 0 ? (viewportW - thumbW) * gearAdvScroll / gearAdvMaxScroll : 0);
                g.fill(thumbX, trackY, thumbX + thumbW, trackY + 2, fade(0xFF4A443C));
            }
        }

        // "See all advancements" button — beveled, outside the panel, vertically centred beside it.
        int btnX = panelW > 0 ? panelX + panelW + btnGap : panelX;
        int btnY = panelY + (panelH - btnH) / 2;
        g.fill(btnX, btnY, btnX + btnW, btnY + btnH, fade(BTN_BG));
        g.fill(btnX, btnY, btnX + btnW, btnY + 2, fade(BTN_LIGHT));
        g.fill(btnX, btnY, btnX + 2, btnY + btnH, fade(BTN_LIGHT));
        g.fill(btnX, btnY + btnH - 2, btnX + btnW, btnY + btnH, fade(BTN_DARK));
        g.fill(btnX + btnW - 2, btnY, btnX + btnW, btnY + btnH, fade(BTN_DARK));
        if (showItems) g.renderFakeItem(new ItemStack(Items.KNOWLEDGE_BOOK), btnX + 5, btnY + 5);
        this.seeAllRect = new Rect(btnX, btnY, btnW, btnH);

        return panelY + panelH + (scroll ? 8 : 4);
    }

    /** The standalone obtained-frame texture for a tier — blit directly so it fades via setColor. */
    private static ResourceLocation frameTexture(AdvancementType t) {
        String n = switch (t) {
            case CHALLENGE -> "challenge_frame_obtained";
            case GOAL -> "goal_frame_obtained";
            default -> "task_frame_obtained";
        };
        return ResourceLocation.withDefaultNamespace("textures/gui/sprites/advancements/" + n + ".png");
    }

    private int drawLives(GuiGraphics g, DeathStatsPacket s, DeathNarrative n,
                          int left, int w, int cx, int y) {
        drawKicker(g, cx, y, "gui.dungeontrain.death.narr.kicker_lives");
        y += 14;
        y += TRAIN_GAP;
        y = drawQuestion(g, n.livesQuestion(), cx, w, y);
        if (!n.livesSubline().isEmpty()) {
            y = drawCentered(g, styled(n.livesSubline()), cx, w, y, SUBLINE);
            y += 2;
        }
        y = drawNarration(g, n.livesNarration(), cx, w, y);
        y += 10;
        return drawLifetimeTotals(g, s, left, w, y);
    }

    /**
     * The nap farewell's first page: "a life ongoing". The ride count as an ordinal ("The fifth to ride,
     * and not yet to fall.") over the perks sky ({@link #drawNapSky}): one line per previous life, then
     * this life's, still open. The quiet totals line holds only the lives before this one
     * ({@code RunStatsEvents#napPacket}); a first life has none.
     */
    private int drawOngoing(GuiGraphics g, DeathStatsPacket s, int left, int w, int cx, int y) {
        // Every line here sits over the sky's star lines, so each gets a halo in the sky's own colour.
        drawHaloed(g, Component.translatable("gui.dungeontrain.nap.ongoing.kicker"), cx, w, y, KICKER);
        y += 14;
        y += TRAIN_GAP;
        if (s == null) return y;
        long past = Math.max(0L, s.lifeDeaths());
        String locale = Minecraft.getInstance().getLanguageManager().getSelected();
        String nth = LocaleOrdinalWords.forLocale(locale, past + 1L, LocaleOrdinalWords.Gender.MASCULINE);
        String headline = Component.translatable("gui.dungeontrain.nap.ongoing.headline", nth).getString();
        y = drawHaloed(g, styled(headline), cx, w, y + 2, QUESTION) + 2;
        y += 2;
        Component sub = past == 0L ? Component.translatable("gui.dungeontrain.nap.ongoing.subline_first")
            : PluralRules.clause(locale, "gui.dungeontrain.nap.ongoing.subline_past", past);
        y = drawHaloed(g, sub, cx, w, y, NARR);

        int rowY = this.height - 28;
        // The question asks while the paths cycle; once this life's path settles the sky speaks for itself.
        boolean settled = napSky != null && napSky.settled(ongoingStart(), Util.getMillis());
        if (!settled) {
            drawHaloed(g, Component.translatable("gui.dungeontrain.nap.ongoing.question"), cx, w, rowY - 14, NAP_SKY_TEXT);
        }
        if (past > 0L) drawOngoingCards(g, s, y);
        return y;
    }

    /** Width of one "a life ongoing" totals card, and the gap between cards and to the screen edge. */
    private static final int ONGOING_CARD_W = 76, ONGOING_CARD_GAP = 4, ONGOING_CARD_EDGE = 12;
    /** A totals card's height, as {@link #drawCell} draws it. */
    private static final int ONGOING_CARD_H = 26;
    /** The cards appear one at a time: the first this long after the sky's path settles, then one per step. */
    private static final long ONGOING_CARD_DELAY_MS = 300L, ONGOING_CARD_STEP_MS = 450L, ONGOING_CARD_FADE_MS = 500L;
    /** Next Screen and Main Menu show by this long into "a life ongoing", whatever is still coming. */
    private static final long ONGOING_REVEAL_CAP_MS = 12_000L;
    /** Next Screen and Main Menu fade in over this long once the last card is in. */
    private static final long ONGOING_CONTROLS_FADE_MS = 400L;
    /** How far a card rises as it fades in, in GUI pixels. */
    private static final int ONGOING_CARD_RISE = 4;
    /** Below this a card isn't drawn: the font draws near-zero alpha text fully opaque. */
    private static final float ONGOING_CARD_MIN_ALPHA = 0.03f;

    /**
     * The lives before this one, as a column of cards down the right edge of "a life ongoing": how
     * many lives, time aboard, carriages, distance. Centred on the sky's middle but never above {@code textBottom}
     * (the headline lines run wide), each card backed by the sky's colour so the star lines don't
     * show through it. They wait for this life's path to settle on the sky, then fade in one at a
     * time, top first, each rising a little as it comes.
     */
    private void drawOngoingCards(GuiGraphics g, DeathStatsPacket s, int textBottom) {
        List<String[]> cards = ongoingCards(s);
        int columnH = cards.size() * ONGOING_CARD_H + (cards.size() - 1) * ONGOING_CARD_GAP;
        int skyMid = (NAP_SKY_TOP + (this.height - NAP_SKY_BOTTOM_GAP)) / 2;
        int top = Math.max(textBottom + ONGOING_CARD_GAP * 2, skyMid - columnH / 2);
        int centerX = this.width - ONGOING_CARD_EDGE - ONGOING_CARD_W / 2;
        int x = centerX - ONGOING_CARD_W / 2;
        long from = ongoingCardsFrom();
        if (from == Long.MAX_VALUE) return; // the sky is still coming
        long shown = Util.getMillis() - from - ONGOING_CARD_DELAY_MS;
        float pageAlpha = uiAlpha;
        try {
            for (int i = 0; i < cards.size(); i++) {
                float k = Mth.clamp((shown - i * ONGOING_CARD_STEP_MS) / (float) ONGOING_CARD_FADE_MS, 0.0f, 1.0f);
                float cardAlpha = pageAlpha * smooth(k);
                if (cardAlpha < ONGOING_CARD_MIN_ALPHA) continue;
                uiAlpha = cardAlpha;
                int y = top + i * (ONGOING_CARD_H + ONGOING_CARD_GAP) + Math.round((1.0f - smooth(k)) * ONGOING_CARD_RISE);
                g.fill(x, y, x + ONGOING_CARD_W, y + ONGOING_CARD_H, fade(0xFF000000 | NapSkyPainter.BG));
                drawCell(g, centerX, y, cards.get(i)[0], cards.get(i)[1], ONGOING_CARD_W);
            }
        } finally {
            uiAlpha = pageAlpha;
        }
    }

    /** The totals cards, top to bottom, as {value, label key}: lives first, then the lifetime totals. */
    private List<String[]> ongoingCards(DeathStatsPacket s) {
        return List.of(
            new String[] {Long.toString(s.lifeDeaths()), "gui.dungeontrain.nap.ongoing.lbl_lives"},
            new String[] {fmtAboard(s.lifeTrainTicks()), "gui.dungeontrain.death.narr.lbl_total_aboard"},
            new String[] {Long.toString(s.lifeCarriages()), "gui.dungeontrain.death.narr.lbl_carriages"},
            new String[] {fmtDist(s.lifeDistance()), "gui.dungeontrain.death.narr.lbl_distance"});
    }

    /** True while "a life ongoing" is the page on screen in the nap farewell. */
    private boolean onOngoingPage() {
        return nap() && !pages.isEmpty() && pages.get(currentPage).kind() == Kind.ONGOING;
    }

    /** The start of "a life ongoing"'s animation clock: the page's open time, pulled back by any skip. */
    private long ongoingStart() {
        return pageOpenedAtMs - ongoingSkipMs;
    }

    /**
     * When the cards start counting: this life's path settling on the sky, or the page opening when no
     * sky geometry is bundled (nothing will settle). {@link Long#MAX_VALUE} while the sky is still coming.
     */
    private long ongoingCardsFrom() {
        if (napSky != null) return napSky.settledAt(ongoingStart());
        return NapSky.get() == null ? ongoingStart() : Long.MAX_VALUE;
    }

    /**
     * When "a life ongoing" has finished showing itself: the last card fully in, or the path settled
     * when there are no cards (a first life). Never later than {@link #ONGOING_REVEAL_CAP_MS} into the
     * page, so missing stats (the server's send can fail) can't leave the farewell with no way out.
     */
    private long ongoingRevealDoneAt() {
        long cap = ongoingStart() + ONGOING_REVEAL_CAP_MS;
        DeathStatsPacket s = DeathStatsCache.get();
        long from = ongoingCardsFrom();
        if (s == null || from == Long.MAX_VALUE) return cap;
        int cards = s.lifeDeaths() > 0L ? ongoingCards(s).size() : 0;
        if (cards == 0) return Math.min(cap, from);
        return Math.min(cap, from + ONGOING_CARD_DELAY_MS + (cards - 1) * ONGOING_CARD_STEP_MS + ONGOING_CARD_FADE_MS);
    }

    /**
     * How present Next Screen and Main Menu are: on "a life ongoing" they wait for the cards, then
     * fade in; on every other page they are simply there.
     */
    private float ongoingControlsAlpha() {
        if (!onOngoingPage()) return 1.0f;
        long doneAt = ongoingRevealDoneAt();
        return smooth(Mth.clamp((Util.getMillis() - doneAt) / (float) ONGOING_CONTROLS_FADE_MS, 0.0f, 1.0f));
    }

    /**
     * A click on "a life ongoing" before it has finished: jump the sky and the cards to their end, so
     * the controls fade in now. Returns false when there is nothing left to skip.
     */
    private boolean skipOngoingReveal() {
        if (!onOngoingPage()) return false;
        long doneAt = ongoingRevealDoneAt();
        long now = Util.getMillis();
        if (doneAt <= now) return false;
        ongoingSkipMs += doneAt - now;
        return true;
    }

    /**
     * {@code text} centred and wrapped like {@link #drawCentered}, over a soft halo in the nap sky's
     * background colour: rings of copies 1 to {@link #HALO_RINGS} pixels out, fainter further out.
     * The halo copies are unstyled, so styled figures do not tint it.
     */
    private int drawHaloed(GuiGraphics g, Component text, int cx, int w, int y, int color) {
        Component plain = Component.literal(text.getString());
        PoseStack ps = g.pose();
        for (int r = HALO_RINGS; r >= 1; r--) {
            int a = Math.round(0xFF * HALO_ALPHA[r - 1]);
            int halo = fade((a << 24) | NapSkyPainter.BG);
            for (int[] d : HALO_DIRS) {
                ps.pushPose();
                ps.translate(d[0] * r, d[1] * r, 0);
                DeathScreenText.drawCentered(g, this.font, plain, cx, w, y, halo);
                ps.popPose();
            }
        }
        return drawCentered(g, text, cx, w, y, color);
    }

    /**
     * The perks sky behind "a life ongoing" ({@link NapSkyPainter}), filling the screen under the text,
     * the constellation centred in the space between the headline and the footer. Waits for the
     * lifetime stats (the number of past lives).
     */
    private void drawNapSky(GuiGraphics g, long now) {
        DeathStatsPacket s = DeathStatsCache.get();
        if (napSky == null) {
            NapSky sky = NapSky.get();
            if (s == null || sky == null) return;
            UUID player = this.minecraft != null && this.minecraft.getUser() != null
                ? this.minecraft.getUser().getProfileId() : null;
            napSky = new NapSkyPainter(sky, player, s.lifeDeaths(), now ^ System.nanoTime(), napSkyLives(sky));
        }
        double top = NAP_SKY_TOP, bottom = this.height - NAP_SKY_BOTTOM_GAP;
        double size = Math.min(this.width - 24, (bottom - top) * 1.3);
        double cy = (top + bottom) / 2.0 + size * 0.04;
        napSky.render(g, this.width, this.height, this.width / 2.0, cy, size, ongoingStart(), now, uiAlpha);
    }

    /**
     * The perk history the nap sky draws: past lives' activated perks and this life's so far. The plain
     * sky ({@link NapSkyLives#NONE}) while perks are off.
     */
    private NapSkyLives napSkyLives(NapSky sky) {
        boolean on = games.brennan.dungeonperks.perks.PerksGate.isOnClient();
        if (!on || this.minecraft == null || this.minecraft.player == null) {
            return NapSkyLives.NONE;
        }
        NapSkyStars stars = NapSkyStars.match(sky,
            games.brennan.dungeonperks.perks.PerkTreeLoader.get());
        return NapSkyLives.of(sky, stars,
            PerkClientLives.get().lives(),
            games.brennan.dungeonperks.perks.Perks.state(this.minecraft.player).active().keySet(), true);
    }

    /** The six lifetime text tiles and the 3×3 icon grid, shared by "all your lives" and "a life ongoing". */
    private int drawLifetimeTotals(GuiGraphics g, DeathStatsPacket s, int left, int w, int y) {
        if (s != null) {
            // Left: the six lifetime text tiles (narrowed, 3 cols × 2 rows). Right: a 3×3 hover-icon
            // grid, top-aligned with the tiles, so the icons sit beside — not below — the text.
            int igap = 4;
            int gridW = 3 * SLOT + 2 * igap;      // 3-column icon grid width
            int gridGap = 14;                     // gap between the text tiles and the icon grid
            int leftW = w - gridW - gridGap;      // region the six text tiles share
            int colW = leftW / 3;
            int cellW = colW - 8;                 // narrower than the old full-width 96
            int c0 = left + colW / 2;
            int c1 = left + colW + colW / 2;
            int c2 = left + 2 * colW + colW / 2;
            drawCell(g, c0, y, fmtAboard(s.lifeTrainTicks()), "gui.dungeontrain.death.narr.lbl_total_aboard", cellW);
            drawCell(g, c1, y, Long.toString(s.lifeCarriages()), "gui.dungeontrain.death.narr.lbl_carriages", cellW);
            drawCell(g, c2, y, fmtDist(s.lifeDistance()), "gui.dungeontrain.death.narr.lbl_distance", cellW);
            int y2 = y + 30;
            drawCell(g, c0, y2, Long.toString(s.lifeDeaths()), "gui.dungeontrain.death.narr.lbl_deaths", cellW);
            drawCell(g, c1, y2, Long.toString(s.lifeFriends()), "gui.dungeontrain.death.narr.lbl_friends", cellW);
            drawCell(g, c2, y2, Long.toString(s.lifeBooks()), "gui.dungeontrain.death.narr.lbl_books", cellW);
            // 3×3 icon grid, right-aligned to the content and top-aligned with the tiles.
            drawLifeIcons(g, s, left + w - gridW, y, igap);
            y = y2 + 30;
        }
        return y;
    }

    /** One lifetime icon-row cell: its icon (null ⇒ the heart sprite), its count string, its tooltip key. */
    private record LifeIcon(ItemStack icon, String count, String tipKey) {}

    /**
     * The all-lives icon block: nine compact hover-labelled item icons for lifetime totals, laid out
     * as a fixed 3×3 grid whose top-left is {@code (gridLeft, gridTop)}. Each cell reuses the GEAR
     * cargo-icon style (slot + item + count decoration); "hearts lost" draws the vanilla heart sprite
     * with a manual count. Captures a {@link Rect} per cell into {@link #lifeStats} for
     * {@link #drawLivesTooltips}. Fill order is row-major: cargo/health, then combat, then social/meta.
     */
    private void drawLifeIcons(GuiGraphics g, DeathStatsPacket s, int gridLeft, int gridTop, int gap) {
        boolean show = settled();
        long hearts = Math.round(s.lifeDamageTaken() / 2.0);   // damage-taken health points → hearts
        List<LifeIcon> icons = List.of(
            new LifeIcon(new ItemStack(Items.WRITABLE_BOOK), compact(s.lifeBooksWritten()),        "tip_life_written"),
            new LifeIcon(new ItemStack(Items.CHEST),         compact(s.lifeContainers()),          "tip_life_chests"),
            new LifeIcon(null,                               compact(hearts),                      "tip_life_hearts"),
            new LifeIcon(new ItemStack(Items.IRON_SWORD),    compact(Math.round(s.lifeDamageDealt())), "tip_life_damage"),
            new LifeIcon(new ItemStack(Items.ROTTEN_FLESH),  compact(s.lifeMobKills()),            "tip_life_mobs"),
            new LifeIcon(new ItemStack(Items.SKELETON_SKULL), compact(s.lifePlayersKilled()),       "tip_life_pmkills"),
            new LifeIcon(new ItemStack(Items.PLAYER_HEAD),   compact(s.lifePlayersEncountered()),  "tip_life_others"),
            new LifeIcon(new ItemStack(Items.ECHO_SHARD),    compact(s.lifeEchos()),               "tip_life_echos"),
            new LifeIcon(new ItemStack(Items.KNOWLEDGE_BOOK),compact(s.lifeAdvancements()),        "tip_life_adv")
        );
        int cols = 3;
        for (int i = 0; i < icons.size(); i++) {
            LifeIcon e = icons.get(i);
            int x = gridLeft + (i % cols) * (SLOT + gap);
            int y = gridTop + (i / cols) * (SLOT + gap);
            drawSlot(g, x, y);
            if (show) {
                if (e.icon() != null) {
                    g.renderItem(e.icon(), x + 1, y + 1);
                    g.renderItemDecorations(this.font, e.icon(), x + 1, y + 1, e.count());
                } else {
                    g.blitSprite(HEART_SPRITE, x + 1, y + 1, 16, 16);
                    int tw = this.font.width(e.count());
                    g.drawString(this.font, e.count(), x + SLOT - 1 - tw, y + SLOT - 8, 0xFFFFFF);
                }
            }
            lifeStats.add(new LifeStat(new Rect(x, y, SLOT, SLOT), "gui.dungeontrain.death.narr." + e.tipKey()));
        }
    }

    /** Compact a lifetime total to ≤4 chars so it fits the icon-count corner (9999 / 12k / 3m / 1b). */
    private static String compact(long v) {
        if (v < 10_000) return Long.toString(v);
        if (v < 1_000_000) return (v / 1000) + "k";
        if (v < 1_000_000_000) return (v / 1_000_000) + "m";
        return (v / 1_000_000_000) + "b";
    }

    /** All-lives icon-row hover tooltips — one label at a time, from the {@link #lifeStats} regions. */
    private void drawLivesTooltips(GuiGraphics g, int mouseX, int mouseY) {
        for (LifeStat st : lifeStats) {
            if (st.rect().has(mouseX, mouseY)) {
                g.renderTooltip(this.font, Component.translatable(st.tipKey()), mouseX, mouseY);
                return;
            }
        }
    }

    /** The page after a submitted bug report: the response card ("already fixed", lag tips, update). */
    private int drawBugResponse(GuiGraphics g, int left, int w, int cx, int y) {
        drawKicker(g, cx, y, "gui.dungeontrain.death.narr.kicker_upgrades");
        y += 14;
        y += TRAIN_GAP;
        if (bugCard == null) return y;
        // Wider than the page column: the card carries buttons and release titles.
        int cardW = Math.max(w, Math.min(this.width - 24, 460));
        return bugCard.render(g, this.font, bugCardChrome, cx, cardW, y) + 4;
    }

    /** A "you already have this" note from Brennan, after the answer that asked for it. */
    private int drawNote(GuiGraphics g, Page page, int left, int w, int cx, int y) {
        drawKicker(g, cx, y, "gui.dungeontrain.known_feature.kicker");
        y += 14;
        y += TRAIN_GAP;
        KnownFeature note = noteFor(page);
        if (note == null) return y;
        y = drawQuestion(g, KnownFeatureNotes.title(note).getString(), cx, w, y);
        y += 6;
        for (Component paragraph : KnownFeatureNotes.paragraphs(note)) {
            y = drawCentered(g, paragraph, cx, w, y, NARR);
            y += 6;
        }
        Component label = KnownFeatureNotes.buttonLabel(note);
        if (label != null) {
            y += 4;
            int bw = Math.max(140, this.font.width(label) + 24);
            noteActionRect = drawBevel(g, cx - bw / 2, y, bw, 20, label, BTN_BG, BTN_LIGHT, BTN_DARK, BTN_TEXT);
            y += 26;
        }
        return y;
    }

    private int drawSurvey(GuiGraphics g, SurveyQuestionPayload.Entry e, int left, int w, int cx, int y) {
        scoreRects.clear();
        drawKicker(g, cx, y, "gui.dungeontrain.death.narr.kicker_ledger");
        y += 14;
        y += TRAIN_GAP;
        // The first survey question keeps the calm "ledger" intro; the second (and any later)
        // question switches to a more urgent plea. drawSurvey only runs for the current page, so
        // the survey's ordinal is how many SURVEY pages occur up to and including this one.
        int surveyOrdinal = 0;
        for (int i = 0; i <= currentPage && i < pages.size(); i++) {
            if (pages.get(i).kind() == Kind.SURVEY) surveyOrdinal++;
        }
        String introKey;
        if (e != null && e.id().equals(BUG_REPORT_ID)) {
            // The bug question is practical, not an emotional feedback plea — use its own short intro.
            introKey = "gui.dungeontrain.death.narr.bug_intro";
        } else if (surveyOrdinal <= 1) {
            introKey = "gui.dungeontrain.death.narr.survey_intro";
        } else {
            if (surveyIntro2Choice < 0) {
                surveyIntro2Choice = ThreadLocalRandom.current().nextInt(SURVEY_INTRO_2_KEYS.length);
            }
            introKey = SURVEY_INTRO_2_KEYS[surveyIntro2Choice];
        }
        y = drawCentered(g, Component.translatable(introKey), cx, w, y, NARR);
        y += 6;
        if (e != null) {
            // Localize the prompt for display via DiscordPresence's derived survey key (falling back
            // to the literal, which still drives the Discord embed + the answer-matching logic below).
            y = drawQuestion(g, Component.translatableWithFallback(SurveyKeys.promptKey(e.id()), e.prompt()).getString(), cx, w, y);
            y += 4;
            int selected = scores.getOrDefault(e.id(), -1);
            if (!e.options().isEmpty()) {
                // Multiple-choice: labelled tiles in a single row across the content width. The chosen
                // 0-based index is stored as the score.
                List<String> options = e.options();
                int n = options.size();
                int gap = 4;
                int cellW = (w - (n - 1) * gap) / n;
                int tileH = 20;
                int sx = cx - w / 2;
                for (int i = 0; i < n; i++) {
                    int value = e.scaleMin() + i; // scaleMin is 0 for choices → value is the index
                    int tx = sx + i * (cellW + gap);
                    boolean sel = selected == value;
                    g.fill(tx, y, tx + cellW, y + tileH, fade(sel ? BTN_PRI_BG : SCORE_BG));
                    drawBorder(g, tx, y, cellW, tileH, sel ? BTN_PRI_LIGHT : SCORE_BORDER);
                    drawCenteredStr(g, games.brennan.dungeontrain.hack.BugOptionLabels.component(e.id(), i, options.get(i)).getString(),
                            tx + cellW / 2, y + (tileH - this.font.lineHeight) / 2 + 1,
                            sel ? 0xFFFFFFFF : SCORE_TEXT);
                    scoreRects.add(new Rect(tx, y, cellW, tileH));
                }
                y += tileH + 8;
            } else if (e.scaleMax() >= e.scaleMin()) {
                // The 0–N rating row — only for scale questions. A text question
                // (scaleMax < scaleMin) shows no tiles; its answer box is the sole input.
                int n = e.scaleMax() - e.scaleMin() + 1;
                int tile = 22, gap = 4;
                int rowW = n * tile + (n - 1) * gap;
                int sx = cx - rowW / 2;
                for (int i = 0; i < n; i++) {
                    int score = e.scaleMin() + i;
                    int tx = sx + i * (tile + gap);
                    boolean sel = selected == score;
                    g.fill(tx, y, tx + tile, y + tile, fade(sel ? BTN_PRI_BG : SCORE_BG));
                    drawBorder(g, tx, y, tile, tile, sel ? BTN_PRI_LIGHT : SCORE_BORDER);
                    drawCenteredStr(g, Integer.toString(score), tx + tile / 2, y + (tile - this.font.lineHeight) / 2 + 1, sel ? 0xFFFFFFFF : SCORE_TEXT);
                    scoreRects.add(new Rect(tx, y, tile, tile));
                }
                y += tile + 8;
            }
            if (e.allowComment() && commentBox != null) {
                int boxW = Math.min(w, 256);
                // Once the note overflows one line the box becomes a text area: the screen's width, and the
                // page's free room (last frame's measure) in height, so nothing is pushed under the footer.
                if (commentBox instanceof games.brennan.dungeontrain.client.widget.ExpandingEditBox grow) {
                    grow.setBaseWidth(boxW);
                    grow.setMaxHeight(commentBox.getHeight() + freeRoom() - COMMENT_ROOM_SLACK);
                    // Full screen from the box's corner, only where this page is the window's screen.
                    boolean canFull = this.minecraft != null && this.minecraft.screen == this && !onTv();
                    grow.setOnFullscreen(canFull ? () -> openNoteFullscreen(e) : null);
                    if (grow.isExpanded()) boxW = Math.max(boxW, this.width - 40);
                }
                commentBox.setX(cx - boxW / 2);
                commentBox.setY(y);
                commentBox.setWidth(boxW);
                y += commentBox.getHeight() + 6;
            }
            // Privacy notice: only when the bug question has a real-bug option selected (not "No"),
            // warning that recent logs will be attached. For "Lag" the notice also mentions the
            // system-spec summary that gets collected to diagnose performance.
            if (e.id().equals(BUG_REPORT_ID) && selected >= 0 && selected < e.options().size()
                    && !e.options().get(selected).equalsIgnoreCase("No")) {
                String noticeKey = e.options().get(selected).equalsIgnoreCase("Lag")
                        ? "gui.dungeontrain.death.narr.bug_log_notice_lag"
                        : "gui.dungeontrain.death.narr.bug_log_notice";
                y = drawCentered(g, Component.translatable(noticeKey), cx, w, y, SUBLINE);
                y += 4;
            }
            // Only from the second time this question is put in front of someone who already
            // answered it — a first ask has nothing to opt out of yet.
            if (answeredForms.contains(e.id())) {
                y = drawDontShowAgain(g, e.id(), cx, y);
            }
        }
        return y;
    }

    /**
     * The "support the line" ledger page — narration plea, then (once the relay summary arrives)
     * stat tiles for money raised / running cost / the player's own contribution, a monthly donor
     * leaderboard, and a green Donate button. Reads {@link DonationSummaryCache} live each frame;
     * a late fetch simply fills in. Kept graceful when the summary is null (loading / offline).
     */
    private int drawDonate(GuiGraphics g, int left, int w, int cx, int y, int mouseX, int mouseY) {
        drawKicker(g, cx, y, "gui.dungeontrain.death.narr.kicker_donate");
        y += 14;
        y += TRAIN_GAP;

        DonationSummaryClient.Summary s = DonationSummaryCache.get();
        // Resolved before the narration, not with the tiles below, because the pitch itself quotes
        // the week's work. The summary may still be loading — the figures fall back to the numbers
        // baked into this jar, which are known before any fetch starts, so the opening line does
        // not have to wait on the network to say something true.
        UpdateStats.Figures updates = UpdateStats.current(s == null ? null : s.updates());

        // The pitch names the week when the week is worth naming; below that threshold it opens
        // with the plain line, which is the sentence this page has always had.
        y = drawNarration(g, donateIntro(updates), cx, w, y);
        y += 8;

        if (s == null) {
            y = drawCentered(g, Component.translatable("gui.dungeontrain.death.narr.donate_loading"), cx, w, y, SUBLINE);
            y += 10;
            int bw = 180;
            donateRect = drawBevel(g, cx - bw / 2, y, bw, 22,
                    Component.translatable("gui.dungeontrain.death.narr.donate_button"),
                    BTN_PRI_BG, BTN_PRI_LIGHT, BTN_DARK, 0xFFFFFFFF);
            return y + 28;
        }

        // The ask, and whether the server bill behind it is already paid for this month. Once it is,
        // the ask becomes the next rung's cost and the settled bill turns blue — a bill that is
        // paid, not one still being asked for.
        Goal activeGoal = FundingGoals.active(s.goals(), s.activeGoalId());
        Goal serverCosts = FundingGoals.byId(s.goals(), FundingGoals.RUNNING_COSTS);
        boolean serverCostsMet = serverCosts != null && serverCosts.complete()
                && activeGoal != null && !FundingGoals.RUNNING_COSTS.equals(activeGoal.id());

        // Absent when neither the relay nor this jar knows a count. (The figures behind the card
        // were resolved above — the opening line quotes them too.)
        boolean updatesCard = UpdateStats.hasCount(updates);

        // Every funded rung the grid has no slot for, ticked off on one line above it — but the
        // two rungs the page itself is built around are excluded outright, tiled or not. Both the
        // server bill and the current ask tell their own story more plainly through the ask card
        // itself, which turns blue and ticks when its rung is settled, so a line repeating that is
        // a line the page didn't need. With the standard two-rung ladder this empties the line
        // entirely in every state, and it takes no height at all.
        List<String> tiled = new ArrayList<>();
        tiled.add(FundingGoals.RUNNING_COSTS);
        if (activeGoal != null) tiled.add(activeGoal.id());
        List<Goal> done = FundingGoals.completed(s.goals(), tiled);
        if (!done.isEmpty()) {
            MutableComponent line = Component.empty();
            for (int i = 0; i < done.size(); i++) {
                if (i > 0) line.append(Component.literal(" · "));
                line.append(Component.literal("✓ ")).append(FundingGoals.doneLabel(done.get(i)));
            }
            y = drawCentered(g, line, cx, w, y, GOAL_DONE);
            y += 4;
        }

        // Two columns below the narration: the money on the left (explicitly labelled costs, the
        // cost figures tinted orange), the supporters' names scrolling down the right side. The
        // Contribute button sits in the fourth (bottom-right) tile slot.
        int gap = 10;
        int colW = (w - gap) / 2;
        int rightX = left + colW + gap;

        // ---- Left block: 2x2 grid — the ask leads, Contribute closes, an arm deals the middle ----
        //
        // Slot 1 is always the ask and slot 4 is always Contribute. An arm that could drop the ask
        // would produce a page asking for money without saying what for, and a Contribute button
        // that moved between arms would confound the very click the experiment measures. What
        // varies is slots 2 and 3: two of five cards, chosen by DonateCards from the arm this
        // player's uuid buckets into. Every failure path — no relay, no experiment, an unknown arm
        // — lands on the control arm, which is the page exactly as it shipped.
        int cellGap = 4;
        int cellW = (colW - cellGap) / 2;
        int lc0 = left + cellW / 2;
        int lc1 = left + cellW + cellGap + cellW / 2;
        int ly = y + 30;
        String costValue = s.monthlyCostUsd() >= 0 ? fmtUsd(s.monthlyCostUsd()) : "?";

        // Slot 1 — the ask. One card with three renderings, picked off the ladder: the running cost
        // in orange while the bill is what is being asked for; the next rung's cost in orange, with
        // its progress along the foot, once the bill is settled; and the same tile ticked and blue
        // when that rung is funded too.
        boolean askSettled = activeGoal != null && activeGoal.complete();
        if (!serverCostsMet) {
            costTile(g, lc0, y, cellW, costValue,
                    "gui.dungeontrain.death.narr.lbl_running_cost",
                    "gui.dungeontrain.death.narr.tip_monthly_cost", COST);
        } else if (askSettled) {
            checkedCostTile(g, lc0, y, cellW, fmtUsd(activeGoal.targetAud()),
                    FundingGoals.label(activeGoal), FundingGoals.tipKey(activeGoal), GOAL_MET);
            drawTileProgress(g, lc0, y, cellW, activeGoal.percent());
        } else {
            costTile(g, lc0, y, cellW, fmtUsd(activeGoal.targetAud()),
                    FundingGoals.label(activeGoal), FundingGoals.tipKey(activeGoal), COST);
            drawTileProgress(g, lc0, y, cellW, activeGoal.percent());
        }

        // Slots 2 and 3 — the experiment's. A card whose figure this client does not have leaves
        // its cell empty rather than being swapped for another: substituting would mean a player
        // recorded in one arm had actually been shown a different page.
        int percent = activeGoal != null ? activeGoal.percent() : s.percentCovered();
        long lastCommitAt = s.activity() == null ? 0L : s.activity().lastCommitAtMs();
        Instant nowInstant = Instant.now();
        DonateCards.Availability availability = new DonateCards.Availability(
                percent >= 0,
                updatesCard,
                DevHours.known(DevHours.hours()),
                LastActive.known(lastCommitAt, nowInstant),
                true); // the month's takings are always a number, even when that number is zero
        List<DonateCards.Card> variable = DonateCards.slots(donateArm(s), availability);
        for (int i = 0; i < variable.size(); i++) {
            int cx2 = i == 0 ? lc1 : lc0;
            int cy2 = i == 0 ? y : ly;
            switch (variable.get(i)) {
                case COVERED -> costTile(g, cx2, cy2, cellW, percent + "%",
                        Component.translatable("gui.dungeontrain.death.narr.lbl_covered"),
                        "gui.dungeontrain.death.narr.tip_covered", VALUE);
                case UPDATES -> updatesTile(g, cx2, cy2, cellW, updates, mouseX, mouseY);
                case HOURS -> costTile(g, cx2, cy2, cellW, DevHours.value(),
                        "gui.dungeontrain.death.narr.lbl_hours",
                        "gui.dungeontrain.death.narr.tip_hours", VALUE);
                case LAST_ACTIVE -> lastActiveTile(g, cx2, cy2, cellW, lastCommitAt, nowInstant);
                case RAISED -> costTile(g, cx2, cy2, cellW, fmtUsd(s.monthlyRaisedUsd()),
                        "gui.dungeontrain.death.narr.lbl_raised_month",
                        "gui.dungeontrain.death.narr.tip_raised", VALUE);
            }
        }
        // Contribute button in place of the old "your total" tile.
        donateRect = drawBevel(g, lc1 - cellW / 2, ly, cellW, 26,
                Component.translatable("gui.dungeontrain.death.narr.donate_button"),
                BTN_PRI_BG, BTN_PRI_LIGHT, BTN_DARK, 0xFFFFFFFF);
        int leftBottom = ly + 30;

        // ---- Right block: supporter names, scrollable, amount right-aligned. Patreon tinted. ----
        drawCenteredStr(g, Component.translatable("gui.dungeontrain.death.narr.lbl_leaderboard_monthly"),
                rightX + colW / 2, y, KICKER);
        int listTop = y + 12;
        // Down to just above the footer's buttons, so the names use the room under the tiles; never
        // shorter than the left block.
        int listBottom = Math.max(leftBottom, this.height - 28 - DONATE_LIST_FOOT_GAP);
        int listH = Math.max(this.font.lineHeight + 2, listBottom - listTop);
        int rowH = this.font.lineHeight + 2;
        List<DonationSummaryClient.Entry> board = s.monthly();
        donateListMaxScroll = Math.max(0, board.size() * rowH - listH);
        // Ease the drawn offset toward the wheel target (clamped) — a smooth glide, not a jump.
        donateScrollTarget = Math.max(0f, Math.min(donateListMaxScroll, donateScrollTarget));
        donateScroll += (donateScrollTarget - donateScroll) * 0.4f;
        if (Math.abs(donateScrollTarget - donateScroll) < 0.5f) donateScroll = donateScrollTarget;
        donateListViewport = new Rect(rightX, listTop, colW, listH);
        g.enableScissor(rightX, listTop, rightX + colW, listTop + listH);
        int ry = listTop - Math.round(donateScroll);
        for (DonationSummaryClient.Entry e : board) {
            String amt = fmtUsd(e.amountUsd());
            int amtW = this.font.width(amt);
            String name = this.font.plainSubstrByWidth(e.name(), colW - amtW - 8);
            int color = "patreon".equals(e.source()) ? QUESTION : VALUE;
            g.drawString(this.font, name, rightX, ry, fade(color), false);
            g.drawString(this.font, amt, rightX + colW - amtW, ry, fade(color), false);
            ry += rowH;
        }
        g.disableScissor();
        // Faint ▾ affordance when more names lie below the fold.
        if (donateScroll < donateListMaxScroll - 0.5f) {
            drawCenteredStr(g, "▾", rightX + colW / 2, listTop + listH - this.font.lineHeight + 1, KICKER);
        }

        return Math.max(leftBottom, listTop + listH) + 10;
    }

    /**
     * The engine room's opening pitch. When the week is worth naming it leads with the work — "The
     * rails do not lay themselves. 117 changes were laid this week alone." — and otherwise it is the
     * plain line this page has always opened with.
     *
     * <p>The figure is wrapped in the narration's number sentinels so {@link #styled} renders the
     * digits white against the muted prose, the same treatment every other number in this screen's
     * narration gets. The word beside it stays muted: the sentinels close before it.</p>
     */
    private String donateIntro(UpdateStats.Figures updates) {
        if (!UpdateStats.hasWeekPitch(updates)) {
            return Component.translatable("gui.dungeontrain.death.narr.donate_intro").getString();
        }
        String figure = DeathScreenText.NUM_START + UpdateStats.groupedWeek(updates) + DeathScreenText.NUM_END;
        Component clause = UpdateStats.changesClause(updates, ClientLanguage.selected(), figure);
        return Component.translatable("gui.dungeontrain.death.narr.donate_intro_updates", clause)
                .getString();
    }

    /**
     * This player's A/B assignment for the donation page, resolved once per screen and cached in
     * {@link #donateAssignment} so the layout cannot change under the cursor mid-page.
     *
     * <p>Assignment is a hash of the relay's salt, the experiment id and this player's own uuid
     * (see {@link DonateExperiment}) — stable across sessions, and computed here rather than
     * requested, so the summary fetch stays anonymous.</p>
     */
    private DonateCards.Arm donateArm(DonationSummaryClient.Summary s) {
        resolveDonateAssignment(s);
        return donatePair;
    }

    /**
     * Pick this player's arm — and, in the rotating arm, this death's pair — and label the funnel
     * with them. Idempotent, and deliberately called from the screen's OPEN path rather than only
     * from the draw path.
     *
     * <p>It used to run on the first paint of the donation page, which was too late by one event:
     * the page's own {@code open} fires when the player navigates to it, so {@code reached_donate}
     * — the denominator of every per-arm rate — went out carrying no arm at all. Resolving at open
     * needs no network of its own, because the summary is normally already in
     * {@link DonationSummaryCache} from the title-screen prefetch; when it is not, the draw path
     * still resolves as a fallback and only that first page event goes unlabelled.</p>
     */
    private void resolveDonateAssignment(DonationSummaryClient.Summary s) {
        // Once per screen. The draw path calls this every frame, so a rotation advanced here
        // without the latch would deal a new pair sixty times a second.
        if (donatePair != null || s == null) return;
        UUID uuid = this.minecraft != null && this.minecraft.getUser() != null
                ? this.minecraft.getUser().getProfileId() : null;
        donateAssignment = DonateExperiment.resolve(s.experiment(), uuid, DonateCards.knownArms());
        DonateCards.Arm assigned = DonateCards.armOf(donateAssignment.arm());
        // A dev override changes what is DRAWN and never what is reported: the telemetry below
        // keeps the arm this player actually belongs to, so flipping through layouts cannot
        // write rows claiming clicks for an arm nobody was assigned.
        DonateCards.Arm forced = DonateArmOverride.get();
        DonateCards.Arm drawing = forced != null ? forced : assigned;
        // The rotating arm shows a different one of the five pairs each death. The offset
        // spreads where players start in that cycle — see DonateCards.pairFor.
        donatePair = DonateCards.drawnPair(drawing, DonateRotationCounter.next(),
                uuid == null ? 0 : Math.floorMod(uuid.hashCode(), DonateCards.FIXED.size()));
        // Label the funnel from here on. Every death-screen event carries the arm, not just the
        // Contribute click, so a difference can be traced to where in the page it happened. The
        // pair rides alongside it for the rotating arm, whose arm id alone cannot say what was
        // on screen.
        if (!foreign) UiAnalytics.setVariant(donateAssignment.experimentId(), donateAssignment.arm(),
                assigned.rotating() ? donatePair.id() : null);
    }

    /**
     * The Last Active card: "3 hours" over "Last Active" — how long ago work last landed on the
     * project. Drawn only when the relay served a usable timestamp; see {@link LastActive} for why
     * an old figure is shown as-is while an unknown one is withheld.
     */
    private void lastActiveTile(GuiGraphics g, int centerX, int y, int cw, long lastCommitAtMs,
                                Instant now) {
        Rect rect = new Rect(centerX - cw / 2, y, cw, 26);
        drawCell(g, centerX, y, LastActive.value(lastCommitAtMs, now).getString(),
                LastActive.label(), cw, VALUE);
        donateTips.add(new TileTip(rect, LastActive.tooltip(lastCommitAtMs, now)));
    }

    /**
     * The updates card: "765" over "Updates this week". Hovering swaps the span to the longest one
     * on offer — a year, or the project's own age while it is younger — so the same tile answers
     * both "is this thing alive?" and "how much has it had done to it?". The tooltip says how long
     * ago the newest release went out.
     *
     * <p>The hover is read here rather than in the tooltip pass because it changes what is DRAWN,
     * not just what is explained; it honours {@link #settled()} for the same reason the tooltips
     * do — nothing on this page reacts to the cursor while it is still fading in.</p>
     */
    private void updatesTile(GuiGraphics g, int centerX, int y, int cw,
                             UpdateStats.Figures f, int mouseX, int mouseY) {
        Rect rect = new Rect(centerX - cw / 2, y, cw, 26);
        boolean hovered = settled() && rect.has(mouseX, mouseY);
        drawCell(g, centerX, y, UpdateStats.value(f, hovered).getString(),
                UpdateStats.label(f, hovered), cw, VALUE);
        donateTips.add(new TileTip(rect, UpdateStats.tooltip(f, java.time.Instant.now())));
    }

    /** A cost/stat tile plus its hover-tooltip region (rendered when the page is settled). */
    private void costTile(GuiGraphics g, int centerX, int y, int cw, String value,
                          String labelKey, String tipKey, int valueColor) {
        costTile(g, centerX, y, cw, value, Component.translatable(labelKey), tipKey, valueColor);
    }

    /**
     * As above, for a label that is not a translation key — a relay-served funding goal this jar
     * has no translation for renders its English label verbatim rather than not at all.
     */
    private void costTile(GuiGraphics g, int centerX, int y, int cw, String value,
                          Component label, String tipKey, int valueColor) {
        costTile(g, centerX, y, cw, value, label, Component.translatable(tipKey), valueColor);
    }

    /** As above, for a tooltip that had to be built rather than looked up. */
    private void costTile(GuiGraphics g, int centerX, int y, int cw, String value,
                          Component label, Component tip, int valueColor) {
        drawCell(g, centerX, y, value, label, cw, valueColor);
        donateTips.add(new TileTip(new Rect(centerX - cw / 2, y, cw, 26), tip));
    }

    /**
     * A tile whose label carries a green ✓ — this one is paid off. The tick is its own string
     * rather than a styled sibling of the label so it honours {@link #fade}; a Style colour would
     * ignore the page's alpha and pop in ahead of everything around it.
     */
    private void checkedCostTile(GuiGraphics g, int centerX, int y, int cw, String value,
                                 String labelKey, String tipKey, int valueColor) {
        checkedCostTile(g, centerX, y, cw, value, Component.translatable(labelKey), tipKey, valueColor);
    }

    /**
     * As above, for a label that is not a translation key — a relay-served goal this jar has no
     * translation for still renders, the same way {@link #costTile} handles it.
     */
    private void checkedCostTile(GuiGraphics g, int centerX, int y, int cw, String value,
                                 Component label, String tipKey, int valueColor) {
        int ch = 26;
        int x = centerX - cw / 2;
        g.fill(x, y, x + cw, y + ch, fade(TILE_BG));
        drawBorder(g, x, y, cw, ch, TILE_BORDER);
        drawCenteredStr(g, value, centerX, y + 4, valueColor);
        int startX = centerX - (CHECK_W + this.font.width(label)) / 2;
        int ly = y + 4 + this.font.lineHeight + 1;
        drawCheckGlyph(g, startX, ly + 1);
        g.drawString(this.font, label, startX + CHECK_W, ly, fade(LABEL), false);
        donateTips.add(new TileTip(new Rect(x, y, cw, ch), Component.translatable(tipKey)));
    }

    /** Advance of {@link #drawCheckGlyph}: the 8px mark plus the gap before the label. */
    private static final int CHECK_W = 11;

    /**
     * A chunky ✓, drawn as 2×2 pixel blocks rather than the font's glyph — at this size the
     * typeset tick is a hairline that disappears against the tile. Blocks also mean {@link #fade}
     * applies (fills honour it where a glyph's Style colour would not), so it fades in with the
     * rest of the page.
     */
    private void drawCheckGlyph(GuiGraphics g, int x, int y) {
        int c = fade(GOAL_CHECK);
        // Short stroke down-right into the elbow, then the long stroke back up.
        for (int i = 0; i < 3; i++) g.fill(x + i, y + 2 + i, x + i + 2, y + 4 + i, c);
        for (int i = 0; i < 4; i++) g.fill(x + 3 + i, y + 3 - i, x + 5 + i, y + 5 - i, c);
    }

    /**
     * Progress toward the current goal, as a 2px bar along the foot of its tile (inside the
     * border, under the label). Clamped to 0–100: a relay that reports an over-funded rung fills
     * the bar rather than overrunning the tile.
     */
    private void drawTileProgress(GuiGraphics g, int centerX, int y, int cw, int percent) {
        int x0 = centerX - cw / 2 + 1;
        int x1 = centerX + cw / 2 - 1;
        int top = y + 26 - 3;
        g.fill(x0, top, x1, top + 2, fade(GOAL_BAR_TRACK));
        int p = Math.max(0, Math.min(100, percent));
        int filled = Math.round((x1 - x0) * (p / 100f));
        if (filled > 0) g.fill(x0, top, x0 + filled, top + 2, fade(GOAL_BAR_FILL));
    }

    private int drawPlatform(GuiGraphics g, DeathNarrative n, int left, int w, int cx, int y) {
        drawKicker(g, cx, y, "gui.dungeontrain.death.narr.kicker_platform");
        y += 14;
        y += TRAIN_GAP;
        // Fallback so the final page is never blank — e.g. a low-deaths Free Play
        // (creative) death where no conditioned platform lore entry matched.
        String platformNarration = n.platformNarration();
        if (n.platformQuestion().isEmpty() && platformNarration.isEmpty() && n.platformEpitaph().isEmpty()) {
            platformNarration = Component.translatable("gui.dungeontrain.death.narr.platform_fallback").getString();
        }
        y = drawQuestion(g, n.platformQuestion(), cx, w, y);
        y = drawNarration(g, platformNarration, cx, w, y);
        if (!n.platformEpitaph().isEmpty()) {
            y += 6;
            y = drawCentered(g, styled(n.platformEpitaph()), cx, w, y, SUBLINE);
        }
        y += 14;
        // Board anew — the prominent action, front and centre under the epitaph. Hold
        // Shift to preserve the current game mode instead of forcing Survival — the
        // button turns blue to signal that. On a server it is vanilla's Respawn instead,
        // where Shift means nothing (see runEndLabel).
        boolean shiftHeld = Screen.hasShiftDown();
        // Before the tribute room the big button is Done, into the room, and Exit is the top bar's alone.
        // Before the tribute room and in it the big button is Done: no new run from the recap itself.
        boolean beforeRoom = beforeRoom() || inRoom();
        boolean shiftReboard = shiftHeld && !remote() && !beforeRoom;
        int baW = 180, baH = 22;
        // Out of date on this launcher: an "Update to vX" button rides beside Board anew.
        Optional<FullSemver> update = updateTarget();
        Component updateLabel = update.map(v -> (Component) Component.translatable(
                "gui.dungeontrain.death.update_button", v.toString())).orElse(null);
        int upW = updateLabel != null ? this.font.width(updateLabel) + 20 : 0;
        int gap = updateLabel != null ? 6 : 0;
        int bx = cx - (baW + gap + upW) / 2;
        boardAnewRect = foreign ? null : drawBevel(g, bx, y, baW, baH,
                beforeRoom ? Component.translatable("gui.done") : runEndLabel(false),
                shiftReboard ? BTN_PRI_SHIFT_BG : BTN_PRI_BG,
                shiftReboard ? BTN_PRI_SHIFT_LIGHT : BTN_PRI_LIGHT,
                BTN_DARK, 0xFFFFFFFF);
        if (updateLabel != null && !foreign) {
            updateRect = drawBevel(g, bx + baW + gap, y, upW, baH, updateLabel,
                    BTN_UPD_BG, BTN_UPD_LIGHT, BTN_DARK, 0xFFFFFFFF);
        }
        // Another player's recap on a tribute TV: none of the ways out are the viewer's. Leave the
        // line would take them out of their own world, so the page ends at the epitaph.
        if (foreign || beforeRoom) {
            platformLeaveRect = null;
            if (beforeRoom) y += baH + 6;
            if (beforeRoom && updateLabel != null) {
                int behind = releasesBehind();
                y = drawCentered(g, Component.translatable(
                        "gui.dungeontrain.death.update_sub." + PluralRules.category(ClientLanguage.selected(), behind),
                        UpdatePage.SITE_NAME, behind), cx, w, y, SUBLINE);
            }
            return y;
        }
        y += baH + 8;
        // Leave the line — smaller, secondary, beneath it. Hold Shift to convert it
        // into a "Quit Game" button (darker, lighter text + bevel) that quits to desktop.
        boolean quit = shiftHeld;
        int lvW = 116, lvH = 15;
        platformLeaveRect = drawBevel(g, cx - lvW / 2, y, lvW, lvH,
                Component.translatable(quit ? "menu.quit" : "gui.dungeontrain.death.leave_line"),
                quit ? BTN_QUIT_BG    : BTN_BG,
                quit ? BTN_QUIT_LIGHT : BTN_LIGHT,
                quit ? BTN_QUIT_DARK  : BTN_DARK,
                quit ? BTN_QUIT_TEXT  : BTN_TEXT);
        y += lvH + 6;
        if (updateLabel != null) {
            int behind = releasesBehind();
            y = drawCentered(g, Component.translatable(
                    "gui.dungeontrain.death.update_sub." + PluralRules.category(ClientLanguage.selected(), behind),
                    UpdatePage.SITE_NAME, behind), cx, w, y, SUBLINE);
        }
        return y;
    }

    /**
     * The newest real release on any launcher, when it is newer than this build — the player's own
     * launcher first, the other one when it is further ahead (CurseForge's review can hold a build back).
     */
    private static Optional<NewestRelease.Target> newestRelease() {
        Optional<FullSemver> installed = InstalledVersion.get();
        if (installed.isEmpty()) return Optional.empty();
        Platform launcher = Platform.current();
        return NewestRelease.across(installed.get(), launcher,
                VersionCompareState.versions(launcher), VersionCompareState.versions(launcher.other()));
    }

    /** The version the Update button offers, when this build is behind on any launcher. */
    private static Optional<FullSemver> updateTarget() {
        return newestRelease().map(NewestRelease.Target::version);
    }

    private static int releasesBehind() {
        return newestRelease().map(NewestRelease.Target::releasesBehind).orElse(0);
    }

    // DT's own update page, not a launcher: it lists every launcher openly with the player's first,
    // so a CurseForge build tells players a newer release is out without linking off CurseForge.
    private void openUpdatePage() {
        ConfirmLinkScreen.confirmLinkNow(this, UpdatePage.url(InstalledVersion.get(), Platform.current()));
    }

    private static final int BTN_PUR_BG = 0xFF5A416B;
    private static final int BTN_PUR_LIGHT = 0xFF8F6EA3;

    /** This life's Live Eye counters, read live so a late stop or crowd reply simply fills in. */
    private LiveLifeStats liveStats() {
        return LiveLifeEvents.stats(liveLifeId);
    }

    /** The Live Eye pages draw with this screen's fade, train, tiles and bevels. */
    private final LiveDeathChrome liveChrome = new LiveDeathChrome() {
        @Override
        public net.minecraft.client.gui.Font font() {
            return NarrativeDeathScreen.this.font;
        }

        @Override
        public int fade(int argb) {
            return NarrativeDeathScreen.this.fade(argb);
        }

        @Override
        public float alpha() {
            return uiAlpha;
        }

        @Override
        public void cell(GuiGraphics g, int centerX, int y, String value, Component label, int cw) {
            drawCell(g, centerX, y, value, label, cw, VALUE);
        }

        @Override
        public void bevel(GuiGraphics g, int x, int y, int w, int h, Component text, LiveDeathChrome.Style style) {
            if (style == LiveDeathChrome.Style.PURPLE) {
                drawBevel(g, x, y, w, h, text, BTN_PUR_BG, BTN_PUR_LIGHT, BTN_DARK, 0xFFFFFFFF);
            } else {
                drawBevel(g, x, y, w, h, text, BTN_BG, BTN_LIGHT, BTN_DARK, BTN_TEXT);
            }
        }
    };

    /** The bug-report card draws with this screen's bevels, chips and fade. */
    private final BugResponseCard.Chrome bugCardChrome = new BugResponseCard.Chrome() {
        @Override
        public int fade(int argb) {
            return NarrativeDeathScreen.this.fade(argb);
        }

        @Override
        public void bevel(GuiGraphics g, int x, int y, int w, int h, Component text, BugResponseCard.Style style) {
            switch (style) {
                case UPDATE -> drawBevel(g, x, y, w, h, text, BTN_UPD_BG, BTN_UPD_LIGHT, BTN_DARK, 0xFFFFFFFF);
                case MODRINTH -> drawBevel(g, x, y, w, h, text, BTN_MR_BG, BTN_MR_LIGHT, BTN_DARK, 0xFFFFFFFF);
                case PLAIN -> drawBevel(g, x, y, w, h, text, BTN_BG, BTN_LIGHT, BTN_DARK, BTN_TEXT);
            }
        }

        @Override
        public void chip(GuiGraphics g, int x, int y, Component text, int border, int textColor) {
            drawChip(g, x, y, text, border, textColor);
        }

        @Override
        public void border(GuiGraphics g, int x, int y, int w, int h, int color) {
            drawBorder(g, x, y, w, h, color);
        }
    };

    // ---- Chrome ----

    private void drawTopBar(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(this.font, Component.translatable("gui.dungeontrain.death.narr.brand"),
                12, 10, fade(0xFF7A828C), false);
        if (farewell()) {
            // One way out at any point: Main Menu, which leaves the napped run. Holding Shift turns
            // it into the death screen's darker "Quit Game" chip, which quits to the desktop.
            // On "a life ongoing" it waits, with Next Screen, for the page to finish showing itself.
            boolean quit = Screen.hasShiftDown();
            Component menu = napLeaveLabel();
            int menuW = this.font.width(menu) + 16;
            int menuX = this.width - 10 - menuW;
            leaveRect = null;
            float controls = ongoingControlsAlpha();
            if (controls >= ONGOING_CARD_MIN_ALPHA) {
                float pageAlpha = uiAlpha;
                uiAlpha = pageAlpha * controls;
                try {
                    leaveRect = quit
                            ? drawChip(g, menuX, 8, menu, CHIP_LV_QUIT_BG, CHIP_LV_QUIT_BORDER, CHIP_LV_QUIT_TEXT)
                            : drawChip(g, menuX, 8, menu, CHIP_LV_BORDER, CHIP_LV_TEXT);
                } finally {
                    uiAlpha = pageAlpha;
                }
            }
            reboardRect = null;
            // "$" beside it, as on a death's last page: jumps to the Contribute page from any question.
            Component dollar = Component.literal("$");
            int dollarW = this.font.width(dollar) + 16;
            dollarRect = drawChip(g, menuX - 6 - dollarW, 8, dollar, CHIP_PH_BORDER, CHIP_PH_TEXT);
            return;
        }
        // Right-aligned: [photos] [reboard] [leave]. leave on the far right. Holding
        // Shift turns the leave chip into a "Quit Game" chip (darker, lighter border + text)
        // and turns the reboard chip blue — signalling reboard will preserve the current
        // game mode instead of forcing Survival.
        boolean shiftHeld = Screen.hasShiftDown();
        // Shift's reboard meaning (preserve the current game mode) belongs to launchWorld, which
        // only runs locally — on a server the chip respawns and Shift must not restyle it.
        boolean shiftReboard = shiftHeld && !remote();
        // Before the tribute room: one way on, "exit", into the room; the new run starts from there.
        boolean beforeRoom = beforeRoom();
        Component leave = Component.translatable(shiftHeld ? "menu.quit"
                : beforeRoom ? "gui.dungeontrain.death.exit" : "gui.dungeontrain.death.leave");
        Component reboard = runEndLabel(true);
        int leaveW = this.font.width(leave) + 16;
        int reboardW = this.font.width(reboard) + 16;
        // On a tribute TV a fullscreen toggle sits in the very corner, right of leave: it lifts the
        // page onto the window, and up there it is the "exit" chip, the way back down, as Esc is.
        boolean onTv = onTv();
        Component exitFullscreen = onTv && zoomedOnWindow() ? Component.translatable("gui.dungeontrain.death.exit") : null;
        int fsW = exitFullscreen != null ? this.font.width(exitFullscreen) + 16 : onTv ? FULLSCREEN_CHIP_W : 0;
        fullscreenRect = exitFullscreen != null
                ? drawChip(g, this.width - 10 - fsW, 8, exitFullscreen, CHIP_LV_BORDER, CHIP_LV_TEXT)
                : onTv ? drawFullscreenChip(g, this.width - 10 - fsW, 8, mouseX, mouseY) : null;
        // A wide gap from Leave: aimed through a TV from across a room, a chip is a coarse target.
        int leaveX = this.width - 10 - leaveW - (onTv ? fsW + 14 : 0);
        int reboardX = leaveX - 6 - reboardW;
        // In the tribute room the recap has no way out of its own: the room's tubes and the pause menu are.
        boolean inRoom = inRoom();
        leaveRect = foreign || inRoom ? null : shiftHeld
                ? drawChip(g, leaveX, 8, leave, CHIP_LV_QUIT_BG, CHIP_LV_QUIT_BORDER, CHIP_LV_QUIT_TEXT)
                : drawChip(g, leaveX, 8, leave, CHIP_LV_BORDER, CHIP_LV_TEXT);
        reboardRect = foreign || beforeRoom || inRoom ? null : shiftReboard
                ? drawChip(g, reboardX, 8, reboard, CHIP_RB_SHIFT_BORDER, CHIP_RB_SHIFT_TEXT)
                : drawChip(g, reboardX, 8, reboard, CHIP_RB_BORDER, CHIP_RB_TEXT);

        // Trash toggle immediately left of reboard: delete the old world's save
        // when reboarding? On (default) draws in the reboard accent; off draws
        // muted with a strike. Persists to the client config on click. Absent on a
        // server, where there is no save of ours to delete and nothing reboards.
        // Hidden by default: it is a destructive option one click from the reboard chip, and
        // the default is the one nearly everyone wants. Shift reveals it (the same
        // Shift-shows-the-sharp-controls idiom as the pause menu); and it stays visible while
        // OFF, so a player who opted out can see that state and switch back without knowing
        // the modifier.
        // Left edge of the leftmost chip so far — what the photos / "$" chips hang off, so they
        // close the gap themselves when the trash toggle isn't drawn.
        int chipLeftX = inRoom ? (fullscreenRect != null ? fullscreenRect.x() - 8 : this.width - 4)
                : beforeRoom ? leaveX : reboardX;
        deleteWorldRect = null;
        boolean deleteOn = ClientDisplayConfig.isDeleteWorldOnReboard();
        if (!foreign && !beforeRoom && !inRoom && !remote() && (shiftHeld || !deleteOn)) {
            int trashW = 14;
            chipLeftX = reboardX - 6 - trashW;
            deleteWorldRect = drawTrashChip(g, chipLeftX, 8, deleteOn);
        }

        // "photos" → ride-photo gallery. Only on the final platform page, and only
        // when this run actually captured photos to browse. Never on another player's replayed
        // report: the gallery is the viewer's own run.
        photosRect = null;
        boolean onPlatform = !pages.isEmpty() && pages.get(currentPage).kind() == Kind.PLATFORM;
        if (onPlatform && !foreign && !RideSnapshotGallery.isEmpty()) {
            Component photos = Component.translatable("gui.dungeontrain.death.narr.photos", RideSnapshotGallery.size());
            int photosW = this.font.width(photos) + 16;
            int photosX = chipLeftX - 6 - photosW;
            photosRect = drawChip(g, photosX, 8, photos, CHIP_PH_BORDER, CHIP_PH_TEXT);
        }

        // "$" → the donation page (the engine room). Final (platform) page only, same chip style,
        // immediately left of the photos chip (or of whatever chip precedes it when no photos
        // were captured).
        dollarRect = null;
        if (onPlatform) {
            int anchorX = photosRect != null ? photosRect.x() : chipLeftX;
            Component dollar = Component.literal("$");
            int dollarW = this.font.width(dollar) + 16;
            dollarRect = drawChip(g, anchorX - 6 - dollarW, 8, dollar, CHIP_PH_BORDER, CHIP_PH_TEXT);
            // Envelope → the feedback forms, immediately left of "$". Absent when the survey sent
            // no questions (disabled / no webhook / no consent), so it is never a dead control.
            if (firstSurveyPageIndex() >= 0) {
                envelopeRect = drawEnvelopeChip(g, dollarRect.x() - 6 - 14, 8);
            }
            // "✦" → the perks menu, leftmost: only on the tribute visit's own recap, the one with a
            // perks menu to go back to.
            if (!foreign && games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.canShowPerks(this)) {
                int starAnchorX = envelopeRect != null ? envelopeRect.x() : dollarRect.x();
                Component star = Component.literal("\u2726");
                int starW = this.font.width(star) + 16;
                perksRect = drawChip(g, starAnchorX - 6 - starW, 8, star, CHIP_PH_BORDER, CHIP_PH_TEXT);
            }
        }
    }

    /** Height of the opt-out row, including the gap below it. */
    private static final int DONT_SHOW_H = 14;

    /**
     * The "Don't ask me this again" opt-out for a form the player has already answered once: a
     * centered tick box plus its label, hit-tested through {@link #dontShowRect} like the rest of
     * this screen's chrome (a vanilla {@code Checkbox} widget can't take the page fade).
     *
     * @return the y below the row
     */
    private int drawDontShowAgain(GuiGraphics g, String formId, int cx, int y) {
        boolean on = mutedForms.contains(formId);
        Component label = Component.translatable("gui.dungeontrain.death.narr.dont_show");
        int box = 9;
        int gap = 5;
        int rowW = box + gap + this.font.width(label);
        int x = cx - rowW / 2;
        g.fill(x, y, x + box, y + box, fade(0x66000000));
        drawBorder(g, x, y, box, box, on ? BTN_PRI_LIGHT : SCORE_BORDER);
        if (on) {
            g.fill(x + 2, y + 2, x + box - 2, y + box - 2, fade(BTN_PRI_LIGHT));
        }
        g.drawString(this.font, label, x + box + gap, y + 1, fade(on ? VALUE : SUBLINE), false);
        dontShowRect = new Rect(x, y, rowW, box);
        return y + DONT_SHOW_H;
    }

    /**
     * Square 14×14 chip with a pixel-art envelope — the way back to the feedback forms, including
     * any the player has muted. Drawn in {@code fill}s rather than a glyph: the default font has
     * no ✉, and fills honour the {@link #fade} alpha where a sprite can't.
     */
    private Rect drawEnvelopeChip(GuiGraphics g, int x, int y) {
        int w = 14, h = 14;
        g.fill(x, y, x + w, y + h, fade(0x66000000));
        drawBorder(g, x, y, w, h, CHIP_PH_BORDER);
        int c = fade(CHIP_PH_TEXT);
        // Body: a 10x7 outlined rectangle inset in the chip.
        int bx = x + 2, by = y + 4, bw = 10, bh = 7;
        g.fill(bx, by, bx + bw, by + 1, c);                  // top
        g.fill(bx, by + bh - 1, bx + bw, by + bh, c);        // bottom
        g.fill(bx, by, bx + 1, by + bh, c);                  // left
        g.fill(bx + bw - 1, by, bx + bw, by + bh, c);        // right
        // Flap: two diagonals meeting in the middle, one pixel per step.
        for (int i = 1; i <= 4; i++) {
            g.fill(bx + i, by + i, bx + i + 1, by + i + 1, c);
            g.fill(bx + bw - 1 - i, by + i, bx + bw - i, by + i + 1, c);
        }
        return new Rect(x, y, w, h);
    }

    /**
     * Square 14×14 chip with a pixel-art trash can drawn in {@code fill}s (no
     * sprite — fills honour the {@link #fade} alpha where {@code blitSprite}
     * can't). Always grey: 20% faded when on, 60% faded when off — with a
     * diagonal strike added when off, mirroring "this world will be kept".
     * {@link #fade} multiplies the baked-in alpha, so these compose with the
     * chrome fade.
     */
    private Rect drawTrashChip(GuiGraphics g, int x, int y, boolean on) {
        int w = 14, h = 14;
        int alpha = on ? 0xCC : 0x66;                   // 80% vs 40% opacity
        int grey = (alpha << 24) | 0x00A8AEB8;
        int borderGrey = (alpha << 24) | 0x002A2D33;
        g.fill(x, y, x + w, y + h, fade(0x66000000));
        drawBorder(g, x, y, w, h, borderGrey);
        int c = fade(grey);
        // Trash can: handle, lid, body with two slat gaps.
        g.fill(x + 6, y + 2, x + 8, y + 3, c);          // handle
        g.fill(x + 3, y + 3, x + 11, y + 4, c);         // lid
        g.fill(x + 4, y + 5, x + 10, y + 12, c);        // body
        int gap = fade(0x66000000);
        g.fill(x + 6, y + 6, x + 7, y + 11, gap);       // slat gap (leaves 3 slats)
        if (!on) {
            // Diagonal strike, bottom-left → top-right, over the icon (same 60% fade).
            int s = fade((alpha << 24) | 0x00B05A5A);
            for (int i = 0; i < 10; i++) {
                g.fill(x + 2 + i, y + 11 - i, x + 3 + i, y + 12 - i, s);
            }
        }
        return new Rect(x, y, w, h);
    }

    /** Index of the data-driven bug-report survey page, or -1 if it isn't in this run's set. */
    private int bugPageIndex() {
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            if (p.kind() == Kind.SURVEY && p.survey() != null && BUG_REPORT_ID.equals(p.survey().id())) {
                return i;
            }
        }
        return -1;
    }

    /** Index of the page answering a submitted bug report, or -1 if the bug question isn't in this run's set. */
    private int bugResponsePageIndex() {
        for (int i = 0; i < pages.size(); i++) if (pages.get(i).kind() == Kind.BUG_RESPONSE) return i;
        return -1;
    }

    /** The bug-report question or the page answering it — the two pages the "Submit Bug" shortcut covers. */
    private static boolean isBugFlowPage(Page p) {
        return p.kind() == Kind.BUG_RESPONSE
                || (p.kind() == Kind.SURVEY && p.survey() != null && BUG_REPORT_ID.equals(p.survey().id()));
    }

    /**
     * True once the bug-report question has been submitted with a real-bug answer (anything
     * but "No"). Drives the start-page shortcut's red "Submit Bug" → green "Bug Submitted"
     * flip; a "No" answer (or a later change/clear of the answer) keeps it red.
     */
    /** A report that mentions crawling also gets the Train Crawl setting line in chat, to read after respawning. */
    private void postCrawlHint(String comment) {
        net.minecraft.client.player.LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        if (!games.brennan.dungeontrain.client.bugresponse.CrawlReportHint.applies(comment,
                games.brennan.dungeontrain.config.ClientDisplayConfig.isTrainCrawlEnabled())) return;
        player.displayClientMessage(games.brennan.dungeontrain.client.bugresponse.CrawlReportHint.line(), false);
    }

    private boolean bugReported() {
        int idx = bugPageIndex();
        if (idx < 0 || !submitted.contains(BUG_REPORT_ID)) return false;
        SurveyQuestionPayload.Entry e = pages.get(idx).survey();
        int sel = scores.getOrDefault(BUG_REPORT_ID, -1);
        if (sel < 0 || sel >= e.options().size()) return false;
        return !e.options().get(sel).equalsIgnoreCase("No");
    }

    private void drawFooter(GuiGraphics g, Page page, int mouseX, int mouseY) {
        int rowY = this.height - 28;

        // Continue (centered) on every page except the platform, where Board anew /
        // Leave live in the page body instead.
        float controls = ongoingControlsAlpha();
        if (page.kind() != Kind.PLATFORM && controls >= ONGOING_CARD_MIN_ALPHA) {
            float pageAlpha = uiAlpha;
            uiAlpha = pageAlpha * controls;
            try {
                drawContinueRow(g, page, rowY);
            } finally {
                uiAlpha = pageAlpha;
            }
        }
        drawBackArrow(g, page, rowY, mouseX, mouseY);
    }

    /** Next Screen, centred, and what sits to its right (the bug shortcut or a "Sent" badge). */
    private void drawContinueRow(GuiGraphics g, Page page, int rowY) {
        Component cont = farewell() && lastNapPage()
                ? napLeaveLabel()
                : bugHackPicked() ? games.brennan.dungeontrain.client.hack.HackReportForm.label()
                : Component.translatable("gui.dungeontrain.death.continue");
        int bw = 120, h = 18;
        int bx = this.width / 2 - bw / 2;
        continueRect = drawBevel(g, bx, rowY, bw, h, cont, BTN_BG, BTN_LIGHT, BTN_DARK, BTN_TEXT);

        // Right of Next Screen: the bug shortcut (start page) or a per-form "Sent" badge.
        int slotX = bx + bw + 8;
        if (page.kind() == Kind.FALL && bugPageIndex() >= 0) {
            if (bugReported()) {
                // Faded-green status — not clickable (bugReportRect stays null).
                Component done = Component.translatable("gui.dungeontrain.death.narr.bug_submitted");
                int dw = this.font.width(done) + 16;
                drawBevel(g, slotX, rowY, dw, h, done, BTN_DONE_BG, BTN_DONE_LIGHT, BTN_DONE_DARK, BTN_DONE_TEXT);
            } else {
                Component submit = Component.translatable("gui.dungeontrain.death.narr.bug_submit");
                int sw = this.font.width(submit) + 16;
                // Prompt above the button inviting a report (red state only).
                drawCenteredStr(g, Component.translatable("gui.dungeontrain.death.narr.bug_prompt"),
                        slotX + sw / 2, rowY - this.font.lineHeight - 2, BTN_BUG_LIGHT);
                bugReportRect = drawBevel(g, slotX, rowY, sw, h, submit, BTN_BUG_BG, BTN_BUG_LIGHT, BTN_DARK, BTN_BUG_TEXT);
            }
        } else if (page.kind() == Kind.SURVEY && page.survey() != null
                && submitted.contains(page.survey().id())) {
            // Confirmation that this feedback form was sent (clears if the answer changes).
            drawChip(g, slotX, rowY + 2, Component.translatable("gui.dungeontrain.death.narr.feedback_sent"),
                    CHIP_RB_BORDER, CHIP_RB_TEXT);
        }
    }

    /** Whether the first page's back arrow leads somewhere: to the perks menu this recap followed. */
    private boolean backToPerks() {
        return currentPage == 0 && !foreign
                && games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.canShowPerks(this);
    }

    /** Bare back-arrow (icon only), left of the button row; on page 0 only with a perks menu to go back to. */
    private void drawBackArrow(GuiGraphics g, Page page, int rowY, int mouseX, int mouseY) {
        if (currentPage > 0 || backToPerks()) {
            int ax = this.width / 2 - (page.kind() == Kind.PLATFORM ? 110 : 60) - 22;
            boolean hover = mouseX >= ax - 4 && mouseX < ax + 14 && mouseY >= rowY && mouseY < rowY + 18;
            g.drawString(this.font, "←", ax, rowY + 5, fade(hover ? QUESTION : 0xFF8A909A), false);
            backRect = new Rect(ax - 4, rowY, 22, 18);
        }
    }

    // ---- Click handling ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        // The click that re-activates the window is not a click on a control (Board anew sits
        // at the top right, where a window is grabbed to bring it back).
        if (RefocusClickGuard.swallow()) return true;
        // While the chrome is mid-fade, any click fast-tracks it rather than acting
        // on the fading / hidden controls beneath. Once settled (incl. the slow image
        // rise) clicks fall through, so only the Continue button advances — not empty space.
        if (photoViewer.isOpen()) return photoViewer.mouseClicked(photos(), mx, my, button);
        if (button == 0 && uiBusy) {
            // One click skips everything: the page's fade, and on "a life ongoing" its sky and cards too.
            skipTransition();
            skipOngoingReveal();
            return true;
        }
        // "a life ongoing" still showing itself: a click skips to its end (the "$" chip still works).
        if (button == 0 && !(dollarRect != null && dollarRect.has(mx, my)) && skipOngoingReveal()) return true;
        if (button == 0) {
            if (photosRect != null && photosRect.has(mx, my)) { openGallery(); return true; }
            if (dollarRect != null && dollarRect.has(mx, my)) {
                // Jump to the donation page from anywhere; Next/back there return to this page.
                if (!pages.isEmpty() && pages.get(currentPage).kind() != Kind.DONATE) {
                    if (!foreign) UiAnalytics.click(UiAnalytics.SURFACE_DEATH_SCREEN, UiAnalytics.TARGET_CHIP);
                    chipReturnPage = currentPage;
                    startTransition(donatePageIndex());
                }
                return true;
            }
            if (perksRect != null && perksRect.has(mx, my)) {
                games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.showPerks();
                return true;
            }
            if (envelopeRect != null && envelopeRect.has(mx, my)) {
                // Jump to the feedback forms; Next/back there return to this page. Muted forms are
                // reachable this way — and their ticked checkbox is how they get un-muted.
                int dest = firstSurveyPageIndex();
                if (dest >= 0 && dest != currentPage) {
                    if (!foreign) UiAnalytics.click(UiAnalytics.SURFACE_DEATH_SCREEN, UiAnalytics.TARGET_CHIP);
                    chipReturnPage = currentPage;
                    surveyTour = true;
                    startTransition(dest);
                }
                return true;
            }
            if (dontShowRect != null && dontShowRect.has(mx, my)) {
                Page p = pages.isEmpty() ? Page.of(Kind.FALL) : pages.get(currentPage);
                String formId = p.survey() != null ? p.survey().id() : null;
                if (formId != null) {
                    // Written through immediately, so ticking the box and quitting straight from the
                    // death screen still counts. Only the live tick state moves — the deck was built
                    // from deckMutedForms, so this page stays put until the next death.
                    boolean muted = !mutedForms.contains(formId);
                    if (muted) mutedForms.add(formId); else mutedForms.remove(formId);
                    ClientDisplayConfig.setDeathFormMuted(formId, muted);
                }
                return true;
            }
            if (deleteWorldRect != null && deleteWorldRect.has(mx, my)) {
                ClientDisplayConfig.setDeleteWorldOnReboard(!ClientDisplayConfig.isDeleteWorldOnReboard());
                return true;
            }
            if (reboardRect != null && reboardRect.has(mx, my)) { boardAnew(); return true; }
            if (leaveRect != null && leaveRect.has(mx, my)) { leaveOrQuit(); return true; }
            if (fullscreenRect != null && fullscreenRect.has(mx, my)) { toggleFullscreen(); return true; }
            Page page = pages.isEmpty() ? Page.of(Kind.FALL) : pages.get(currentPage);
            // The echo page's tabs and inventory slots.
            if (page.kind() == Kind.ECHO && echoPage != null && echoPage.mouseClicked(mx, my)) return true;
            if (bugReportRect != null && bugReportRect.has(mx, my)) {
                // Jump straight to the bug-report question; Next Screen there returns here.
                returnToStartAfterBug = true;
                startTransition(bugPageIndex());
                return true;
            }
            if (page.kind() == Kind.PLATFORM) {
                if (boardAnewRect != null && boardAnewRect.has(mx, my)) { boardAnew(); return true; }
                if (updateRect != null && updateRect.has(mx, my)) { openUpdatePage(); return true; }
                if (platformLeaveRect != null && platformLeaveRect.has(mx, my)) { leaveOrQuit(); return true; }
            } else if (continueRect != null && continueRect.has(mx, my)) {
                advance();
                return true;
            }
            if (backRect != null && backRect.has(mx, my)) { back(); return true; }
            if (page.kind() == Kind.PHOTOS && settled()) {
                if (photoStrip.arrowClick(mx, my)) return true;
                int photo = photoStrip.photoAt(mx, my);
                if (photo >= 0) { photoViewer.open(photo); return true; }
            }
            if (page.kind() == Kind.GEAR && seeAllRect != null && seeAllRect.has(mx, my)) {
                openAdvancements();
                return true;
            }
            if (page.kind() == Kind.DONATE && donateRect != null && donateRect.has(mx, my)) {
                openDonateLink();
                return true;
            }
            if (page.kind() == Kind.BROADCAST && settled() && broadcastPage.linkAt(mx, my)) {
                RewardsLink.open(this);
                return true;
            }
            if (page.kind() == Kind.CROWD && settled() && crowdPage.buttonAt(mx, my)) {
                RewardsLink.open(this);
                return true;
            }
            if (page.kind() == Kind.BUG_RESPONSE && bugCard != null && bugCard.click(mx, my)) {
                return true;
            }
            if (page.kind() == Kind.NOTE && noteActionRect != null && noteActionRect.has(mx, my)) {
                KnownFeature note = noteFor(page);
                if (note != null) KnownFeatureNotes.runAction(note, this);
                return true;
            }
            if (page.kind() == Kind.SURVEY && page.survey() != null) {
                String qid = page.survey().id();
                for (int i = 0; i < scoreRects.size(); i++) {
                    if (scoreRects.get(i).has(mx, my)) {
                        int value = page.survey().scaleMin() + i;
                        // Changing the answer clears its "Sent" badge so it re-submits on
                        // Next Screen; re-clicking the same tile is a no-op for that state.
                        if (value != scores.getOrDefault(qid, -1)) {
                            submitted.remove(qid);
                            notes.remove(qid);
                            if (qid.equals(BUG_REPORT_ID)) bugCard = null;
                        }
                        scores.put(qid, value);
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (photoViewer.isOpen()) return true;
        // Scroll the PHOTOS strip sideways (either wheel axis) when the cursor is over it.
        if (!pages.isEmpty() && pages.get(currentPage).kind() == Kind.PHOTOS && photoStrip.scroll(mx, my, dx, dy)) {
            return true;
        }
        // Horizontal-scroll the GEAR advancements row when the cursor is over its viewport.
        if (!pages.isEmpty() && pages.get(currentPage).kind() == Kind.GEAR
                && advViewport != null && advViewport.has(mx, my) && gearAdvMaxScroll > 0) {
            int step = SLOT + 4;  // one cell per notch
            gearAdvScroll = Math.max(0, Math.min(gearAdvMaxScroll, gearAdvScroll - (int) Math.round(dy) * step));
            return true;
        }
        // Vertical-scroll the DONATE supporter list when the cursor is over its viewport. The wheel
        // moves a target; drawDonate eases the drawn offset toward it for a smooth glide.
        if (!pages.isEmpty() && pages.get(currentPage).kind() == Kind.DONATE
                && donateListViewport != null && donateListViewport.has(mx, my) && donateListMaxScroll > 0) {
            float step = (this.font.lineHeight + 2) * 1.5f; // ~1.5 names per notch
            donateScrollTarget = Math.max(0f, Math.min(donateListMaxScroll, donateScrollTarget - (float) dy * step));
            return true;
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }


    private void advance() {
        if (pages.isEmpty() || uiBusy) return;
        Page page = pages.get(currentPage);
        if (page.kind() == Kind.SURVEY) {
            boolean bugPage = page.survey() != null && BUG_REPORT_ID.equals(page.survey().id());
            boolean alreadySent = bugPage && submitted.contains(BUG_REPORT_ID);
            // Submit the answer if one was given; the survey is optional, so an
            // unanswered question must not block Continue.
            maybeSubmit(page.survey());
            // "Report Hack": the hack-report form opens over this page and comes back to it; Next Screen then
            // moves on as for any sent answer (HackReportForm).
            if (bugPage && !alreadySent && opensHackForm()) {
                openChild(games.brennan.dungeontrain.client.hack.HackReportForm.screen(this, comments.getOrDefault(BUG_REPORT_ID, ""), "death", List.of()));
                return;
            }
            // A bug was just reported: answer it on the page that follows. The shortcut / tour /
            // chip routing is left armed so it applies when Next Screen leaves that page instead.
            if (bugPage && !alreadySent && bugCard == null && bugReported()) {
                SurveyQuestionPayload.Entry e = page.survey();
                String option = e.options().get(scores.getOrDefault(BUG_REPORT_ID, 0));
                bugCard = new BugResponseCard(this,
                        BugIssueClassifier.classify(option, comments.getOrDefault(BUG_REPORT_ID, "")),
                        Minecraft.getInstance().getSingleplayerServer() == null);
                postCrawlHint(comments.getOrDefault(BUG_REPORT_ID, ""));
                if (bugResponsePageIndex() >= 0) {
                    startTransition(bugResponsePageIndex());
                    return;
                }
            }
        }
        // An answer that earned a "you already have this" note shows it before anything else, on
        // the survey tour and from a chip too.
        if (page.kind() == Kind.SURVEY || page.kind() == Kind.NOTE) {
            int next = currentPage + 1;
            if (next < pages.size() && pages.get(next).kind() == Kind.NOTE && !outOfFlow(pages.get(next))) {
                startTransition(next);
                return;
            }
        }
        // Bug page (or its response page) reached via the start-page shortcut: Next Screen returns
        // to the start (page 0) instead of paging forward. Consume the flag either way.
        boolean returnToStart = returnToStartAfterBug && isBugFlowPage(page);
        returnToStartAfterBug = false;
        // Walking the survey via the envelope chip: Next Screen steps to the following question
        // (muted ones included) and only hands back once they have all been offered.
        if (surveyTour && (page.kind() == Kind.SURVEY || page.kind() == Kind.BUG_RESPONSE || page.kind() == Kind.NOTE)) {
            int next = nextSurveyPage(currentPage, +1);
            if (next >= 0) {
                startTransition(next);
                return;
            }
            surveyTour = false; // out of questions — fall through to the chip return below
        }
        // Page opened via a top-bar chip ("$" / envelope): Next returns to where it was opened from.
        if (chipReturnPage >= 0) {
            int dest = chipReturnPage;
            chipReturnPage = -1;
            startTransition(Math.min(dest, pages.size() - 1));
            return;
        }
        if (returnToStart) {
            startTransition(0);
        } else if (currentPage < pages.size() - 1) {
            int next = currentPage + 1;
            // Step over every out-of-flow page (the gated-out donation page, muted forms) — there
            // can be a run of them, so this is a loop rather than a single skip.
            while (next < pages.size() && outOfFlow(pages.get(next))) next++;
            if (next < pages.size()) startTransition(next);
            else if (farewell()) leaveNap();
        } else if (farewell()) {
            leaveNap();
        }
    }

    /** Nap mode: no in-flow page after this one, so Next Screen leaves (and reads Main Menu). */
    private boolean lastNapPage() {
        // Opened from the "$" chip: Next Screen goes back to the question, so it isn't the last page.
        if (chipReturnPage >= 0) return false;
        for (int i = currentPage + 1; i < pages.size(); i++) {
            if (!outOfFlow(pages.get(i))) return false;
        }
        return true;
    }

    private void back() {
        if (uiBusy) return;
        if (!pages.isEmpty() && pages.get(currentPage).kind() == Kind.BUG_RESPONSE && bugPageIndex() >= 0) {
            startTransition(bugPageIndex());
            return;
        }
        // A note steps back to the answer (or the note) right before it, in every flow.
        if (!pages.isEmpty() && pages.get(currentPage).kind() == Kind.NOTE && currentPage > 0) {
            startTransition(currentPage - 1);
            return;
        }
        returnToStartAfterBug = false;
        // Same walk in reverse; from the first question, back leaves the tour and returns.
        if (surveyTour && !pages.isEmpty() && pages.get(currentPage).kind() == Kind.SURVEY) {
            int prev = nextSurveyPage(currentPage, -1);
            if (prev >= 0) {
                startTransition(prev);
                return;
            }
            surveyTour = false;
        }
        // Page opened via a top-bar chip: back returns to where it was opened from too.
        if (chipReturnPage >= 0) {
            int dest = chipReturnPage;
            chipReturnPage = -1;
            startTransition(Math.min(dest, pages.size() - 1));
            return;
        }
        if (currentPage > 0) {
            int prev = currentPage - 1;
            // Same, stepping back.
            while (prev >= 0 && outOfFlow(pages.get(prev))) prev--;
            if (prev >= 0) startTransition(prev);
        } else if (backToPerks()) {
            // Next there starts this same recap over, from this page (TributeTvVisit.showRecap).
            games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.showPerks();
        }
    }

    private void maybeSubmit(SurveyQuestionPayload.Entry e) {
        if (e == null || submitted.contains(e.id())) return;
        String comment = comments.getOrDefault(e.id(), "").trim();
        int score;
        if (e.scaleMax() >= e.scaleMin()) {
            // Scale question: needs a chosen rating; the comment stays optional.
            score = scores.getOrDefault(e.id(), -1);
            if (score < 0) return;
        } else {
            // Text question: the typed answer IS the submission — send nothing until it's entered.
            if (comment.isEmpty()) return;
            score = 0; // unused server-side (DP omits the Rating field for no-scale questions)
        }
        // Remember the NPS ("recommend") score — it gates whether the donation page appears, and a
        // recommendation brings up the Mod of the Year ask over this screen, returning here after.
        if (e.scaleMax() >= e.scaleMin() && SurveyRegistry.NPS_ID.equals(e.id())) {
            ModOfTheYearPopupHandler.onNpsAnswered(score);
        }
        // Asked for something the game already has (or that is coming)? Its note is the next page.
        List<KnownFeature> earned = KnownFeatureNotes.forAnswer(e.id(), e.scaleMax() >= e.scaleMin() ? score : -1, comment);
        if (earned.isEmpty()) {
            notes.remove(e.id());
        } else {
            notes.put(e.id(), earned);
            if (earned.contains(KnownFeature.AI)) UiAnalytics.shown(UiAnalytics.SURFACE_NPS_AI_NOTE, "note");
        }
        DPNetwork.sendToServer(new SurveySubmitPayload(e.id(), score, comment));
        submitted.add(e.id());
        // Answered at least once — from the next death this form offers its opt-out checkbox.
        ClientDisplayConfig.markDeathFormAnswered(e.id());
        // Funnel: record the chosen rating for scale questions (the score drives the death-screen
        // survey-response distribution). Text-only questions have no meaningful score, so they're
        // left out — never the free-text comment either way.
        if (!farewell() && e.scaleMax() >= e.scaleMin()) {
            UiAnalytics.surveyAnswer(UiAnalytics.SURFACE_DEATH_SCREEN, e.id(), score, e.scaleMax());
        }
        // For a real-bug answer, collect + ship logs (shared with the /bug + /feedback path).
        BugLogReporter.maybeReport(e, score);
        // A "Hack" answer is also a hack report (hack policy: report early, keep what it gave you).
        games.brennan.dungeontrain.client.hack.HackReportSubmit.onDeathScreenSubmit(e, score, comment, !onTv());
    }

    /** Whether the bug page shows, unsent, with "Hack Report" picked: Next Screen then reads "Report Hack". */
    private boolean bugHackPicked() {
        if (pages.isEmpty() || onTv()) return false;
        Page page = pages.get(currentPage);
        SurveyQuestionPayload.Entry e = page.kind() == Kind.SURVEY ? page.survey() : null;
        return e != null && BUG_REPORT_ID.equals(e.id()) && !submitted.contains(BUG_REPORT_ID)
            && games.brennan.dungeontrain.client.hack.HackReportForm.isHackPick(e, scores.getOrDefault(BUG_REPORT_ID, -1));
    }

    /** Whether the bug answer just sent was "Hack Report" and this screen can open the hack form over itself. */
    private boolean opensHackForm() {
        SurveyQuestionPayload.Entry e = pages.get(currentPage).survey();
        return !onTv() && submitted.contains(BUG_REPORT_ID)
            && games.brennan.dungeontrain.client.hack.HackReportForm.isHackPick(e, scores.getOrDefault(BUG_REPORT_ID, -1));
    }

    /**
     * The run-ending action. Locally that means a fresh world; on a server, where the world
     * isn't ours to recreate, it means vanilla's respawn — the same funnel step either way
     * ({@code TARGET_BOARD_ANEW}: the player ended the run from this screen), so the death
     * funnel stays comparable across both.
     */
    private void boardAnew() {
        if (!runEndReady() || foreign) return;
        if (beforeRoom()) {
            enterRoom(UiAnalytics.TARGET_BOARD_ANEW);
            return;
        }
        if (inRoom()) {
            // Done on the TV: back to the start, the perks menu, as the TV's button does from here.
            games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.showPerks();
            return;
        }
        if (!foreign) UiAnalytics.click(UiAnalytics.SURFACE_DEATH_SCREEN, UiAnalytics.TARGET_BOARD_ANEW);
        leavePageAnalytics(); // terminal exit — close the current page's dwell
        boolean keepMode = Screen.hasShiftDown();
        // Perks on: the new run starts empty and wipes the Ender Chest, so ask first when there is
        // something to lose. Before the tribute room is saved, so Go back leaves the visit as it was.
        // Before that: a friend who just left may have a body still standing in the world this would close.
        games.brennan.dungeontrain.client.party.CloseWorldWarning.confirmBoardingThen(this, () ->
            games.brennan.dungeontrain.client.menu.NewRunWarning.confirmAfterDeathThen(this, () -> boardAnewNow(keepMode)), () -> {});
    }

    private void boardAnewNow(boolean keepMode) {
        // From the tribute room the server has to save the room first; it answers, and the run ends then.
        if (games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.endRun(this, keepMode)) return;
        if (remote()) {
            respawn();
            return;
        }
        DeathScreenLayoutHandler.launchWorld(this, false, !keepMode);
    }

    /**
     * Respawn on a server: vanilla's own action, then close the screen. In hardcore the server
     * answers by putting the player into spectator rather than respawning them — which is what
     * vanilla's Spectate button does too, since it calls exactly this.
     */
    private void respawn() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        mc.player.respawn();
        mc.setScreen(null);
    }

    private void leave() {
        DeathScreenLayoutHandler.goToTitleScreen();
    }

    /**
     * The leave control's action, gated on Shift: with Shift held it quits Minecraft to
     * desktop ({@link DeathScreenLayoutHandler#quitToDesktop()}); otherwise it returns to
     * the title screen via {@link #leave()}. Both render and click poll
     * {@link Screen#hasShiftDown()}, so the action matches the drawn label.
     */
    private void leaveOrQuit() {
        if (foreign) return;
        if (farewell()) {
            leaveNap();
            return;
        }
        boolean quit = Screen.hasShiftDown();
        // Before the room, Exit goes into it (the recap carries on there); Shift's Quit Game still quits.
        if (!quit && beforeRoom()) {
            enterRoom(UiAnalytics.TARGET_LEAVE);
            return;
        }
        UiAnalytics.click(UiAnalytics.SURFACE_DEATH_SCREEN, UiAnalytics.TARGET_LEAVE);
        leavePageAnalytics(); // terminal exit — close the current page's dwell
        // In the tribute room the player is alive, so the plain exit would neither save the room nor close
        // the run: leave the way the pause menu's Main Menu does (it asks first, the same as below).
        if (games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.isActive()) {
            games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.leave(quit);
            return;
        }
        // Perks on: leaving a finished run wipes the Ender Chest, so ask first when there is something to lose.
        // And before that, when it closes the world on friends who are still alive.
        games.brennan.dungeontrain.client.party.CloseWorldWarning.confirmThen(this, () -> games.brennan.dungeontrain.client.menu.NewRunWarning.confirmLeaveThen(this, () -> {
            if (quit) {
                DeathScreenLayoutHandler.quitToDesktop();
            } else {
                leave();
            }
        }));
    }

    /** Open a screen that returns here on close, keeping the page's engine fade while it is up. */
    private void openChild(Screen child) {
        openingChild = true;
        try {
            Minecraft.getInstance().setScreen(child);
        } finally {
            openingChild = false;
        }
    }

    /**
     * The survey note in its own window ({@link games.brennan.dungeontrain.client.widget.BugNoteScreen}). Back
     * here {@link #init} rebuilds the field from {@link #comments}, so the text is written into the new field,
     * whose responder files it and clears a "Sent" badge as typing would.
     */
    private void openNoteFullscreen(SurveyQuestionPayload.Entry e) {
        if (commentBox == null) return;
        String qid = e.id();
        Component question = Component.translatableWithFallback(SurveyKeys.promptKey(qid), e.prompt());
        openChild(new games.brennan.dungeontrain.client.widget.BugNoteScreen(this, question, commentBox.getValue(),
                games.brennan.discordpresence.survey.SurveyLimits.MAX_COMMENT,
            text -> {
                if (commentBox != null && !text.equals(commentBox.getValue())) commentBox.setValue(text);
            }));
    }

    private void openGallery() {
        openChild(new RideGalleryScreen(this));
    }

    /**
     * Kick the one-shot donation-summary fetch when the screen opens. Also nudges the official-links
     * overlay so the donate URL is live (it falls back to the baked Revolut link otherwise). The
     * fetch is anonymous unless the player has consented to networking (see {@link DonationSummaryClient}).
     */
    private void kickDonationFetch() {
        OfficialLinks.ensureFetched();
        // Settle the A/B arm before any page event goes out: reached_donate is the denominator of
        // every per-arm rate, and it fires on navigation, well before the page is first drawn.
        // The cache is normally warm from the title-screen prefetch, so this costs nothing.
        resolveDonateAssignment(DonationSummaryCache.get());
        Minecraft mc = Minecraft.getInstance();
        String name = mc.getUser() != null ? mc.getUser().getName() : null;
        java.util.UUID playerId = mc.getUser() != null ? mc.getUser().getProfileId() : null;
        DonationSummaryClient.fetch(name, playerId, summary ->
                Minecraft.getInstance().execute(() -> {
                    DonationSummaryCache.set(summary);
                    // A cold cache — a first death before the prefetch landed. Label what is left
                    // of this screen's funnel rather than none of it.
                    resolveDonateAssignment(summary);
                }));
    }

    /** Open the full-screen Contribute window (Revolut / Patreon options), returning here on close. */
    private void openDonateLink() {
        if (!foreign && !farewell()) UiAnalytics.click(UiAnalytics.SURFACE_DEATH_SCREEN, UiAnalytics.TARGET_CONTRIBUTE);
        openChild(new DonationOptionsScreen(this));
    }

    /** Whole-dollar USD for a leaderboard/tile figure, e.g. {@code $1,250}. */
    private static String fmtUsd(int usd) {
        return "$" + String.format(java.util.Locale.ROOT, "%,d", usd);
    }

    // ---- Draw helpers ----

    private int drawPhotos(GuiGraphics g, int left, int w, int cx, int y, int mouseX, int mouseY) {
        drawKicker(g, cx, y, "gui.dungeontrain.death.photos.kicker");
        y += 14;
        y += TRAIN_GAP;
        y = drawQuestion(g, Component.translatable("gui.dungeontrain.death.photos.title").getString(), cx, w, y);
        drawCenteredStr(g, Component.translatable("gui.dungeontrain.death.photos.subtitle"), cx, y + 2, KICKER);
        y += this.font.lineHeight + 4;
        DeathStatsPacket s = stats();
        if (s != null) {
            y = drawPhotoStats(g, s, left, w, y + 4);
        }
        List<DeathPhoto> photos = photos();
        if (photos.isEmpty()) return y;
        return photoStrip.draw(g, this.font, photos, this.width, y, this.height - 30, mouseX, mouseY, settled());
    }

    /** The photo page's four stat tiles in one row. Returns the y below the row. */
    private int drawPhotoStats(GuiGraphics g, DeathStatsPacket s, int left, int w, int y) {
        int colW = w / 4;
        int cellW = Math.min(96, colW - 8);
        drawCell(g, left + colW / 2, y, Integer.toString(s.photoShots()), "gui.dungeontrain.death.photos.lbl_taken", cellW);
        drawCell(g, left + colW + colW / 2, y, Integer.toString(s.photosViewed()), "gui.dungeontrain.death.photos.lbl_viewed", cellW);
        drawCell(g, left + 2 * colW + colW / 2, y, Integer.toString(s.tributesMade()), "gui.dungeontrain.death.photos.lbl_tributes", cellW);
        drawCell(g, left + 3 * colW + colW / 2, y, Integer.toString(s.tributeEmeralds()), "gui.dungeontrain.death.photos.lbl_emeralds", cellW);
        return y + 30;
    }

    /** True when any of the photo page's stats is above zero. */
    private static boolean hasPhotoStats(DeathStatsPacket s) {
        return s != null && (s.photoShots() > 0 || s.photosViewed() > 0 || s.tributesMade() > 0 || s.tributeEmeralds() > 0);
    }

    /**
     * This death's photos: the camera frames from the death packet, then the frozen ride gallery
     * (only while ride snapshots are on). {@link DeathPhotoSet#of} hands back the same set while
     * those inputs are unchanged, so developed camera textures survive every frame and page swap.
     */
    private DeathPhotoSet photoSet() {
        DeathStatsPacket s = stats();
        return DeathPhotoSet.of(
                s != null ? s.cameraFrames() : List.of(),
                !foreign && ClientDisplayConfig.isRideSnapshotsEnabled() ? RideSnapshotGallery.all() : List.of());
    }

    private List<DeathPhoto> photos() {
        return photoSet().photos();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (photoViewer.isOpen()) return photoViewer.keyPressed(photos(), keyCode);
        // Zoomed in on the tribute TV: Esc steps back to the room, the page staying on the screen.
        // Esc steps back; so does Enter while typing in a field, as chat gives the keys back on Enter.
        boolean enterInField = textFieldFocused()
            && (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER);
        if ((keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE || enterInField)
            && (games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.leaveZoom(this)
                || games.brennan.dungeontrain.client.tributeroom.TributeTvShowcase.leaveZoom(this))) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ---- the tribute TV's fullscreen toggle --------------------------------------------------

    /** Whether this page is showing on a tribute TV (the visit's, or one on the train). */
    /**
     * Perks on, our own death, the room not entered yet: the ways out (Exit, and Done on the last page)
     * lead into the tribute room, the TV carrying on with this page. Also true while that move plays, so
     * the picture dissolving into the TV is the page as it was left. Hardcore (no room) and a room the
     * server refused keep Board anew and Leave.
     */
    private boolean beforeRoom() {
        if (foreign || farewell()) return false;
        if (games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.arrivingFrom(this)) return true;
        if (!games.brennan.dungeonperks.perks.PerksGate.isOnClient()) return false;
        if (games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.isActive() || games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.roomRefused() || onTv()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.isDeadOrDying()) return false;
        return mc.level == null || !mc.level.getLevelData().isHardcore();
    }

    /** Our own recap on the tribute room's TV (or lifted from it): Done only, no reboard or leave. */
    private boolean inRoom() {
        return !foreign && games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.showsPage(this);
    }

    /** Exit or Done before the room: into it, this page going onto the games.brennan.dungeontrain.client.tributeroom.TributeTvVisit. */
    private void enterRoom(String target) {
        UiAnalytics.click(UiAnalytics.SURFACE_DEATH_SCREEN, target);
        games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.beginFromRecap(this);
    }

    private boolean onTv() {
        return games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.showsPage(this)
            || games.brennan.dungeontrain.client.tributeroom.TributeTvShowcase.showsPage(this);
    }

    /** Whether the page is up on the window right now rather than drawn only on the TV. */
    private boolean zoomedOnWindow() {
        return this.minecraft != null && this.minecraft.screen == this;
    }

    /** The corner chip: lift the page onto the window, or, once it is there, put it back on the TV. */
    private void toggleFullscreen() {
        if (zoomedOnWindow()) {
            if (!games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.leaveZoom(this)) {
                games.brennan.dungeontrain.client.tributeroom.TributeTvShowcase.leaveZoom(this);
            }
            return;
        }
        if (!games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.lift(this)) {
            games.brennan.dungeontrain.client.tributeroom.TributeTvShowcase.lift(this);
        }
    }

    static final int FULLSCREEN_CHIP_W = 24;

    /**
     * A chip with a fullscreen glyph, four corner brackets, for a page still on its TV. Lit while the
     * crosshair is over it.
     */
    private Rect drawFullscreenChip(GuiGraphics g, int x, int y, int mouseX, int mouseY) {
        int s = 14, w = FULLSCREEN_CHIP_W;
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + s;
        g.fill(x, y, x + w, y + s, fade(hover ? 0x99FFFFFF : 0x66000000));
        drawBorder(g, x, y, w, s, hover ? 0xFFFFFFFF : CHIP_LV_BORDER);
        int c = fade(hover ? 0xFF101010 : CHIP_LV_TEXT);
        int l = x + (w - 8) / 2, t = y + 3, r = l + 8, b = y + s - 3; // 8x8 glyph box, centred
        // Corner brackets, each two 3px arms.
        g.fill(l, t, l + 3, t + 1, c); g.fill(l, t, l + 1, t + 3, c);
        g.fill(r - 3, t, r, t + 1, c); g.fill(r - 1, t, r, t + 3, c);
        g.fill(l, b - 1, l + 3, b, c); g.fill(l, b - 3, l + 1, b, c);
        g.fill(r - 3, b - 1, r, b, c); g.fill(r - 1, b - 3, r, b, c);
        return new Rect(x, y, w, s);
    }

    /** Whether a text field on this page has the keyboard. */
    public boolean textFieldFocused() {
        return getFocused() instanceof EditBox box && box.isFocused();
    }

    /**
     * Give the page's text field the keyboard, for a page just lifted onto the window because a
     * click on the TV landed on that field. {@link #init} rebuilt the field, so the focus is set anew.
     */
    public void focusTextField() {
        if (commentBox == null) return;
        setFocused(commentBox);
        commentBox.setFocused(true);
    }

    /** Take the keyboard back from any text field, as the page goes back down onto the TV. */
    public void blurTextField() {
        if (commentBox != null) commentBox.setFocused(false);
        if (getFocused() instanceof EditBox) setFocused(null);
    }

    // ---- the tribute TV's channel controls -----------------------------------------------------

    /** Next page, as the Next Screen button does. For the tribute TV, where a click is the only control. */
    public void tvAdvance() {
        advance();
    }

    /** Whether the page showing is the last one, the platform (board anew) page: the TV button loops from here. */
    public boolean tvOnLastPage() {
        return !pages.isEmpty() && pages.get(currentPage).kind() == Kind.PLATFORM;
    }

    /** Back to the first page, leaving any chip-opened detour: the TV starting the recap over. */
    public void tvRestart() {
        chipReturnPage = -1;
        surveyTour = false;
        returnToStartAfterBug = false;
        if (!pages.isEmpty() && currentPage != 0) startTransition(0);
    }

    /** Previous page, as the back button does. */
    public void tvBack() {
        back();
    }

    /**
     * Whether the page showing needs the player's hands — a form to fill, a strip to scroll, a button
     * to press — and so has to come up on the window rather than be driven from the TV.
     */
    public boolean tvPageTakesInput() {
        if (pages.isEmpty()) return false;
        return switch (pages.get(currentPage).kind()) {
            case SURVEY, BUG_RESPONSE, DONATE, PHOTOS, PLATFORM -> true;
            default -> false;
        };
    }

    private void drawKicker(GuiGraphics g, int cx, int y, String key) {
        // Pinned to the top: the page's y arrives shifted down by the centring.
        drawCenteredStr(g, Component.translatable(key), cx, y - contentShift, KICKER);
    }

    private void drawSecLabel(GuiGraphics g, int cx, int y, String key) {
        drawCenteredStr(g, Component.translatable(key), cx, y, KICKER);
    }

    private int drawQuestion(GuiGraphics g, String text, int cx, int w, int y) {
        return DeathScreenText.drawQuestion(g, this.font, text, cx, w, y, fade(QUESTION));
    }

    private int drawNarration(GuiGraphics g, String text, int cx, int w, int y) {
        return DeathScreenText.drawNarration(g, this.font, text, cx, w, y, fade(NARR));
    }

    /** See {@link DeathScreenText#styled}: number figures white, the rest in the page colour. */
    private Component styled(String raw) {
        return DeathScreenText.styled(raw);
    }

    private int drawCentered(GuiGraphics g, Component text, int cx, int w, int y, int color) {
        return DeathScreenText.drawCentered(g, this.font, text, cx, w, y, fade(color));
    }

    private void drawCell(GuiGraphics g, int centerX, int y, String value, String labelKey) {
        drawCell(g, centerX, y, value, labelKey, 96);
    }

    private void drawCell(GuiGraphics g, int centerX, int y, String value, String labelKey, int cw) {
        drawCell(g, centerX, y, value, labelKey, cw, VALUE);
    }

    private void drawCell(GuiGraphics g, int centerX, int y, String value, String labelKey, int cw, int valueColor) {
        drawCell(g, centerX, y, value, Component.translatable(labelKey), cw, valueColor);
    }

    private void drawCell(GuiGraphics g, int centerX, int y, String value, Component label, int cw, int valueColor) {
        int ch = 26;
        int x = centerX - cw / 2;
        g.fill(x, y, x + cw, y + ch, fade(TILE_BG));
        drawBorder(g, x, y, cw, ch, TILE_BORDER);
        drawCenteredStr(g, value, centerX, y + 4, valueColor);
        drawFittedStr(g, label, centerX, y + 4 + this.font.lineHeight + 1, cw - 2, LABEL);
    }

    /**
     * A caption centred in {@code maxW}, shrunk to fit when it would otherwise run past the cell.
     *
     * <p>The cells are 85px at the widest the page ever gets, which "Costs Covered" already fills
     * most of — and the captions are translated into twenty languages, where a phrase that fits in
     * English routinely does not ("Updates this week" is 94px before anyone translates it). Without
     * this the overflow lands silently in whichever locales happen to be long, on a page nobody
     * reviews in twenty languages. Scaling is the same {@code PoseStack} trick
     * {@link #drawPortraitName} uses for over-long player names.</p>
     */
    private void drawFittedStr(GuiGraphics g, Component text, int cx, int y, int maxW, int color) {
        int tw = this.font.width(text);
        if (tw <= maxW) {
            drawCenteredStr(g, text, cx, y, color);
            return;
        }
        float scale = (float) maxW / tw;
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, y, 0.0);
        ps.scale(scale, scale, 1.0f);
        g.drawString(this.font, text, -tw / 2, 0, fade(color), false);
        ps.popPose();
    }

    /** The portrait subject's name, centered under the figure and shrunk to fit {@code maxW}. */
    private void drawPortraitName(GuiGraphics g, String name, int centerX, int topY, int maxW) {
        if (name == null || name.isEmpty()) return;
        int tw = this.font.width(name);
        float scale = tw > maxW ? (float) maxW / tw : 1.0f;
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(centerX, topY, 0.0);
        ps.scale(scale, scale, 1.0f);
        g.drawString(this.font, name, -tw / 2, 0, fade(VALUE), false);
        ps.popPose();
    }

    /**
     * The train fading into the dark — solid carriages on the left dissolving
     * into fainter ones. The solid run grows with the page: a
     * single carriage on the first screen, filling the whole rail by the last,
     * where the fade falls away and only the assembled train remains
     * — a train that completes itself exactly as the narrative ends.
     */
    /**
     * The page's train, in the top bar between the brand and the leftmost chip, its rail on the chips'
     * bottom edge, so every page's text starts just under its kicker. Left out when the bar is too
     * narrow for a few carriages.
     */
    /** This frame's centring offset; the kicker draws {@code contentShift} higher so it stays put. */
    private int contentShift;
    /** Each page's content bottom from its last frame, as if drawn unshifted. */
    private final java.util.Map<Integer, Integer> contentBottoms = new java.util.HashMap<>();

    /**
     * How far down to move a page's content (all but its kicker) so it sits centred between the
     * kicker and the footer. Zero for pages laid out against the bottom of the screen (the nap sky,
     * the supporter list, the photo strip, the live pages), whose height follows the screen.
     */
    /** Unused height between this page's content (last frame) and the footer; 0 before the first measure. */
    private int freeRoom() {
        Integer bottom = contentBottoms.get(currentPage);
        if (bottom == null) return 0;
        return Math.max(0, (this.height - CENTRE_FOOT_Y) - bottom);
    }

    private static int contentTop() {
        return CONTENT_TOP_Y + (LiveStreamController.get().postMortem() ? LIVE_HUD_DROP : 0);
    }

    private int centredShift(Page page) {
        switch (page.kind()) {
            case ONGOING, DONATE, BROADCAST, CROWD -> { return 0; }
            case PHOTOS -> { if (!photos().isEmpty()) return 0; }
            default -> { }
        }
        Integer bottom = contentBottoms.get(currentPage);
        if (bottom == null) return 0;
        int top = contentTop() + 14 + TRAIN_GAP;   // where content starts under the kicker
        int room = (this.height - CENTRE_FOOT_Y) - top;
        int used = bottom - top;
        return Math.max(0, (room - used) / 2);
    }

    private void drawTopTrain(GuiGraphics g) {
        int left = 12 + this.font.width(Component.translatable("gui.dungeontrain.death.narr.brand")) + TOP_TRAIN_MARGIN;
        int right = this.width - 10;
        for (Rect r : new Rect[] {leaveRect, reboardRect, deleteWorldRect, photosRect, dollarRect, envelopeRect, perksRect, fullscreenRect}) {
            if (r != null) right = Math.min(right, r.x());
        }
        right -= TOP_TRAIN_MARGIN;
        if (right - left < TOP_TRAIN_MIN_W) return;
        // drawTrain puts the rail 30 below y: -8 lays it along the chips' bottom edge (y 22).
        drawTrain(g, left, right - left, -8, currentPage);
    }

    private void drawTrain(GuiGraphics g, int left, int w, int y, int advance) {
        DeathScreenText.drawTrain(g, this.font, left, w, y, advance, pages.size(), this::fade);
    }

    /** A single beveled inventory-style slot (matches the loadout slots). */
    private void drawSlot(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + SLOT, y + SLOT, fade(SLOT_BG));
        g.fill(x, y, x + SLOT, y + 1, fade(SLOT_DARK));
        g.fill(x, y, x + 1, y + SLOT, fade(SLOT_DARK));
        g.fill(x, y + SLOT - 1, x + SLOT, y + SLOT, fade(SLOT_LIGHT));
        g.fill(x + SLOT - 1, y, x + SLOT, y + SLOT, fade(SLOT_LIGHT));
    }

    /**
     * Cargo-page hover tooltips: worn-gear item tooltips, the chest/book cargo-icon labels,
     * advancement titles (within the scroll viewport), and the see-all button. Uses the row
     * geometry + clickable regions captured during {@link #drawGear}. One tooltip at a time.
     */
    private void drawCargoTooltips(GuiGraphics g, DeathStatsPacket s, int mouseX, int mouseY) {
        if (cargoRowY >= 0 && cargoSx >= 0) {
            ItemStack[] gear = { s.mostUsedWeapon(), s.armorHead(), s.armorChest(), s.armorLegs(), s.armorFeet() };
            int gap = 6;
            for (int i = 0; i < gear.length; i++) {
                int x = cargoSx + i * (SLOT + gap);
                ItemStack stack = gear[i];
                if (stack.isEmpty()) continue;
                if (mouseX >= x && mouseX < x + SLOT && mouseY >= cargoRowY && mouseY < cargoRowY + SLOT) {
                    g.renderTooltip(this.font, Screen.getTooltipFromItem(Minecraft.getInstance(), stack),
                            stack.getTooltipImage(), mouseX, mouseY);
                    return;
                }
            }
        }
        if (containersRect != null && containersRect.has(mouseX, mouseY)) {
            g.renderTooltip(this.font, Component.translatable("gui.dungeontrain.death.narr.tip_loot"), mouseX, mouseY);
            return;
        }
        if (booksRect != null && booksRect.has(mouseX, mouseY)) {
            g.renderTooltip(this.font, Component.translatable("gui.dungeontrain.death.narr.tip_books"), mouseX, mouseY);
            return;
        }
        if (writtenRect != null && writtenRect.has(mouseX, mouseY)) {
            g.renderTooltip(this.font, Component.translatable("gui.dungeontrain.death.narr.tip_written"), mouseX, mouseY);
            return;
        }
        if (tamedRect != null && tamedRect.has(mouseX, mouseY)) {
            // The headline, then one line per remembered species — the run keeps a capped list, so a
            // very long run names its first few and the count above stays exact.
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("gui.dungeontrain.death.narr.tip_tamed"));
            for (ResourceLocation id : s.tamedAnimals()) {
                EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(id);
                if (type != null) {
                    lines.add(type.getDescription().copy().withStyle(ChatFormatting.GRAY));
                }
            }
            g.renderComponentTooltip(this.font, lines, mouseX, mouseY);
            return;
        }
        if (advViewport != null && advViewport.has(mouseX, mouseY)) {
            for (AdvIcon a : gearAdvIcons) {
                if (a.rect().has(mouseX, mouseY)) {
                    // Same content + tier colouring as the advancements-menu hover: title, then
                    // the description tinted by the frame's chat colour.
                    List<Component> lines = new ArrayList<>();
                    lines.add(a.title());
                    if (a.description() != null && !a.description().getString().isEmpty()) {
                        lines.add(a.description().copy().withStyle(a.type().getChatColor()));
                    }
                    g.renderComponentTooltip(this.font, lines, mouseX, mouseY);
                    return;
                }
            }
        }
        if (seeAllRect != null && seeAllRect.has(mouseX, mouseY)) {
            g.renderTooltip(this.font, Component.translatable("gui.dungeontrain.death.narr.see_all_adv"), mouseX, mouseY);
        }
    }

    /** Open the vanilla advancements screen (DT tab via DefaultAdvancementsTab); returns here on close. */
    private void openAdvancements() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return;
        openChild(new AdvancementsScreen(mc.getConnection().getAdvancements(), this));
    }

    private Rect drawChip(GuiGraphics g, int x, int y, Component text, int border, int textColor) {
        return drawChip(g, x, y, text, 0x66000000, border, textColor);
    }

    /** Where the pointer is this frame (the crosshair, on a TV), for every chip and button's hover. */
    private int hoverX = -1, hoverY = -1;

    private boolean hovering(int x, int y, int w, int h) {
        return hoverX >= x && hoverX < x + w && hoverY >= y && hoverY < y + h;
    }

    /** A colour lifted towards white, for a control under the pointer. */
    private static int lift(int argb, float amount) {
        int a = argb >>> 24, r = (argb >> 16) & 0xFF, gg = (argb >> 8) & 0xFF, b = argb & 0xFF;
        r += Math.round((255 - r) * amount);
        gg += Math.round((255 - gg) * amount);
        b += Math.round((255 - b) * amount);
        return (Math.max(a, 0xAA) << 24) | (r << 16) | (gg << 8) | b;
    }

    /** A chip; under the pointer it fills brighter, with a white border and a wider halo. */
    private Rect drawChip(GuiGraphics g, int x, int y, Component text, int bg, int border, int textColor) {
        int w = this.font.width(text) + 16, h = 14;
        boolean hover = hovering(x, y, w, h);
        if (hover) g.fill(x - 2, y - 2, x + w + 2, y + h + 2, fade(0x66FFFFFF));
        g.fill(x, y, x + w, y + h, fade(hover ? lift(bg, 0.35f) : bg));
        drawBorder(g, x, y, w, h, hover ? 0xFFFFFFFF : border);
        g.drawString(this.font, text, x + 8, y + (h - this.font.lineHeight) / 2 + 1, fade(hover ? 0xFFFFFFFF : textColor), false);
        return new Rect(x, y, w, h);
    }

    /** A bevelled button; under the pointer it brightens, its bevel turns white and a halo rings it. */
    private Rect drawBevel(GuiGraphics g, int x, int y, int w, int h, Component text,
                           int bg, int light, int dark, int textColor) {
        boolean hover = hovering(x, y, w, h);
        if (hover) g.fill(x - 2, y - 2, x + w + 2, y + h + 2, fade(0x66FFFFFF));
        g.fill(x, y, x + w, y + h, fade(hover ? lift(bg, 0.3f) : bg));
        g.fill(x, y, x + w, y + 2, fade(hover ? 0xFFFFFFFF : light));
        g.fill(x, y, x + 2, y + h, fade(hover ? 0xFFFFFFFF : light));
        g.fill(x, y + h - 2, x + w, y + h, fade(hover ? lift(dark, 0.5f) : dark));
        g.fill(x + w - 2, y, x + w, y + h, fade(hover ? lift(dark, 0.5f) : dark));
        drawCenteredStr(g, text, x + w / 2, y + (h - this.font.lineHeight) / 2 + 1, hover ? 0xFFFFFFFF : textColor);
        return new Rect(x, y, w, h);
    }

    private void drawBorder(GuiGraphics g, int x, int y, int w, int h, int color) {
        int c = fade(color);
        g.fill(x, y, x + w, y + 1, c);
        g.fill(x, y + h - 1, x + w, y + h, c);
        g.fill(x, y, x + 1, y + h, c);
        g.fill(x + w - 1, y, x + w, y + h, c);
    }

    private void drawCenteredStr(GuiGraphics g, String s, int cx, int y, int color) {
        g.drawString(this.font, s, cx - this.font.width(s) / 2, y, fade(color), false);
    }

    private void drawCenteredStr(GuiGraphics g, Component c, int cx, int y, int color) {
        g.drawString(this.font, c, cx - this.font.width(c) / 2, y, fade(color), false);
    }

    // ---- Formatters ----

    private static String fmtDist(double blocks) {
        return String.format(java.util.Locale.ROOT, "%,.0f m", blocks);
    }

    private static String fmtTime(long ticks) {
        long t = ticks / 20L, h = t / 3600L, m = (t % 3600L) / 60L, sec = t % 60L;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, sec) : String.format("%d:%02d", m, sec);
    }

    private static String fmtAboard(long ticks) {
        long t = ticks / 20L, h = t / 3600L, m = (t % 3600L) / 60L;
        return h > 0 ? (h + "h " + m + "m") : (m + "m");
    }

    private static String fmtDmg(double hp) {
        if (hp >= 1_000_000.0) return String.format(java.util.Locale.ROOT, "%.1fM", hp / 1_000_000.0);
        if (hp >= 10_000.0) return String.format(java.util.Locale.ROOT, "%.1fk", hp / 1_000.0);
        return String.format(java.util.Locale.ROOT, "%,.0f", hp);
    }

    @Override
    public boolean isPauseScreen() {
        // Like the vanilla death screen, do NOT pause — so the world keeps
        // ticking and the train engine keeps sounding behind the screen (which
        // we then fade out page by page). A nap is the exception: it is already
        // saved, so nothing may happen to the player behind the farewell.
        return farewell();
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void removed() {
        // NB: the last page's page_time is closed in the terminal actions (boardAnew / leaveOrQuit),
        // NOT here — removed() also fires when a child screen is pushed (Contribute window, gallery,
        // advancements), which must not end the current page's dwell.
        // Screen going away (Board anew / Leave / replaced) — hand the train back
        // to its normal world-driven volume. Not for a child screen that returns here (photos,
        // Contribute, advancements): the train stays as faded as the page that opened it.
        if (!openingChild) {
            TrainEngineSound.deathScreenActive = false;
            TrainEngineSound.deathFade = 1.0f;
        }
        portrait.clear();
        if (echoPage != null) echoPage.clear();
        if (crowdPage != null) crowdPage.clear();
        // Lift the gallery freeze. The world-leave paths clear the gallery anyway, but if the
        // screen is ever dismissed without disconnecting, capture/offload must resume normally.
        if (!foreign) RideSnapshotGallery.unfreeze();
    }
}
