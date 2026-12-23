package games.brennan.dungeontrain.client;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A seen-once marker (the first-ever death cinematic, the first death story): unseen until it plays out, then seen for good. */
class SeenOnceMarkerTest {

    @Test
    void firstUntilMarked(@TempDir Path dir) {
        Path file = dir.resolve("sub").resolve(SeenOnceMarker.DEATH_CUTSCENE_FILE);
        SeenOnceMarker seen = new SeenOnceMarker(file);
        assertTrue(seen.isFirstEver());
        seen.markSeen();
        assertFalse(seen.isFirstEver());
        assertFalse(new SeenOnceMarker(file).isFirstEver());
    }

    @Test
    void damagedFileStillCountsAsSeen(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(SeenOnceMarker.DEATH_CUTSCENE_FILE);
        Files.writeString(file, "not json {");
        assertFalse(new SeenOnceMarker(file).isFirstEver());
    }

    @Test
    void failedWriteStillRemembersForTheSession(@TempDir Path dir) throws Exception {
        Path blocker = dir.resolve("blocker");
        Files.writeString(blocker, "a file where a directory should be");
        SeenOnceMarker seen = new SeenOnceMarker(blocker.resolve(SeenOnceMarker.DEATH_CUTSCENE_FILE));
        seen.markSeen();
        assertFalse(seen.isFirstEver());
    }

    @Test
    void cutsceneAndStoryAreSeparateFiles(@TempDir Path dir) {
        SeenOnceMarker cutscene = new SeenOnceMarker(dir.resolve(SeenOnceMarker.DEATH_CUTSCENE_FILE));
        SeenOnceMarker story = new SeenOnceMarker(dir.resolve(SeenOnceMarker.DEATH_PERKS_STORY_FILE));
        cutscene.markSeen();
        assertTrue(story.isFirstEver(), "watching the cinematic doesn't count as having read the story");
    }

    @Test
    void rehearsalStartsUnseenAndWritesNothing(@TempDir Path dir) {
        Path file = dir.resolve(SeenOnceMarker.DEATH_PERKS_STORY_FILE);
        SeenOnceMarker seen = new SeenOnceMarker(file);
        SeenOnceMarker unseen = new SeenOnceMarker(dir.resolve(SeenOnceMarker.PERKS_WORLD_FILE));
        seen.markSeen();
        try {
            SeenOnceMarker.setRehearsing(true);
            assertTrue(seen.isFirstEver());
            seen.markSeen();
            unseen.markSeen();
            assertFalse(seen.isFirstEver());
            SeenOnceMarker.setRehearsing(true);
            assertTrue(seen.isFirstEver(), "the next rehearsal starts over");
        } finally {
            SeenOnceMarker.setRehearsing(false);
        }
        assertFalse(seen.isFirstEver(), "really seen before");
        assertTrue(unseen.isFirstEver(), "only seen in a rehearsal");
        assertFalse(Files.exists(dir.resolve(SeenOnceMarker.PERKS_WORLD_FILE)));
    }

    @Test
    void neverSeenIsRememberedForASecond(@TempDir Path dir) throws Exception {
        AtomicLong clock = new AtomicLong(-5L); // nanoTime may be negative
        Path file = dir.resolve(SeenOnceMarker.FIRST_APPLE_EATEN_FILE);
        SeenOnceMarker seen = new SeenOnceMarker(file, clock::get);
        assertTrue(seen.isFirstEver());
        Files.writeString(file, "{}"); // put there by something else, such as a restored backup
        assertTrue(seen.isFirstEver(), "not looked for again yet");
        clock.addAndGet(SeenOnceMarker.RECHECK_NANOS);
        assertFalse(seen.isFirstEver());
    }

    @Test
    void markingEndsARememberedNeverSeenAtOnce(@TempDir Path dir) {
        SeenOnceMarker seen = new SeenOnceMarker(dir.resolve(SeenOnceMarker.FIRST_APPLE_EATEN_FILE), () -> 0L);
        assertTrue(seen.isFirstEver());
        seen.markSeen();
        assertFalse(seen.isFirstEver());
    }
}
