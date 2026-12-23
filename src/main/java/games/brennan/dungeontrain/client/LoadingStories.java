package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.loadingnews.ChangelogStats;
import games.brennan.dungeontrain.client.loadingnews.LoadingChangelog;
import games.brennan.dungeontrain.client.loadingnews.StoryReads;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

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

    private static final int[] STORY_LINE_COUNTS = { 11, 12, 16, 35, 30, 25, 29, 26, 47, 31, 21, 26, 29, 31 };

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

    /**
     * A random story among those shown the fewest times on this computer, counted as shown from
     * here; never the changelog one when this jar has no numbers for it.
     */
    private static List<String> pickStory() {
        boolean hasStats = ChangelogStats.get().isPresent();
        List<Integer> choices = IntStream.rangeClosed(1, STORY_LINE_COUNTS.length)
            .filter(story -> hasStats || story != CHANGELOG_STORY)
            .boxed().toList();
        StoryReads reads = LoadingChangelog.storyReads();
        List<Integer> least = reads.state().leastShown(choices);
        int story = least.get(ThreadLocalRandom.current().nextInt(least.size()));
        reads.markShown(story, choices);
        return storyKeys(story, STORY_LINE_COUNTS[story - 1]);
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
            running += lineMs(lineText(pickedKeys.get(i)).getString());
            cumulativeMs[i] = running;
        }
        totalMs = running;
    }

    /** How long a line of story stays up: longer for a longer line, within a floor and a ceiling. */
    public static long lineMs(String text) {
        return Math.max(MIN_LINE_MS, Math.min(MAX_LINE_MS, BASE_LINE_MS + PER_CHAR_MS * text.length()));
    }

    /** The shortest a line stays up. */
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
