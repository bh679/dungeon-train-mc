package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.data.InstallKey;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NapRestore}: a backed-up nap file, made on another install, put back once and only when safe. */
final class NapRestoreTest {

    private static final String SLOT = "survival-hard";
    private static final Predicate<String> NO_WORLDS = id -> false;

    @AfterEach
    void resetKey() {
        InstallKey.resetForTests();
    }

    private static NapSnapshot ranked(String levelId) {
        CompoundTag player = new CompoundTag();
        player.putInt("XpLevel", 12);
        return new NapSnapshot(UUID.randomUUID(), 99L, "0.2355.0", levelId, player,
            800.5, 41, "Overworld", 1, 40, false, "hard");
    }

    /** A nap saved on an old install (its own key), returned as the file bytes the relay kept. */
    private static byte[] backedUp(Path oldRoot, Path oldKey, UUID player, String slot, NapSnapshot nap) throws Exception {
        InstallKey.useDirectoryForTests(oldKey);
        byte[][] file = new byte[1][];
        new NapStore(oldRoot).save(player, slot, nap, bytes -> file[0] = bytes);
        return file[0];
    }

    @Test
    @DisplayName("a lost nap restored on a fresh install wakes, re-sealed, ranked as saved")
    void restoresOnFreshInstall(@TempDir Path oldRoot, @TempDir Path oldKey, @TempDir Path root, @TempDir Path key) throws Exception {
        UUID player = UUID.randomUUID();
        NapSnapshot nap = ranked("World 1700000000101");
        byte[] file = backedUp(oldRoot, oldKey, player, SLOT, nap);

        InstallKey.useDirectoryForTests(key);
        NapStore store = new NapStore(root);
        NapRestore.Outcome out = NapRestore.prepare(store, player, SLOT, nap.napId(), false, file,
            NapRestore.sha256(file), NO_WORLDS);
        assertNull(out.refusal());
        NapRestore.apply(store, out.prepared());

        Optional<NapStore.Loaded> woke = store.loadChecked(player, SLOT);
        assertTrue(woke.isPresent());
        assertFalse(woke.get().tampered(), "sealed under this install's key");
        assertEquals(nap.napId(), woke.get().nap().napId());
        assertFalse(woke.get().nap().cheated());
    }

    @Test
    @DisplayName("Wake as Free Play puts a ranked nap in the Free Play slot, as Free Play")
    void freePlayChoice(@TempDir Path oldRoot, @TempDir Path oldKey, @TempDir Path root, @TempDir Path key) throws Exception {
        UUID player = UUID.randomUUID();
        NapSnapshot nap = ranked("World 1700000000102");
        byte[] file = backedUp(oldRoot, oldKey, player, SLOT, nap);

        InstallKey.useDirectoryForTests(key);
        NapStore store = new NapStore(root);
        NapRestore.Outcome out = NapRestore.prepare(store, player, SLOT, nap.napId(), true, file,
            NapRestore.sha256(file), NO_WORLDS);
        assertNull(out.refusal());
        assertEquals("freeplay-hard", out.prepared().slot());
        NapRestore.apply(store, out.prepared());
        assertTrue(store.loadChecked(player, "freeplay-hard").get().nap().cheated());
        assertFalse(store.hasFile(player, SLOT));
    }

    @Test
    @DisplayName("refused when that nap already woke on this install")
    void refusesWokenNap(@TempDir Path root, @TempDir Path key) throws Exception {
        InstallKey.useDirectoryForTests(key);
        UUID player = UUID.randomUUID();
        NapStore store = new NapStore(root);
        NapSnapshot nap = ranked("World 1700000000103");
        byte[][] file = new byte[1][];
        store.save(player, SLOT, nap, bytes -> file[0] = bytes);
        store.consume(player, SLOT, nap);

        NapRestore.Outcome out = NapRestore.prepare(store, player, SLOT, nap.napId(), false, file[0],
            NapRestore.sha256(file[0]), NO_WORLDS);
        assertEquals(NapRestore.Refusal.ALREADY_WOKEN, out.refusal());
        assertFalse(store.hasFile(player, SLOT));
    }

    @Test
    @DisplayName("refused, and nothing overwritten, when the slot already holds a nap")
    void refusesTakenSlot(@TempDir Path oldRoot, @TempDir Path oldKey, @TempDir Path root, @TempDir Path key) throws Exception {
        UUID player = UUID.randomUUID();
        NapSnapshot lost = ranked("World 1700000000104");
        byte[] file = backedUp(oldRoot, oldKey, player, SLOT, lost);

        InstallKey.useDirectoryForTests(key);
        NapStore store = new NapStore(root);
        NapSnapshot waiting = ranked("World 1700000000105");
        store.save(player, SLOT, waiting);
        byte[] before = Files.readAllBytes(store.fileFor(player, SLOT));

        NapRestore.Outcome out = NapRestore.prepare(store, player, SLOT, lost.napId(), false, file,
            NapRestore.sha256(file), NO_WORLDS);
        assertEquals(NapRestore.Refusal.SLOT_TAKEN, out.refusal());
        assertArrayEquals(before, Files.readAllBytes(store.fileFor(player, SLOT)));
    }

    @Test
    @DisplayName("the same nap copied in from the old computer, which can't wake here, is replaced and then wakes")
    void replacesItsOwnUnwakeableCopy(@TempDir Path oldRoot, @TempDir Path oldKey, @TempDir Path root, @TempDir Path key) throws Exception {
        UUID player = UUID.randomUUID();
        NapSnapshot nap = ranked("World 1700000000105");
        byte[] file = backedUp(oldRoot, oldKey, player, SLOT, nap);

        InstallKey.useDirectoryForTests(key);
        NapStore store = new NapStore(root);
        Files.createDirectories(store.fileFor(player, SLOT).getParent());
        Files.write(store.fileFor(player, SLOT), file);
        assertFalse(store.loadChecked(player, SLOT).isPresent(), "the copy can't wake here");

        NapRestore.Outcome out = NapRestore.prepare(store, player, SLOT, nap.napId(), false, file,
            NapRestore.sha256(file), NO_WORLDS);
        assertNull(out.refusal());
        NapRestore.apply(store, out.prepared());
        Optional<NapStore.Loaded> woke = store.loadChecked(player, SLOT);
        assertTrue(woke.isPresent());
        assertEquals(nap.napId(), woke.get().nap().napId());
    }

    @Test
    @DisplayName("a different nap that can't wake still keeps its slot")
    void otherUnwakeableNapKeepsSlot(@TempDir Path oldRoot, @TempDir Path oldKey, @TempDir Path root, @TempDir Path key) throws Exception {
        UUID player = UUID.randomUUID();
        NapSnapshot nap = ranked("World 1700000000106");
        byte[] file = backedUp(oldRoot, oldKey, player, SLOT, nap);
        byte[] other = backedUp(oldRoot, oldKey, player, SLOT, ranked("World 1700000000107"));

        InstallKey.useDirectoryForTests(key);
        NapStore store = new NapStore(root);
        Files.createDirectories(store.fileFor(player, SLOT).getParent());
        Files.write(store.fileFor(player, SLOT), other);
        NapRestore.Outcome out = NapRestore.prepare(store, player, SLOT, nap.napId(), false, file,
            NapRestore.sha256(file), NO_WORLDS);
        assertEquals(NapRestore.Refusal.SLOT_TAKEN, out.refusal());
        assertArrayEquals(other, Files.readAllBytes(store.fileFor(player, SLOT)));
    }

    @Test
    @DisplayName("refused while the world the nap was taken in is still on disk")
    void refusesWhenItsWorldStillExists(@TempDir Path oldRoot, @TempDir Path oldKey, @TempDir Path root, @TempDir Path key) throws Exception {
        UUID player = UUID.randomUUID();
        NapSnapshot nap = ranked("World 1700000000106");
        byte[] file = backedUp(oldRoot, oldKey, player, SLOT, nap);
        InstallKey.useDirectoryForTests(key);
        NapRestore.Outcome out = NapRestore.prepare(new NapStore(root), player, SLOT, nap.napId(), false, file,
            NapRestore.sha256(file), "World 1700000000106"::equals);
        assertEquals(NapRestore.Refusal.RUN_IN_PROGRESS, out.refusal());
    }

    @Test
    @DisplayName("refused when the file doesn't match what the relay signed, or isn't the named nap")
    void refusesWrongFile(@TempDir Path oldRoot, @TempDir Path oldKey, @TempDir Path root, @TempDir Path key) throws Exception {
        UUID player = UUID.randomUUID();
        NapSnapshot nap = ranked("World 1700000000107");
        byte[] file = backedUp(oldRoot, oldKey, player, SLOT, nap);
        InstallKey.useDirectoryForTests(key);
        NapStore store = new NapStore(root);

        assertEquals(NapRestore.Refusal.SHA_MISMATCH, NapRestore.prepare(store, player, SLOT, nap.napId(), false,
            file, "00".repeat(32), NO_WORLDS).refusal());
        assertEquals(NapRestore.Refusal.BAD_FILE, NapRestore.prepare(store, player, SLOT, UUID.randomUUID(), false,
            file, NapRestore.sha256(file), NO_WORLDS).refusal());
        byte[] junk = {1, 2, 3};
        assertEquals(NapRestore.Refusal.BAD_FILE, NapRestore.prepare(store, player, SLOT, nap.napId(), false,
            junk, NapRestore.sha256(junk), NO_WORLDS).refusal());
        assertEquals(NapRestore.Refusal.BAD_FILE, NapRestore.prepare(store, player, "freeplay-easy", nap.napId(), false,
            file, NapRestore.sha256(file), NO_WORLDS).refusal(), "a ranked hard nap never lands in another slot");
        assertFalse(store.hasFile(player, SLOT));
    }

    @Test
    @DisplayName("each refusal has the reason code the relay's Naps panel words")
    void reasonCodes() {
        assertEquals("already_woken", NapRestore.Refusal.ALREADY_WOKEN.code());
        assertEquals("slot_taken", NapRestore.Refusal.SLOT_TAKEN.code());
        assertEquals("run_in_progress", NapRestore.Refusal.RUN_IN_PROGRESS.code());
        assertEquals("bad_file", NapRestore.Refusal.BAD_FILE.code());
        assertEquals("sha_mismatch", NapRestore.Refusal.SHA_MISMATCH.code());
    }
}
