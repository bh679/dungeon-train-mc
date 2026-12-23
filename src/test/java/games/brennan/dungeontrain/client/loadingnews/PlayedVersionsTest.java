package games.brennan.dungeontrain.client.loadingnews;

import games.brennan.dungeontrain.client.version.compare.FullSemver;
import java.util.ArrayDeque;
import java.util.Deque;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlayedVersionsTest {

    @TempDir
    Path dir;

    private static final FullSemver A = new FullSemver(0, 10, 0);
    private static final FullSemver B = new FullSemver(0, 20, 0);

    @Test
    @DisplayName("First launch has no previous version; a new version moves current to previous and resets seen")
    void launch_movesCurrentToPrevious() {
        Path file = dir.resolve(PlayedVersions.FILE_NAME);
        PlayedVersions first = new PlayedVersions(file);
        assertEquals(Optional.empty(), first.launch(A).previous());
        first.markSeen(4);

        PlayedVersions again = new PlayedVersions(file);
        assertEquals(4, again.launch(A).seen()); // same version: nothing changes
        PlayedVersions.State next = new PlayedVersions(file).launch(B);
        assertEquals(Optional.of(B), next.current());
        assertEquals(Optional.of(A), next.previous());
        assertEquals(0, next.seen());
    }

    @Test
    @DisplayName("Seen only moves forward and survives a restart")
    void markSeen_forwardOnly() {
        Path file = dir.resolve(PlayedVersions.FILE_NAME);
        PlayedVersions p = new PlayedVersions(file);
        p.launch(A);
        p.markSeen(3);
        p.markSeen(1);
        assertEquals(3, new PlayedVersions(file).state().seen());
    }

    @Test
    @DisplayName("A broken file reads as a first run")
    void brokenFile_isFirstRun() throws IOException {
        Path file = dir.resolve(PlayedVersions.FILE_NAME);
        Files.writeString(file, "{ not json");
        assertEquals(Optional.empty(), new PlayedVersions(file).state().current());
    }

    @Test
    @DisplayName("A queued save is remembered at once, and saves run out of order still end on the newest")
    void queuedSaves_endOnTheNewest() {
        Path file = dir.resolve(PlayedVersions.FILE_NAME);
        Deque<Runnable> queue = new ArrayDeque<>();
        PlayedVersions p = new PlayedVersions(file, queue::add);
        p.launch(A);
        p.markSeen(1);
        p.markSeen(2);
        assertEquals(2, p.state().seen());
        assertEquals(0, new PlayedVersions(file).state().seen()); // only the launch is on disk so far
        while (!queue.isEmpty()) queue.removeLast().run();
        assertEquals(2, new PlayedVersions(file).state().seen());
    }
}
