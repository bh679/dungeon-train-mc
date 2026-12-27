package games.brennan.dungeontrain.client.bugresponse;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.client.SurveyScreen;
import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.BugLogReporter;
import games.brennan.dungeontrain.client.ChatClickActions;
import games.brennan.dungeontrain.client.ClientLanguage;
import games.brennan.dungeontrain.client.perf.help.PerfHelpClient;
import games.brennan.dungeontrain.client.version.compare.Platform;
import games.brennan.dungeontrain.client.version.compare.VersionCompareScreen;
import games.brennan.dungeontrain.client.version.compare.VersionCompareState;
import games.brennan.dungeontrain.perfhelp.PerfSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.util.List;

/**
 * Answers a bug report sent from Discord Presence's on-demand survey ({@code /bug}, {@code /feedback})
 * in chat, the way the death screen answers one with {@link BugResponseCard}. The survey submit hook
 * ({@code SurveySubmitClientHook}, wired in {@code DungeonTrainClient}) hands the answer to
 * {@link #onSurveySubmit}; the response is posted once the survey has closed and the modpack listings
 * and changelog have arrived (or {@link #SETTLE_TIMEOUT_TICKS} has passed, so an offline report still
 * gets an answer, with fewer facts). The death screen never fires that hook, so it never doubles up.
 *
 * <p>The links in the response are chat-click actions ({@code chat.ChatClick}), not commands: nothing
 * reaches the server, so they work on any server and never touch run integrity.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class BugResponseChatNotifier {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Longest wait for listings after the survey closes before answering with what has arrived. */
    static final int SETTLE_TIMEOUT_TICKS = 200;

    /** The survey's comment field; DP's hook does not pass the comment, so it is read off the screen. */
    private static final String COMMENT_FIELD = "commentBox";

    private record Pending(BugIssue issue, boolean multiplayer, boolean crawlHint) {}

    /** Pause between a long response's headline and its details ({@link BugResponseChat.Messages}). */
    static final int LATER_DELAY_TICKS = 80;

    /** Render thread only. */
    private static Pending pending;
    private static int waitedTicks;
    private static List<Component> later = List.of();
    private static int laterInTicks;
    private static boolean commentFieldWarned;

    private BugResponseChatNotifier() {}

    /**
     * Survey submit hook: queue a chat response when {@code e} is the bug-report question answered
     * with a real bug (anything but "No").
     */
    public static void onSurveySubmit(SurveyQuestionPayload.Entry e, int score) {
        if (e == null || !BugLogReporter.BUG_REPORT_ID.equals(e.id())) return;
        if (score < 0 || score >= e.options().size()) return;
        String option = e.options().get(score);
        if (option.equalsIgnoreCase("No")) return;
        // A hack report is answered by the server's own line (hack.HackReportReply), not a bug response.
        if (option.equalsIgnoreCase(games.brennan.dungeontrain.client.hack.HackReportSubmit.HACK_OPTION)) return;

        Minecraft mc = Minecraft.getInstance();
        String comment = surveyComment(mc);
        BugIssue issue = BugIssueClassifier.classify(option, comment);
        boolean crawlHint = CrawlReportHint.applies(comment,
                games.brennan.dungeontrain.config.ClientDisplayConfig.isTrainCrawlEnabled());
        // Same rule as the death screen: our own world (LAN host included) is singleplayer.
        boolean multiplayer = mc.getSingleplayerServer() == null;
        LOGGER.info("[DungeonTrain] Bug report from the survey: option={} issue={} multiplayer={}",
                option, issue, multiplayer);
        VersionCompareState.ensureFetched();
        pending = new Pending(issue, multiplayer, crawlHint);
        waitedTicks = 0;
        later = List.of(); // a newer report replaces what was still to come
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (pending == null && later.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            pending = null; // left the world before it could be answered
            later = List.of();
            return;
        }
        if (!later.isEmpty() && --laterInTicks <= 0) {
            List<Component> lines = later;
            later = List.of();
            for (Component line : lines) mc.player.displayClientMessage(line, false);
        }
        if (pending == null) return;
        if (mc.screen instanceof SurveyScreen) return; // answer once the player is back in the game
        if (!settled() && ++waitedTicks < SETTLE_TIMEOUT_TICKS) return;

        Pending p = pending;
        pending = null;
        try {
            post(mc, p);
        } catch (Exception ex) {
            LOGGER.warn("[DungeonTrain] Could not post the bug report response: {}", ex.toString());
        }
    }

    /** Whether the modpack listings and changelog have arrived, or will not. */
    static boolean settled() {
        return VersionCompareState.status(Platform.MODRINTH) != VersionCompareState.Status.LOADING
                && VersionCompareState.status(Platform.CURSEFORGE) != VersionCompareState.Status.LOADING
                && VersionCompareState.ledgerStatus() != VersionCompareState.Status.LOADING;
    }

    private static void post(Minecraft mc, Pending p) {
        BugResponse.Result r = BugResponseCard.decideNow(p.issue(), p.multiplayer());
        List<BugResponseChat.TipLine> tips = r.kind() == BugResponse.Kind.LAG_TIPS
                ? BugResponseChat.tipLines(LagTips.applicable(null))
                : List.of();
        BugResponseChat.Messages m = BugResponseChat.messages(r, tips, ClientLanguage.selected());
        for (Component line : m.now()) mc.player.displayClientMessage(line, false);
        if (p.crawlHint()) mc.player.displayClientMessage(CrawlReportHint.line(), false);
        later = m.later();
        laterInTicks = LATER_DELAY_TICKS;
        if (p.issue() == BugIssue.LAG) PerfHelpClient.advised(PerfSource.LAG_REPORT_CHAT, r);
    }

    /** The comment typed into the open survey, or "" when it cannot be read. */
    public static String surveyComment(Minecraft mc) {
        if (!(mc.screen instanceof SurveyScreen screen)) return "";
        try {
            Field f = SurveyScreen.class.getDeclaredField(COMMENT_FIELD);
            f.setAccessible(true);
            return f.get(screen) instanceof EditBox box ? box.getValue() : "";
        } catch (ReflectiveOperationException | RuntimeException ex) {
            if (!commentFieldWarned) {
                commentFieldWarned = true;
                LOGGER.warn("[DungeonTrain] Survey comment unreadable ({}); bug reports from /bug and /feedback "
                        + "are classified by their option only", ex.toString());
            }
            return "";
        }
    }

    // ---- The response's links ----

    /** Wire the response's "See changes" and lag-tip links ({@code DungeonTrainClient.clientSetup}). */
    public static void registerClicks() {
        ChatClickActions.register(BugResponseChat.CLICK_ACTION, args -> {
            if (args.isEmpty()) return;
            Minecraft mc = Minecraft.getInstance();
            switch (args.get(0)) {
                case BugResponseChat.CHANGES -> mc.setScreen(new VersionCompareScreen(null));
                // Re-checked at click time: a tip that no longer applies does nothing.
                case BugResponseChat.TIP -> { if (args.size() > 1) runTip(args.get(1)); }
                case CrawlReportHint.SETTING -> {
                    if (args.size() > 1 && CrawlReportHint.TRAIN_CRAWL.equals(args.get(1))) {
                        mc.setScreen(new games.brennan.dungeontrain.client.DungeonTrainClientOptionsScreen(null,
                                games.brennan.dungeontrain.client.ClientOptionsTab.Row.TRAIN_CRAWL));
                    }
                }
                default -> { }
            }
        });
    }

    private static void runTip(String id) {
        for (LagTips.Tip tip : LagTips.applicable(null)) {
            if (tip.id().equals(id) && tip.action() != null) {
                tip.action().run();
                return;
            }
        }
    }
}
