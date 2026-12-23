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

    @Test
    @DisplayName("Credit: only the two new stories are left, and showing each twice finishes them")
    void credit_leavesNewStories() {
        StoryReads reads = open();
        reads.credit(STORIES.subList(0, 12), STORIES);
        assertFalse(reads.state().allTwice());
        assertEquals(List.of(13, 14), reads.state().leastShown(STORIES));
        showLeastShown(reads, 3);
        assertFalse(reads.state().allTwice());
        showLeastShown(reads, 1);
        assertTrue(reads.state().allTwice());
    }

    @Test
    @DisplayName("Credit: raises counts, never lowers one")
    void credit_neverLowers() {
        List<Integer> three = List.of(1, 2, 3);
        StoryReads.State s = StoryReads.State.EMPTY;
        for (int story : new int[] {1, 1, 1, 2, 3}) s = s.withShown(story, STORIES);
        StoryReads.State credited = s.withCredit(List.of(1, 2), three);
        assertEquals(3, credited.count(1));
        assertEquals(2, credited.count(2));
        assertEquals(1, credited.count(3));
        assertFalse(credited.allTwice());
    }

    @Test
    @DisplayName("Credit: happens once, also after a restart, so a story added later stays unread")
    void credit_once() {
        open().credit(STORIES.subList(0, 12), STORIES);
        StoryReads again = open();
        assertTrue(again.state().credited());
        again.credit(STORIES, STORIES);
        assertEquals(0, again.state().count(13));
        assertFalse(again.state().allTwice());
    }

    @Test
    @DisplayName("Credit: with every story old enough, the changelog is on at once")
    void credit_all() {
        StoryReads reads = open();
        reads.credit(STORIES, STORIES);
        assertTrue(open().state().allTwice());
    }

    @Test
    @DisplayName("A file from before the credit keeps its counts and can still be credited")
    void olderFile_loads() throws IOException {
        Files.writeString(dir.resolve(StoryReads.FILE_NAME), "{\"shown\":{\"1\":3},\"allTwice\":true}");
        StoryReads.State s = open().state();
        assertEquals(3, s.count(1));
        assertTrue(s.allTwice());
        assertFalse(s.credited());
    }
}
