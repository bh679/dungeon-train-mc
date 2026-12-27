package games.brennan.dungeontrain.nap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NapWakeOrigins}: a late "that nap had moved" answer still finds the run it woke into. */
final class NapWakeOriginsTest {

    private final UUID owner = UUID.randomUUID();

    @Test
    @DisplayName("a wake marked moved is found for its player and world only, across restarts, until settled")
    void movedWakeFindsItsRun(@TempDir Path root) {
        UUID nap = UUID.randomUUID();
        NapWakeOrigins origins = new NapWakeOrigins(root);
        origins.noteWoke(nap, owner, "World A");
        origins.noteWoke(UUID.randomUUID(), owner, "World B");
        assertTrue(origins.movedIn(owner, "World A").isEmpty(), "woke is not moved");

        origins.markMoved(nap);
        NapWakeOrigins later = new NapWakeOrigins(root);
        assertEquals(List.of(nap), later.movedIn(owner, "World A"));
        assertTrue(later.movedIn(owner, "World B").isEmpty());
        assertTrue(later.movedIn(UUID.randomUUID(), "World A").isEmpty());

        later.settle(nap);
        assertTrue(new NapWakeOrigins(root).movedIn(owner, "World A").isEmpty());
    }

    @Test
    @DisplayName("an answer about a nap that was never noted here changes nothing")
    void unknownNapIsIgnored(@TempDir Path root) {
        NapWakeOrigins origins = new NapWakeOrigins(root);
        origins.markMoved(UUID.randomUUID());
        assertTrue(origins.movedIn(owner, "World A").isEmpty());
    }

    @Test
    @DisplayName("an answer is news once, so the server only looks when there is something to find")
    void newsIsTakenOnce(@TempDir Path root) {
        NapWakeOrigins.takeNews();
        assertFalse(NapWakeOrigins.takeNews());
        new NapWakeOrigins(root).markMoved(UUID.randomUUID());
        assertTrue(NapWakeOrigins.takeNews());
        assertFalse(NapWakeOrigins.takeNews());
    }

    @Test
    @DisplayName("only the newest wakes are kept, and a damaged file starts empty")
    void boundedAndForgiving(@TempDir Path root) throws Exception {
        NapWakeOrigins origins = new NapWakeOrigins(root);
        for (int i = 0; i < NapWakeOrigins.KEEP + 10; i++) origins.noteWoke(UUID.randomUUID(), owner, "World " + i);
        UUID last = UUID.randomUUID();
        origins.noteWoke(last, owner, "Last");
        origins.markMoved(last);
        assertEquals(List.of(last), origins.movedIn(owner, "Last"));
        Path file = root.resolve(NapStore.DIR).resolve(NapWakeOrigins.FILE_NAME);
        assertTrue(Files.readString(file).split("\"owner\"").length - 1 <= NapWakeOrigins.KEEP);

        Files.writeString(file, "{ not json");
        assertTrue(origins.movedIn(owner, "Last").isEmpty());
        origins.noteWoke(last, owner, "Last");
        origins.markMoved(last);
        assertEquals(List.of(last), origins.movedIn(owner, "Last"));
    }
}
