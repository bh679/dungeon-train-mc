package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.data.InstallKey;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static games.brennan.dungeontrain.nap.NapTestFiles.napAt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link NapWake#useUp}: a woken nap is only used up once the player is saved into the new world. A crash
 * after the wake but before that first save (a player lost a whole kit to one, 2026-12-03) must leave the
 * nap pending, so the next start wakes it again, and a nap still never wakes twice.
 */
final class NapWakeUseUpTest {

    private static final String SLOT = NapSlot.key(false, Difficulty.HARD);
    private static final String NEW_WORLD = "World 1796281368024";

    @TempDir Path root;
    private NapStore store;
    private final UUID player = UUID.randomUUID();
    private NapSnapshot nap;

    @BeforeEach
    void setUp() throws IOException {
        Path keyDir = Files.createDirectories(root.resolve("dungeontrain"));
        InstallKey.useDirectoryForTests(keyDir);
        store = new NapStore(keyDir);
        store.save(player, SLOT, napAt("World 1796281000000", 1_000L));
        nap = store.bind(player, SLOT, store.load(player, SLOT).orElseThrow(), NEW_WORLD);
    }

    @AfterEach
    void tearDown() {
        InstallKey.resetForTests();
    }

    private boolean stillWaiting() {
        return store.hasFile(player, SLOT) && store.load(player, SLOT).isPresent();
    }

    @Test
    @DisplayName("A failed save keeps the nap pending, file and all")
    void failedSaveKeepsTheNap() {
        assertFalse(NapWake.useUp(store, player, SLOT, nap, () -> false));
        assertTrue(stillWaiting());
        assertEquals(1, store.pending(player).size());
    }

    @Test
    @DisplayName("A save that throws keeps the nap pending")
    void throwingSaveKeepsTheNap() {
        assertFalse(NapWake.useUp(store, player, SLOT, nap, () -> {
            throw new IllegalStateException("disk gone");
        }));
        assertTrue(stillWaiting());
    }

    @Test
    @DisplayName("The kept nap still wakes in its own world only while the player isn't saved there")
    void keptNapWakesAgainUntilSaved() {
        NapWake.useUp(store, player, SLOT, nap, () -> false);
        NapSnapshot kept = store.load(player, SLOT).orElseThrow();
        assertEquals(NapBinding.Decision.WAKE, NapBinding.decide(kept, NEW_WORLD, true, false));
        assertEquals(NapBinding.Decision.CONSUME, NapBinding.decide(kept, NEW_WORLD, true, true));
    }

    @Test
    @DisplayName("The player is saved before the nap is used up")
    void saveComesBeforeConsume() {
        List<String> order = new ArrayList<>();
        assertTrue(NapWake.useUp(store, player, SLOT, nap, () -> {
            order.add(stillWaiting() ? "save:nap-still-pending" : "save:nap-already-gone");
            return true;
        }));
        order.add(stillWaiting() ? "after:pending" : "after:used-up");
        assertEquals(List.of("save:nap-still-pending", "after:used-up"), order);
        assertFalse(store.hasFile(player, SLOT));
    }

    @Test
    @DisplayName("Once used up, a copy of the file is refused: never wakes twice")
    void usedUpNapNeverWakesAgain() throws IOException {
        Path copy = root.resolve("copy.dat");
        Files.copy(store.fileFor(player, SLOT), copy);
        assertTrue(NapWake.useUp(store, player, SLOT, nap, () -> true));
        Files.copy(copy, store.fileFor(player, SLOT));
        assertTrue(store.load(player, SLOT).isEmpty());
    }

    @Test
    @DisplayName("A failed try then a good one uses the nap up once")
    void retryAfterFailureUsesItUp() {
        assertFalse(NapWake.useUp(store, player, SLOT, nap, () -> false));
        assertTrue(NapWake.useUp(store, player, SLOT, nap, () -> true));
        assertFalse(store.hasFile(player, SLOT));
        assertTrue(store.pending(player).isEmpty());
    }

    @Test
    @DisplayName("A wake is reported once the nap is used up, never for a failed save")
    void reportsTheWakeOnce() {
        List<UUID> reported = new ArrayList<>();
        NapWake.Reporter reporter = (owner, slot, n) -> {
            assertEquals(player, owner);
            assertEquals(SLOT, slot);
            assertFalse(store.hasFile(player, SLOT), "used up first");
            reported.add(n.napId());
        };
        assertFalse(NapWake.useUp(store, player, SLOT, nap, () -> false, reporter));
        assertTrue(reported.isEmpty());
        assertTrue(NapWake.useUp(store, player, SLOT, nap, () -> true, reporter));
        assertEquals(List.of(nap.napId()), reported);
    }

    @Test
    @DisplayName("A reopened world that already holds the player uses the nap up and reports it")
    void reopenedWorldReports() {
        List<UUID> reported = new ArrayList<>();
        NapWake.useUpSaved(store, player, store.pending(player).get(0), NEW_WORLD, (o, s, n) -> reported.add(n.napId()));
        assertEquals(List.of(nap.napId()), reported);
        assertFalse(store.hasFile(player, SLOT));
    }

    @Test
    @DisplayName("A reporter that throws never gets in the way of waking")
    void reporterFailureIsHarmless() {
        assertTrue(NapWake.useUp(store, player, SLOT, nap, () -> true, (o, s, n) -> {
            throw new IllegalStateException("no disk");
        }));
        assertFalse(store.hasFile(player, SLOT));
    }

    @Test
    @DisplayName("Only a freshly written player file counts as saved")
    void writtenMeansFresh() {
        FileTime t1 = FileTime.fromMillis(1_000L);
        FileTime t2 = FileTime.fromMillis(2_000L);
        assertTrue(NapWakeSave.written(null, t1), "first save in a fresh world");
        assertTrue(NapWakeSave.written(t1, t2), "rewritten");
        assertFalse(NapWakeSave.written(null, null), "nothing on disk");
        assertFalse(NapWakeSave.written(t1, t1), "an old file left untouched");
    }
}
