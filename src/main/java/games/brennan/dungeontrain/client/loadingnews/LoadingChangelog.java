package games.brennan.dungeontrain.client.loadingnews;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.LoadingSequenceProgress;
import games.brennan.dungeontrain.client.version.compare.FullSemver;
import games.brennan.dungeontrain.client.version.compare.InstalledVersion;
import games.brennan.dungeontrain.client.version.compare.LedgerEntry;
import games.brennan.dungeontrain.client.version.compare.VersionCompareState;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;

/**
 * The changelog in place of the loading screen's story line (General tab, Loading Changelog).
 * Decided once per login on the first frame that asks, from the ledger the title screen already
 * downloads ({@link VersionCompareState#ledger()}) and the versions this computer has run
 * ({@link PlayedVersions}). With no ledger yet, or nothing to show, that login keeps the stories.
 *
 * <p>Read through {@link games.brennan.dungeontrain.client.LoadingStories}, the one source of the
 * line on every loading screen. Render thread only.</p>
 */
public final class LoadingChangelog {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The counter and the change on screen right now. */
    public record Shown(Component header, Component line, boolean paused) {}

    private static PlayedVersions played;
    private static boolean launchRecorded;

    private static boolean decided;
    private static ChangelogPick pick;
    private static List<LedgerEntry> shown = List.of();
    /** Every page of {@link #shown}, in order, and which of {@link #shown} each belongs to. */
    private static List<String> pages = List.of();
    private static int[] entryOfPage = new int[0];
    private static ChangelogTimeline timeline;
    private static ChangelogPlayer player;
    private static long holdUntilMs = -1L;
    /** What {@link #current} last built, and the page it is for: asked several times a frame. */
    private static Shown lastShown;
    private static int lastPage = -1;

    private LoadingChangelog() {}

    /** Records the running version once per launch, whatever the setting, so turning it on later has a range. */
    public static void recordLaunch() {
        if (launchRecorded) return;
        launchRecorded = true;
        Optional<FullSemver> installed = InstalledVersion.get();
        if (installed.isEmpty()) return;
        PlayedVersions.State state = played().launch(installed.get());
        LOGGER.info("[DungeonTrain] Loading changelog: running {}, previously {}, {} shown",
                installed.get(), state.previous().map(FullSemver::toString).orElse("none"), state.seen());
    }

    /** True when this login's loading screens show the changelog (it may since have finished, in ON). */
    public static boolean activeThisLogin() {
        ensureDecided();
        return timeline != null;
    }

    /** The changelog line on screen now, or empty when the stories have it. */
    public static Optional<Shown> current() {
        ensureDecided();
        if (timeline == null) return Optional.empty();
        long t = nowMs();
        if (!pick.loop()) {
            played().markSeen(pick.start() + entriesDone(player.pagesDone(t)));
        }
        int page = player.page(t);
        if (page < 0) return Optional.empty();
        if (lastShown == null || lastPage != page || lastShown.paused() != player.paused()) {
            lastShown = build(page, player.paused());
            lastPage = page;
        }
        return Optional.of(lastShown);
    }

    private static Shown build(int page, boolean paused) {
        int i = entryOfPage[page];
        int number = pick.start() + i + 1;
        int total = pick.entries().size();
        LedgerEntry entry = shown.get(i);
        Component header = pick.since()
                .map(v -> Component.translatable("gui.dungeontrain.loading.changelog.since", v.toString(), number, total))
                .orElseGet(() -> Component.translatable("gui.dungeontrain.loading.changelog.release",
                        entry.releasedIn().toString(), number, total));
        return new Shown(header, Component.literal(pages.get(page)), paused);
    }

    /** Changes whose every page has had its time, from how many pages have. */
    static int entriesDone(int pagesDone, int[] entryOfPage, int entries) {
        if (pagesDone <= 0) return 0;
        if (pagesDone >= entryOfPage.length) return entries;
        return entryOfPage[pagesDone];
    }

    private static int entriesDone(int pagesDone) {
        return entriesDone(pagesDone, entryOfPage, shown.size());
    }

    /** How far the stories' clock starts behind the loading clock: the changelog's own time once ON has finished. */
    public static long storyOffsetMs() {
        ensureDecided();
        return timeline == null ? 0L : player.endedAt();
    }

    /** The arrows: pause and step one page ({@code direction} -1 back, +1 forward). */
    public static void step(int direction) {
        ensureDecided();
        if (player == null) return;
        long t = nowMs();
        if (direction < 0) player.prev(t); else player.next(t);
        holdUntilMs = -1L;
    }

    /** The play button: carry on auto-advancing from the page on screen. */
    public static void resume() {
        ensureDecided();
        if (player == null) return;
        player.resume(nowMs());
        holdUntilMs = -1L;
    }

    public static boolean paused() {
        return player != null && player.paused();
    }

    /**
     * Whether the loading screen may let go, once the world is ready: when the change on screen
     * at that moment has had its time. Never the whole changelog, which can run for minutes.
     */
    public static boolean holdFinished() {
        ensureDecided();
        if (timeline == null) return true;
        if (player.paused()) return false; // reading at their own pace: Space gets them in
        long t = nowMs();
        if (holdUntilMs < 0) holdUntilMs = player.endOfPage(t);
        return t >= holdUntilMs;
    }

    /** Called on logout so the next login decides again. */
    public static void reset() {
        decided = false;
        pick = null;
        shown = List.of();
        pages = List.of();
        entryOfPage = new int[0];
        timeline = null;
        player = null;
        holdUntilMs = -1L;
        lastShown = null;
        lastPage = -1;
    }

    private static void ensureDecided() {
        if (decided) return;
        decided = true;
        recordLaunch();
        Optional<FullSemver> installed = InstalledVersion.get();
        if (installed.isEmpty()) return;
        Optional<ChangelogPick> chosen = ChangelogPick.pick(ClientDisplayConfig.getLoadingChangelogMode(),
                VersionCompareState.ledger().orElse(null), played().state(), installed.get());
        if (chosen.isEmpty()) return;
        pick = chosen.get();
        shown = pick.shown();
        List<String> allPages = new java.util.ArrayList<>();
        List<Integer> owners = new java.util.ArrayList<>();
        for (int i = 0; i < shown.size(); i++) {
            for (String text : ChangelogPick.pages(shown.get(i))) {
                allPages.add(text);
                owners.add(i);
            }
        }
        pages = List.copyOf(allPages);
        entryOfPage = owners.stream().mapToInt(Integer::intValue).toArray();
        long[] durations = pages.stream().mapToLong(ChangelogTimeline::lineMs).toArray();
        timeline = new ChangelogTimeline(durations, pick.loop());
        player = new ChangelogPlayer(timeline, pick.loop());
        LOGGER.info("[DungeonTrain] Loading changelog: showing {} of {} changes{}", shown.size(),
                pick.entries().size(), pick.loop() ? ", looping" : "");
    }

    private static long nowMs() {
        return LoadingSequenceProgress.animNanos() / 1_000_000L;
    }

    private static PlayedVersions played() {
        if (played == null) {
            played = new PlayedVersions(PlayerDataPaths.root().resolve(PlayedVersions.FILE_NAME), Util.ioPool());
        }
        return played;
    }
}
