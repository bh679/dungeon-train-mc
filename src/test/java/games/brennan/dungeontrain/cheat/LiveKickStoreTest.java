package games.brennan.dungeontrain.cheat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The saved kick counts. */
class LiveKickStoreTest {

    private static final UUID ANN = new UUID(1, 1);
    private static final UUID BOB = new UUID(2, 2);

    @TempDir
    Path folder;

    @Test
    @DisplayName("A count is saved at once and read back, per player")
    void savedAndReloaded() {
        LiveKickStore store = LiveKickStore.load(folder);
        assertEquals(1, store.add(ANN, "Ann"));
        assertEquals(2, store.add(ANN, "Ann"));
        LiveKickStore again = LiveKickStore.load(folder);
        assertEquals(2, again.kicks(ANN));
        assertEquals(0, again.kicks(BOB));
        assertFalse(Files.exists(folder.resolve(LiveKickStore.FILE_NAME + ".tmp")));
    }

    @Test
    @DisplayName("Clearing one player is saved and leaves the others")
    void cleared() {
        LiveKickStore store = LiveKickStore.load(folder);
        store.add(ANN, "Ann");
        store.add(BOB, "Bob");
        assertTrue(store.clear(ANN));
        assertFalse(store.clear(ANN));
        LiveKickStore again = LiveKickStore.load(folder);
        assertEquals(0, again.kicks(ANN));
        assertEquals(1, again.kicks(BOB));
    }

    @Test
    @DisplayName("A player is found by name in any case, or by id")
    void found() {
        LiveKickStore store = LiveKickStore.load(folder);
        store.add(ANN, "Ann");
        assertEquals(ANN, store.find("aNN").orElseThrow());
        assertEquals(ANN, store.find(ANN.toString()).orElseThrow());
        assertTrue(store.find("Bob").isEmpty());
    }

    @Test
    @DisplayName("A broken file is set aside, and counting goes on")
    void brokenFile() throws IOException {
        for (String broken : new String[] {"{\"half", "[]", "{\"not-an-id\":{\"name\":\"A\",\"kicks\":1}}", "{\"" + ANN + "\":{}}"}) {
            Files.writeString(folder.resolve(LiveKickStore.FILE_NAME), broken);
            LiveKickStore store = LiveKickStore.load(folder);
            assertEquals(0, store.kicks(ANN), broken);
            assertEquals(broken, Files.readString(folder.resolve(LiveKickStore.FILE_NAME + LiveKickStore.UNREADABLE_SUFFIX)));
            assertEquals(1, store.add(ANN, "Ann"));
            assertEquals(1, LiveKickStore.load(folder).kicks(ANN));
        }
    }
}
