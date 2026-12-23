package games.brennan.dungeontrain.client.loadingnews;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StoryReadsTest {

    @TempDir
    Path dir;

    private static final List<Integer> STORIES = IntStream.rangeClosed(1, 14).boxed().toList();

    private StoryReads open() {
        return new StoryReads(dir.resolve(StoryReads.FILE_NAME), Runnable::run);
    }

    private static void showLeastShown(StoryReads reads, int times) {
        for (int i = 0; i < times; i++) {
            List<Integer> least = reads.state().leastShown(STORIES);
            reads.markShown(least.get(i % least.size()), STORIES);
        }
    }

    @Test
    @DisplayName("Fourteen stories, least-shown first, are all read twice after 28 loads and not before")
    void allTwice_after28() {
        StoryReads reads = open();
        showLeastShown(reads, 27);
        assertFalse(reads.state().allTwice());
        assertEquals(1, reads.state().leastShown(STORIES).size());
        showLeastShown(reads, 1);
        assertTrue(reads.state().allTwice());
    }

    @Test
    @DisplayName("Counts survive a restart")
    void counts_surviveRestart() {
        showLeastShown(open(), 27);
        StoryReads again = open();
        assertEquals(27, again.state().shown().values().stream().mapToInt(Integer::intValue).sum());
        showLeastShown(again, 1);
        assertTrue(open().state().allTwice());
    }

    @Test
    @DisplayName("A story added later doesn't take it back, but does come up first")
    void newStory_staysUnlocked() {
        StoryReads reads = open();
        showLeastShown(reads, 28);
        List<Integer> more = IntStream.rangeClosed(1, 15).boxed().toList();
        assertEquals(List.of(15), reads.state().leastShown(more));
        reads.markShown(15, more);
        assertTrue(reads.state().allTwice());
    }

    @Test
    @DisplayName("A story that can't come up isn't needed")
    void missingStory_notNeeded() {
        List<Integer> two = List.of(1, 2);
        StoryReads.State s = StoryReads.State.EMPTY
                .withShown(1, two).withShown(1, two).withShown(2, two);
        assertFalse(s.allTwice());
        assertTrue(s.withShown(2, two).allTwice());
    }

    @Test
    @DisplayName("A broken file reads as nothing shown")
    void brokenFile_isEmpty() throws IOException {
        for (String text : List.of("{ not json", "[]", "{\"shown\":{\"x\":1}}", "{\"shown\":3}")) {
            Files.writeString(dir.resolve(StoryReads.FILE_NAME), text);
            assertEquals(StoryReads.State.EMPTY, open().state(), text);
        }
    }
}
