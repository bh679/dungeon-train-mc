package games.brennan.dungeontrain.client.analytics;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.VersionInfo;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

/**
 * Fire-and-forget UI analytics for the Support funnel: the title screen's "Support the Mod" /
 * Discord / Patreon buttons and everything on the {@code SupportScreen} — clicks, whether the
 * player followed through past the vanilla ConfirmLinkScreen, and time spent on the page. Read
 * back by the data explorer's Finances page (dp-relay {@code revenue-report.js}).
 *
 * <p>These fire at the main menu where no Minecraft server exists, so this talks to the relay
 * directly over HTTPS ({@link DungeonTrain#relayBaseUrl()} → {@code POST /telemetry/ui-event}),
 * mirroring {@code RelayChatClient}. Every call is gated on the DiscordPresence network-access
 * consent ({@link DiscordPresenceClientConfig#isGranted()}) and is best-effort: fully async,
 * never throws, no retry — losing an analytics event to a network blip is fine (unlike
 * gameplay telemetry, which rides the durable server-side RelayOutbox).</p>
 *
 * <p>Also drives the death-screen donation funnel (dp-relay {@code deathfunnel-report.js}): every
 * page of {@code NarrativeDeathScreen} reports an {@code open} + a {@code page_time} tagged with a
 * {@code page} dimension (fall/deeds/gear/lives/survey/donate/platform/contribute), its Contribute /
 * Board-anew / Leave / "$"-chip buttons report {@code click}s, and each survey answer reports a
 * {@code survey_answer} carrying the game-defined {@code questionId} + chosen {@code score} (never
 * the free-text comment).</p>
 *
 * <p>Enum values ({@code surface}/{@code target}/{@code action}) — and the {@code page} dimension —
 * are whitelisted relay-side (dp-relay {@code ui-events.js}) — an unknown value is rejected with a
 * 400, so additions must land on both sides.</p>
 */
public final class UiAnalytics {

    private static final Logger LOGGER = LogUtils.getLogger();

    // Surfaces
    public static final String SURFACE_SUPPORT_PAGE = "support_page";
    public static final String SURFACE_TITLE_SCREEN = "title_screen";
    // The death-screen "support the line" donation page. Must stay in lock-step with the relay's
    // ui-events.js SURFACES whitelist, or click/confirm events 400 silently.
    public static final String SURFACE_DEATH_SCREEN = "death_screen";
    // The in-game ESC menu's Discord / Support the Mod row (PauseMenuLinksHandler). Kept apart from
    // title_screen so the funnel can tell a mid-run tap from a main-menu one — they are very
    // different moments. Same lock-step rule with ui-events.js SURFACES.
    public static final String SURFACE_PAUSE_MENU = "pause_menu";
    // The Shaders page, reached from the title screen — its own surface so the shader funnel
    // (opened → picked a pack → downloaded → applied) does not have to be teased back out of the
    // title screen's traffic.
    public static final String SURFACE_SHADERS = "shaders";
    // The main-menu Videos page (VideosScreen): each row opened is a TARGET_VIDEO_OPEN click, then
    // the confirm from vanilla's link screen. Whitelisted relay-side as `videos_page`.
    public static final String SURFACE_VIDEOS = "videos_page";
    /** The Community Rewards page (the shelf "See All Rewards" opens). Relay ui-events.js SURFACES. */
    public static final String SURFACE_REWARDS_PAGE = "rewards_page";
    // The Mod of the Year popup (client/moty/ModOfTheYearPopupScreen). Its targets come from
    // ModOfTheYear.Ask#analyticsTarget (one per ask, plus _done / _later), not constants here.
    // Lock-step with ui-events.js SURFACES + TARGETS.
    public static final String SURFACE_MOTY_POPUP = "moty_popup";
    // The note after a low NPS score that mentions AI (client/survey/KnownFeatureNoteScreen, or its death-screen page): note, policy, close.
    public static final String SURFACE_NPS_AI_NOTE = "nps_ai_note";
    // Targets
    public static final String TARGET_PAGE = "page";
    public static final String TARGET_SUPPORT = "support";
    public static final String TARGET_DONATE = "donate";
    public static final String TARGET_PATREON = "patreon";
    // The China payment button (a Stripe link; WeChat Pay today) shown to Chinese-locale clients in
    // Patreon's slot — see PaymentLinks. Separate from TARGET_DONATE so the funnel can show whether
    // the China route converts. Lock-step with ui-events.js TARGETS.
    public static final String TARGET_DONATE_CN = "donate_cn";
    // The three named price points, on both the Support page and the death-screen Contribute window
    // (see SupportTier, which owns the mapping). Named for the tier's identity rather than its
    // amount: the amount is a quantity multiplier the operator can re-price without a mod release,
    // so a target called "donate_30" would quietly start meaning something else the day it changed.
    // Lock-step with ui-events.js TARGETS.
    public static final String TARGET_DONATE_HELP_DEV = "donate_help_dev";
    public static final String TARGET_DONATE_BIG_FAN = "donate_big_fan";
    public static final String TARGET_DONATE_SERVER_COSTS = "donate_server_costs";
    /**
     * The Contribute panel's "See All Rewards" button. Each reward's Give button reports its own
     * target, {@code reward_<id>} ({@code CommunityRewards.Reward#analyticsTarget}); relay
     * ui-events.js lists all six.
     */
    public static final String TARGET_REWARDS = "rewards";
    // The Adult / Kid answer on the first-launch consent card (and on any later re-ask). Lock-step
    // with the relay's ui-events.js TARGETS whitelist, or these 400 silently.
    public static final String TARGET_CONTENT_MODE_ADULT = "content_mode_adult";
    public static final String TARGET_CONTENT_MODE_KID = "content_mode_kid";
    public static final String TARGET_AFFILIATE = "affiliate";
    public static final String TARGET_DISCORD = "discord";
    // The title-screen Bilibili logomark, shown above Discord to Chinese-language clients only (see
    // TitleScreenCreditsButton). Separate from TARGET_DISCORD so the funnel can show whether the
    // China-reachable community link is the one those players actually take — Discord is blocked
    // there, so counting both as one number would hide the whole point of the icon. Lock-step with
    // ui-events.js TARGETS: until the relay whitelists `bilibili`, these 400 silently and the button
    // still works.
    public static final String TARGET_BILIBILI = "bilibili";
    // "Help Translate" on the Support page — the one button there that stays inside the game, so it
    // records a click and no confirm (there is no external link to follow through on). Lock-step
    // with ui-events.js TARGETS: until the relay whitelists `translate`, these 400 silently.
    public static final String TARGET_TRANSLATE = "translate";
    // The title-screen spyglass icon → the Video Tools page (TitleScreenCreditsButton). Needs
    // "video_tools" in the relay's ui-events.js TARGETS whitelist, like every target above, or the
    // event 400s and is dropped; the Discord button ON that page reports as TARGET_DISCORD from the
    // title-screen surface, so the funnel keeps counting Discord clicks either way.
    public static final String TARGET_VIDEO_TOOLS = "video_tools";
    // The title-screen play-mark icon → the Videos page (TitleScreenCreditsButton), and a row on
    // that page → the browser (VideosScreen). Both whitelisted in the relay's ui-events.js TARGETS
    // alongside this change. Which video was opened is deliberately not recorded — the funnel wants
    // "do players open the page and follow through", not a per-creator scoreboard.
    public static final String TARGET_VIDEOS = "videos";
    public static final String TARGET_VIDEO_OPEN = "video_open";
    // "Submit a video" on the Videos page: the click opens the submit screen, the confirm is the
    // relay accepting the link (yes) or refusing it (no). Whitelisted alongside the two above.
    public static final String TARGET_VIDEO_SUBMIT = "video_submit";
    // The ⚑ on a Videos-page row: click = the flag screen opened, confirm = the relay recorded a flag.
    public static final String TARGET_VIDEO_FLAG = "video_flag";
    // Brennan's channel icons at the bottom of the Videos page (Bilibili and Discord reuse their
    // targets above, on the videos_page surface).
    public static final String TARGET_YOUTUBE = "youtube";
    public static final String TARGET_INSTAGRAM = "instagram";
    // The pause menu's socials row (PauseMenuSocialsRow) reports each icon under its SocialLinks id:
    // youtube and instagram above, these for the rest. Lock-step with ui-events.js TARGETS: until the
    // relay whitelists them these 400 silently and the icons still work.
    public static final String TARGET_TIKTOK = "tiktok";
    public static final String TARGET_X = "x";
    public static final String TARGET_FACEBOOK = "facebook";
    public static final String TARGET_THREADS = "threads";
    public static final String TARGET_BLUESKY = "bluesky";
    public static final String TARGET_TWITCH = "twitch";
    public static final String TARGET_KICK = "kick";
    // The cycling Socials icon beside Discord, which shows or hides that row. Same whitelist caveat.
    public static final String TARGET_SOCIALS_SHOW = "socials_show";
    public static final String TARGET_SOCIALS_HIDE = "socials_hide";
    // "Reset Everything" on the Video Tools page — opening the confirm screen, not the wipe itself.
    // Same whitelist caveat as above: until the relay knows "video_tools_reset" this 400s silently,
    // which costs a funnel row and nothing else.
    public static final String TARGET_VIDEO_TOOLS_RESET = "video_tools_reset";
    // The title-screen Shaders button, and the three things done on the page it opens. Same
    // whitelist caveat as the two above: until the relay's ui-events.js TARGETS knows these they
    // 400 silently, which costs a funnel row and nothing else.
    public static final String TARGET_SHADERS = "shaders";
    public static final String TARGET_SHADER_DOWNLOAD = "shader_download";
    public static final String TARGET_SHADER_APPLY = "shader_apply";
    public static final String TARGET_SHADERS_OFF = "shaders_off";
    public static final String TARGET_SHADER_SETTINGS = "shader_settings";
    // Death-screen button targets (see NarrativeDeathScreen). Lock-step with ui-events.js TARGETS.
    // The currency button on the Contribute screens (client/support/currency/CurrencyPicker): a bare
    // click when its list opens, and currencyPicked() with the chosen code. Lock-step with
    // ui-events.js TARGETS, which also takes the optional `currency` field.
    public static final String TARGET_CURRENCY = "currency";
    public static final String TARGET_CONTRIBUTE = "contribute"; // "Contribute" opens the donate-options window
    public static final String TARGET_BOARD_ANEW = "board_anew";  // "Board anew" — start the next run
    public static final String TARGET_LEAVE = "leave";           // "Leave" — back to title / quit
    public static final String TARGET_CHIP = "chip";             // the "$" top-bar chip → donate page
    // A mod recommendation was sent from the MODREC page. The mod itself is NOT a funnel dimension —
    // which mods get recommended is counted by /telemetry/mod-rec, this is only the button press.
    public static final String TARGET_MOD_RECOMMEND = "mod_recommend";
    public static final String TARGET_MOD_HACK_REPORT = "mod_hack_report";

    // Death-screen page identities (the {@code page} dimension on open / page_time / survey_answer).
    // Lock-step with ui-events.js PAGES. The eight paginated death-screen pages, plus the full-screen
    // Contribute (donate-options) window that layers over the DONATE page.
    public static final String PAGE_FALL = "fall";
    public static final String PAGE_DEEDS = "deeds";
    public static final String PAGE_GEAR = "gear";
    public static final String PAGE_LIVES = "lives";
    public static final String PAGE_SURVEY = "survey";
    // Reserved: the mod-recommendations page left the death screen, but older jars still send it and
    // the relay's ui-events.js keeps accepting it.
    public static final String PAGE_MODREC = "modrec";
    public static final String PAGE_DONATE = "donate";
    public static final String PAGE_PLATFORM = "platform";
    public static final String PAGE_CONTRIBUTE = "contribute";
    // The Live Eye death pages ("the broadcast", "the crowd"). Lock-step with ui-events.js PAGES, which
    // must accept them before a jar that sends them ships, or those events 400 as bad_page.
    public static final String PAGE_BROADCAST = "broadcast";
    public static final String PAGE_CROWD = "crowd";

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1) // relay is HTTP/1.1; avoids h2c against a bare-Node relay (matches RelayChatClient)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    /**
     * The A/B experiment + arm this client is in, stamped on every death-screen event so the whole
     * funnel — not just the final click — is comparable per arm. Set once per death screen from the
     * relay-published experiment (see {@code DonateExperiment}); null when none applies, which is
     * every jar's state until an experiment is running and is what the relay reads as "no
     * dimension".
     *
     * <p>Static rather than a parameter on all sixteen call sites: the assignment is a property of
     * the session, and threading it through every {@code click}/{@code pageOpen} would put a
     * chance to forget it at each one — a silently unlabelled event is indistinguishable from a
     * player who was never in the experiment.</p>
     *
     * <p>Both fields are validated relay-side against {@code ^[a-z0-9_]{1,32}$} and simply dropped
     * when malformed, so a bad value costs the breakdown rather than the event.</p>
     */
    private static volatile String experimentId = null;
    private static volatile String variant = null;
    // Which card pair was on screen. Only the rotating arm sets this — a fixed arm's id already
    // says what it drew — and it is a SEPARATE dimension from `variant` on purpose: the arm is the
    // treatment being compared, the pair is a detail inside one arm's rows. Folding the pair into
    // the variant would create five phantom arms nobody was assigned to.
    private static volatile String pair = null;

    private UiAnalytics() {}

    /**
     * Record which experiment arm this client drew, for every subsequent event. Passing null for
     * either clears the dimension — an experiment that has ended stops labelling events rather
     * than continuing to claim an arm that no longer exists.
     */
    public static void setVariant(String experiment, String arm) {
        setVariant(experiment, arm, null);
    }

    /**
     * As {@link #setVariant(String, String)}, additionally recording which card {@code pair} was
     * drawn — set by the rotating arm, whose own id cannot say what was on screen. Null for every
     * fixed arm.
     */
    public static void setVariant(String experiment, String arm, String cardPair) {
        experimentId = experiment == null || experiment.isBlank() ? null : experiment;
        variant = arm == null || arm.isBlank() ? null : arm;
        pair = cardPair == null || cardPair.isBlank() ? null : cardPair;
    }

    /**
     * A currency was picked on the Contribute screens' currency button: a {@link #TARGET_CURRENCY}
     * click carrying the ISO code (opening the list is a bare click on the same target).
     */
    public static void currencyPicked(String surface, String code) {
        send(surface, TARGET_CURRENCY, "click", -1, null, null, -1, -1, code);
    }

    /** A button/link was pressed (before any confirm screen). */
    public static void click(String surface, String target) {
        send(surface, target, "click", -1, null, null, -1, -1, null);
    }

    /**
     * The Adult / Kid content mode was answered on the consent card. Fires on every exit path, because
     * the card records the answer on every exit path.
     *
     * <p>Two targets rather than one event carrying a value: every other event here is a bare
     * surface+target+action, and the funnel counts them the same way, so a split keeps the Adult and
     * Kid counts directly comparable with the rest of the title-screen funnel.</p>
     *
     * <p>Note this rides the same network-consent gate as every other UI event, so an answer given by a
     * player who then declines the connection never leaves their machine — the Adult/Kid split measures
     * consenting players only, which is also the only population it can honestly describe.</p>
     */
    public static void contentModeChosen(boolean kid) {
        click(SURFACE_TITLE_SCREEN, kid ? TARGET_CONTENT_MODE_KID : TARGET_CONTENT_MODE_ADULT);
    }

    /** The ConfirmLinkScreen resolved — {@code yes} means the external link actually opened. */
    public static void confirm(String surface, String target, boolean yes) {
        send(surface, target, yes ? "confirm_yes" : "confirm_no", -1, null, null, -1, -1, null);
    }

    /**
     * A prompt identified by {@code target} was put on screen (fire once per visit, from the
     * constructor). Unlike {@link #pageOpen(String)}, the target says WHICH prompt, so a surface
     * that shows several (the Mod of the Year asks) can count each one's views.
     */
    public static void shown(String surface, String target) {
        send(surface, target, "open", -1, null, null, -1, -1, null);
    }

    /** A tracked page was opened (fire once per visit — from the screen's constructor, not init()). */
    public static void pageOpen(String surface) {
        send(surface, TARGET_PAGE, "open", -1, null, null, -1, -1, null);
    }

    /** A tracked page was closed after {@code durationMs} on it (fire once per visit). */
    public static void pageTime(String surface, long durationMs) {
        send(surface, TARGET_PAGE, "page_time", Math.max(0, durationMs), null, null, -1, -1, null);
    }

    /**
     * A tracked page identified by {@code page} was opened. Used by multi-page surfaces (the death
     * screen) where a bare {@code surface} isn't enough — {@code page} names which of the pages
     * (fall/deeds/gear/…) was viewed. Lock-step with ui-events.js PAGES.
     */
    public static void pageOpen(String surface, String page) {
        pageOpen(surface, page, null);
    }

    /**
     * As {@link #pageOpen(String, String)} but carrying the datapack-defined {@code questionId} for
     * a survey page — the death screen has one survey page per question, so {@code page="survey"}
     * alone can't tell them apart. Null/blank for non-survey pages. Lock-step with ui-events.js.
     */
    public static void pageOpen(String surface, String page, String questionId) {
        send(surface, TARGET_PAGE, "open", -1, page, questionId, -1, -1, null);
    }

    /** As {@link #pageTime(String, long)} but identifying which multi-page {@code page} was left. */
    public static void pageTime(String surface, String page, long durationMs) {
        pageTime(surface, page, null, durationMs);
    }

    /** As {@link #pageTime(String, String, long)} but carrying a survey page's {@code questionId}. */
    public static void pageTime(String surface, String page, String questionId, long durationMs) {
        send(surface, TARGET_PAGE, "page_time", Math.max(0, durationMs), page, questionId, -1, -1, null);
    }

    /**
     * A death-screen survey answer was submitted: {@code questionId} is the datapack-defined
     * question id, {@code score} the chosen rating on a 0..{@code scoreMax} scale. Game-defined
     * enums only — never the free-text comment. Fired once per question (see maybeSubmit).
     */
    public static void surveyAnswer(String surface, String questionId, int score, int scoreMax) {
        send(surface, TARGET_PAGE, "survey_answer", -1, PAGE_SURVEY, questionId, score, scoreMax, null);
    }

    /** Consent-gate, build, and POST one event. Never throws; failures are debug-logged only. */
    private static void send(String surface, String target, String action, long durationMs,
                             String page, String questionId, int score, int scoreMax, String currency) {
        try {
            if (!DiscordPresenceClientConfig.isGranted()) {
                return; // no network consent — no analytics, full stop
            }
            Minecraft mc = Minecraft.getInstance();
            UUID uuid = mc != null && mc.getUser() != null ? mc.getUser().getProfileId() : null;
            if (uuid == null) {
                return; // relay requires a uuid; a launcher without one just isn't counted
            }
            String player = mc.getUser() != null ? mc.getUser().getName() : null;
            JsonObject payload = buildPayload(
                    noDashes(uuid), player, VersionInfo.VERSION, surface, target, action, durationMs,
                    page, questionId, score, scoreMax, experimentId, variant, pair);
            // Which currency was picked on the currency button; the relay clamps it to an ISO code.
            if (currency != null && !currency.isBlank()) payload.addProperty("currency", currency);
            HttpRequest req = HttpRequest.newBuilder(
                            URI.create(DungeonTrain.relayBaseUrl() + "/telemetry/ui-event"))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.discarding())
                    .exceptionally(t -> {
                        LOGGER.debug("UiAnalytics: {} {}/{} failed: {}", action, surface, target, t.toString());
                        return null;
                    });
        } catch (Throwable t) {
            LOGGER.debug("UiAnalytics: send failed", t);
        }
    }

    /**
     * The core {@code /telemetry/ui-event} payload without the death-screen extras — kept as a thin
     * overload so the existing callers/tests read unchanged. Delegates with no {@code page} and no
     * survey fields.
     */
    static JsonObject buildPayload(String uuid, String player, String modVersion,
                                   String surface, String target, String action, long durationMs) {
        return buildPayload(uuid, player, modVersion, surface, target, action, durationMs,
                null, null, -1, -1);
    }

    /** The pre-experiment overload: no A/B dimension, which is what an unlabelled event carries. */
    static JsonObject buildPayload(String uuid, String player, String modVersion,
                                   String surface, String target, String action, long durationMs,
                                   String page, String questionId, int score, int scoreMax) {
        return buildPayload(uuid, player, modVersion, surface, target, action, durationMs,
                page, questionId, score, scoreMax, null, null, null);
    }

    /**
     * The full {@code /telemetry/ui-event} payload (see dp-relay {@code ui-events.js}). Pure — no
     * Minecraft bootstrap — so it unit-tests directly. Optional fields are omitted when unset:
     * {@code durationMs < 0} (only valid on {@code page_time}); {@code page} null/blank; and the
     * survey fields (only carried on {@code survey_answer}): {@code questionId} null/blank,
     * {@code score < 0}, {@code scoreMax < 0}.
     */
    static JsonObject buildPayload(String uuid, String player, String modVersion,
                                   String surface, String target, String action, long durationMs,
                                   String page, String questionId, int score, int scoreMax,
                                   String exp, String arm, String cardPair) {
        JsonObject payload = new JsonObject();
        payload.addProperty("uuid", uuid);
        if (player != null && !player.isBlank()) {
            payload.addProperty("player", player);
        }
        if (modVersion != null && !modVersion.isBlank()) {
            payload.addProperty("modVersion", modVersion);
        }
        payload.addProperty("surface", surface);
        payload.addProperty("target", target);
        payload.addProperty("action", action);
        if (durationMs >= 0) {
            payload.addProperty("durationMs", durationMs);
        }
        if (page != null && !page.isBlank()) {
            payload.addProperty("page", page);
        }
        if (questionId != null && !questionId.isBlank()) {
            payload.addProperty("questionId", questionId);
        }
        if (score >= 0) {
            payload.addProperty("score", score);
        }
        if (scoreMax >= 0) {
            payload.addProperty("scoreMax", scoreMax);
        }
        // The arm rides along only WITH its experiment: two experiments could both name an arm
        // `control`, so a bare variant is unattributable and the relay drops it anyway.
        if (exp != null && !exp.isBlank()) {
            payload.addProperty("exp", exp);
            if (arm != null && !arm.isBlank()) {
                payload.addProperty("variant", arm);
                // The pair is meaningless without the arm it sits inside, so it rides on the same
                // condition rather than on one of its own.
                if (cardPair != null && !cardPair.isBlank()) {
                    payload.addProperty("pair", cardPair);
                }
            }
        }
        return payload;
    }

    private static String noDashes(UUID uuid) {
        return uuid.toString().replace("-", "");
    }
}
