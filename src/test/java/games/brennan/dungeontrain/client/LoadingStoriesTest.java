package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.loadingnews.StoryReads;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoadingStoriesTest {

    private static List<Integer> upTo(int last) {
        return IntStream.rangeClosed(1, last).boxed().toList();
    }

    @Test
    @DisplayName("Stories from the last two weeks are left out, then join on their fourteenth day")
    void olderStories_twoWeeks() {
        assertEquals(upTo(12), LoadingStories.olderStories(LocalDate.parse("2026-12-24")));
        assertEquals(upTo(12), LoadingStories.olderStories(LocalDate.parse("2027-01-04")));
        assertEquals(upTo(13), LoadingStories.olderStories(LocalDate.parse("2027-01-05")));
        assertEquals(upTo(14), LoadingStories.olderStories(LocalDate.parse("2027-01-06")));
    }

    @Test
    @DisplayName("A regular player's older stories count as read, once, and are saved")
    void creditOlderStories_countsAndSaves(@TempDir Path dir) {
        Path file = dir.resolve(StoryReads.FILE_NAME);
        StoryReads reads = new StoryReads(file, Runnable::run);
        reads.markShown(1, upTo(14));

        LoadingStories.creditOlderStories(reads);
        // Stories 1 to 12 are past their two weeks on any day this can run; 13 and 14 depend on the date.
        for (int story : upTo(12)) assertEquals(2, reads.state().count(story), "story " + story);
        assertTrue(reads.state().credited());

        StoryReads.State credited = reads.state();
        LoadingStories.creditOlderStories(reads);
        assertEquals(credited, reads.state());
        assertEquals(credited, new StoryReads(file, Runnable::run).state());
    }
}
