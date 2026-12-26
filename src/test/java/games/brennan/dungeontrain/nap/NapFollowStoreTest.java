package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.data.InstallKey;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a saved run following its player needs of the nap files ({@code net.relay.NapFollowClient}): a nap
 * that moved away can't wake here but may come back, and the relay's nap may replace the one waiting here.
 */
final class NapFollowStoreTest {

    private static final String SLOT = "survival-hard";
    private static final Predicate<String> NO_WORLDS = id -> false;

    @AfterEach
    void resetKey() {
        InstallKey.resetForTests();
    }

    private static NapSnapshot ranked(String levelId) {
        CompoundTag player = new CompoundTag();
        player.putInt("XpLevel", 12);
        return new NapSnapshot(UUID.randomUUID(), 99L, "0.2870.0", levelId, player,
            800.5, 41, "Overworld", 1, 40, false, "hard");
    }

    private static byte[] save(NapStore store, UUID player, NapSnapshot nap) throws Exception {
        byte[][] file = new byte[1][];
        store.save(player, SLOT, nap, bytes -> file[0] = bytes);
        return file[0];
    }

    @Test
    @DisplayName("a nap that moved to another computer can't wake here, even from a copy of its file")
    void movedNapCannotWake(@TempDir Path root, @TempDir Path key) throws Exception {
        InstallKey.useDirectoryForTests(key);
        UUID player = UUID.randomUUID();
        NapStore store = new NapStore(root);
        NapSnapshot nap = ranked("World 1");
        byte[] file = save(store, player, nap);

        store.voidMoved(player, SLOT, nap.napId());
        assertFalse(store.hasFile(player, SLOT));
        assertTrue(store.pending(player).isEmpty());

        Files.write(store.fileFor(player, SLOT), file); // the player kept a copy and puts it back
        assertTrue(store.loadChecked(player, SLOT).isEmpty(), "not on the nap list any more");
        assertFalse(store.hasWoken(nap.napId()), "moved is not woken");
    }

    @Test
    @DisplayName("a moved nap can be handed back to this computer and wake")
    void movedNapComesBack(@TempDir Path root, @TempDir Path key) throws Exception {
        InstallKey.useDirectoryForTests(key);
        UUID player = UUID.randomUUID();
        NapStore store = new NapStore(root);
        NapSnapshot nap = ranked("World 2");
        byte[] file = save(store, player, nap);
        store.voidMoved(player, SLOT, nap.napId());

        NapRestore.Outcome out = NapRestore.prepare(store, player, SLOT, nap.napId(), false, file,
            NapRestore.sha256(file), NO_WORLDS, true);
        assertNull(out.refusal());
        NapRestore.apply(store, out.prepared());
        assertEquals(nap.napId(), store.loadChecked(player, SLOT).orElseThrow().nap().napId());
    }

    @Test
    @DisplayName("the relay's nap replaces a different run waiting here, which then can't wake")
    void relayNapReplacesWaitingRun(@TempDir Path oldRoot, @TempDir Path oldKey, @TempDir Path root, @TempDir Path key) throws Exception {
        UUID player = UUID.randomUUID();
        InstallKey.useDirectoryForTests(oldKey);
        NapSnapshot fromRelay = ranked("World 3");
        byte[] file = save(new NapStore(oldRoot), player, fromRelay);

        InstallKey.useDirectoryForTests(key);
        NapStore store = new NapStore(root);
        NapSnapshot here = ranked("World 4");
        byte[] hereFile = save(store, player, here);

        assertEquals(NapRestore.Refusal.SLOT_TAKEN, NapRestore.prepare(store, player, SLOT, fromRelay.napId(), false, file,
            NapRestore.sha256(file), NO_WORLDS).refusal(), "an admin's restore still refuses");
        NapRestore.Outcome out = NapRestore.prepare(store, player, SLOT, fromRelay.napId(), false, file,
            NapRestore.sha256(file), NO_WORLDS, true);
        assertNull(out.refusal());
        NapRestore.apply(store, out.prepared());

        NapStore.Loaded woke = store.loadChecked(player, SLOT).orElseThrow();
        assertEquals(fromRelay.napId(), woke.nap().napId());
        assertFalse(woke.tampered());
        Files.write(store.fileFor(player, SLOT), hereFile);
        assertTrue(store.loadChecked(player, SLOT).isEmpty(), "the replaced run's file no longer wakes");
    }

    @Test
    @DisplayName("nothing replaces a nap that is already waking in a world")
    void neverReplacesALifeInProgress(@TempDir Path oldRoot, @TempDir Path oldKey, @TempDir Path root, @TempDir Path key) throws Exception {
        UUID player = UUID.randomUUID();
        InstallKey.useDirectoryForTests(oldKey);
        NapSnapshot fromRelay = ranked("World 5");
        byte[] file = save(new NapStore(oldRoot), player, fromRelay);

        InstallKey.useDirectoryForTests(key);
        NapStore store = new NapStore(root);
        NapSnapshot here = ranked("World 6");
        store.save(player, SLOT, here);
        store.bind(player, SLOT, here, "World 7");

        assertEquals(NapRestore.Refusal.RUN_IN_PROGRESS, NapRestore.prepare(store, player, SLOT, fromRelay.napId(), false, file,
            NapRestore.sha256(file), NO_WORLDS, true).refusal());
        assertEquals(here.napId(), store.loadChecked(player, SLOT).orElseThrow().nap().napId());
    }

    @Test
    @DisplayName("where a nap came from is remembered for that nap only, and forgotten when it wakes")
    void arrivedMark(@TempDir Path root, @TempDir Path key) throws Exception {
        InstallKey.useDirectoryForTests(key);
        UUID player = UUID.randomUUID();
        NapStore store = new NapStore(root);
        NapSnapshot nap = ranked("World 8");
        store.save(player, SLOT, nap);
        assertFalse(store.arrived(player, SLOT, nap.napId()));

        store.noteArrived(player, SLOT, nap.napId());
        assertTrue(store.arrived(player, SLOT, nap.napId()));
        assertFalse(store.arrived(player, SLOT, UUID.randomUUID()), "a later nap saved here did not arrive");
        assertEquals(1, store.pending(player).size(), "the mark is not a nap file");

        store.consume(player, SLOT, nap);
        assertFalse(store.arrived(player, SLOT, nap.napId()));
    }
}
