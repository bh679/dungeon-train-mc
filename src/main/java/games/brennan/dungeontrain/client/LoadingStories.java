package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.loadingnews.ChangelogStats;
import games.brennan.dungeontrain.client.loadingnews.LoadingChangelog;
import games.brennan.dungeontrain.client.loadingnews.LoadingTextSpeed;
import games.brennan.dungeontrain.client.loadingnews.StoryReads;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The rotating story line shown on both loading screens — one of fourteen short
 * verses (a fellow passenger's uncertain, musing take on the train, in the
 * voice established by {@code Faulthurst} — see
 * {@code narratives/random_books/musings_of_faulthurst.json}), picked once
 * per login from those this computer has shown the fewest times ({@link StoryReads}). Lines advance one at a time, each held on screen for a duration
 * proportional to its length — driven by the shared
 * {@link LoadingSequenceProgress} clock, not by load progress, so the story
 * keeps reading at a steady pace regardless of how fast the world loads, and
 * continues uninterrupted across the handoff between the two screens.
 *
 * <p>With the Loading Changelog setting on, {@link LoadingChangelog} takes this line over and the
 * story only resumes, from its first line, once the changelog has had its turn.</p>
 */
public final class LoadingStories {

    /** A story: how many lines it has, and the day it was added. Its number is its place in the list, from 1. */
    private record Story(int lines, LocalDate added) {}

    private static Story story(int lines, String added) {
        return new Story(lines, LocalDate.parse(added));
    }

    private static final List<Story> STORIES = List.of(
        story(11, "2026-07-12"), story(12, "2026-07-12"), story(16, "2026-07-12"),
        story(35, "2026-07-12"), story(30, "2026-07-12"), story(25, "2026-07-12"),
        story(29, "2026-07-12"), story(26, "2026-07-12"), story(47, "2026-07-12"),
        story(31, "2026-10-04"), story(21, "2026-10-04"), story(26, "2026-10-25"),
        story(29, "2026-12-22"), story(31, "2026-12-23"));

    /** A story newer than this is not counted as read for a regular player: they may not have seen it. */
    private static final int NEW_STORY_DAYS = 14;

    /** The story about the changelog, whose two number lines are filled from {@link ChangelogStats}. */
    private static final int CHANGELOG_STORY = 14;
    private static final String CHANGES_LINE = lineKey(CHANGELOG_STORY, 20);
    private static final String PER_DAY_LINE = lineKey(CHANGELOG_STORY, 21);

    private static final long MIN_LINE_MS = 1200;
    private static final long MAX_LINE_MS = 6000;
    private static final long BASE_LINE_MS = 650;
    private static final long PER_CHAR_MS = 55;

    private static List<String> pickedKeys;
    private static long[] cumulativeMs;
    private static long totalMs;

    private LoadingStories() {}

    private static List<String> storyKeys(int story, int lineCount) {
        return IntStream.rangeClosed(1, lineCount)
            .mapToObj(line -> lineKey(story, line))
            .collect(Collectors.toUnmodifiableList());
    }

    private static String lineKey(int story, int line) {
        return "gui.dungeontrain.loading.story." + story + ".line." + line;
    }

    private static Component lineText(String key) {
        Optional<ChangelogStats> stats = ChangelogStats.get();
        if (stats.isPresent() && key.equals(CHANGES_LINE)) {
            String language = Minecraft.getInstance().getLanguageManager().getSelected();
            return Component.translatable(key, stats.get().changesText(language), stats.get().months());
        }
        if (stats.isPresent() && key.equals(PER_DAY_LINE)) {
            return Component.translatable(key, stats.get().perDay());
        }
        return Component.translatable(key);
    }

    /** The stories that can come up: never the changelog one when this jar has no numbers for it. */
    private static List<Integer> choices() {
        boolean hasStats = ChangelogStats.get().isPresent();
        return IntStream.rangeClosed(1, STORIES.size())
            .filter(story -> hasStats || story != CHANGELOG_STORY)
            .boxed().toList();
    }

    /** The stories that were already {@link #NEW_STORY_DAYS} days old on {@code today}. */
    static List<Integer> olderStories(LocalDate today) {
        LocalDate newest = today.minusDays(NEW_STORY_DAYS);
        return IntStream.rangeClosed(1, STORIES.size())
            .filter(story -> !STORIES.get(story - 1).added().isAfter(newest))
            .boxed().toList();
    }

    /** For a regular player: count every story but the newest ones as read. Does nothing the second time. */
    public static void creditOlderStories(StoryReads reads) {
        reads.credit(olderStories(LocalDate.now(ZoneOffset.UTC)), choices());
    }

    /**
     * A random story among those shown the fewest times on this computer, counted as shown from
     * here.
     */
    private static List<String> pickStory() {
        List<Integer> choices = choices();
        StoryReads reads = LoadingChangelog.storyReads();
        List<Integer> least = reads.state().leastShown(choices);
        int story = least.get(ThreadLocalRandom.current().nextInt(least.size()));
        reads.markShown(story, choices);
        return storyKeys(story, STORIES.get(story - 1).lines());
    }

    /** The line to show right now: the changelog's when it has the line, else this login's story, looping. */
    public static Component currentLine() {
        Optional<LoadingChangelog.Shown> changelog = LoadingChangelog.current();
        if (changelog.isPresent()) return changelog.get().line();
        ensurePicked();
        long elapsedMs = storyElapsedMs();
        long t = totalMs <= 0 ? 0 : elapsedMs % totalMs;
        return lineText(pickedKeys.get(indexForTime(t)));
    }

    /** The small counter above a changelog line ("New since v… · 3 of 14"); empty for a story line. */
    public static Optional<Component> currentHeader() {
        return LoadingChangelog.current().map(LoadingChangelog.Shown::header);
    }

    /**
     * True once every line of the picked story has had its full time on screen (does not reset when
     * it loops). With the changelog showing, once the change on screen has had its time instead.
     */
    public static boolean isFinished() {
        if (LoadingChangelog.activeThisLogin()) return LoadingChangelog.holdFinished();
        ensurePicked();
        return storyElapsedMs() >= totalMs;
    }

    private static long storyElapsedMs() {
        long elapsedMs = LoadingSequenceProgress.animNanos() / 1_000_000L;
        return Math.max(0L, elapsedMs - LoadingChangelog.storyOffsetMs());
    }

    private static void ensurePicked() {
        if (pickedKeys != null) return;
        pickedKeys = pickStory();
        cumulativeMs = new long[pickedKeys.size()];
        long running = 0;
        for (int i = 0; i < pickedKeys.size(); i++) {
            running += LoadingTextSpeed.scale(lineMs(lineText(pickedKeys.get(i)).getString()));
            cumulativeMs[i] = running;
        }
        totalMs = running;
    }

    /** How long a line of story stays up at the normal speed: longer for a longer line, within a floor and a ceiling. */
    public static long lineMs(String text) {
        return Math.max(MIN_LINE_MS, Math.min(MAX_LINE_MS, BASE_LINE_MS + PER_CHAR_MS * text.length()));
    }

    /** The shortest a line stays up at the normal speed. */
    public static long minLineMs() {
        return MIN_LINE_MS;
    }

    private static int indexForTime(long t) {
        for (int i = 0; i < cumulativeMs.length; i++) {
            if (t < cumulativeMs[i]) return i;
        }
        return cumulativeMs.length - 1;
    }

    /** Called on logout so the next login picks a new story and restarts from its first line. */
    public static void reset() {
        pickedKeys = null;
        cumulativeMs = null;
        totalMs = 0;
        LoadingChangelog.reset();
    }
}
