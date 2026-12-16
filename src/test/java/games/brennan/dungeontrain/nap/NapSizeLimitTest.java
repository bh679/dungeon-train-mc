package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.data.InstallKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The size limits on nap files: strict for one sent back by the relay, roomy for this install's own. */
final class NapSizeLimitTest {

    private static final String SLOT = "survival-hard";
    private static final int MIB = 1024 * 1024;

    @TempDir Path root;
    @TempDir Path keyDir;
    private final UUID player = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        InstallKey.useDirectoryForTests(keyDir);
    }

    @AfterEach
    void tearDown() {
        InstallKey.resetForTests();
    }

    private static NapSnapshot napHolding(CompoundTag tag) {
        return new NapSnapshot(UUID.randomUUID(), 9L, "0.2490.0", "World 1", tag, 1, 1, "", 1, 1, false, "hard");
    }

    private static NapSnapshot napOf(int bytes) {
        CompoundTag tag = new CompoundTag();
        tag.putByteArray("filler", new byte[bytes]);
        return napHolding(tag);
    }

    private static byte[] file(CompoundTag tag) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag, out);
        return out.toByteArray();
    }

    private static byte[] sealed(NapSnapshot nap) throws IOException {
        return file(NapSeal.wrap(nap.toTag(), "any"));
    }

    @Test
    @DisplayName("a restored nap just under 16 MiB reads; one over does not, sealed or bare")
    void restoredLimit() throws Exception {
        NapSnapshot under = napOf(NapSeal.MAX_RESTORED_BYTES - 64 * 1024);
        assertEquals(under.napId(), NapRestore.read(sealed(under)).napId());
        NapSnapshot over = napOf(NapSeal.MAX_RESTORED_BYTES + 1);
        assertNull(NapRestore.read(sealed(over)));
        assertNull(NapRestore.read(file(over.toTag())));
        assertEquals(16 * MIB, NapSeal.MAX_RESTORED_BYTES, "as the relay");
    }

    @Test
    @DisplayName("a small file that would fill memory once read is refused")
    void manyTinyTags() throws Exception {
        ListTag many = new ListTag();
        for (int i = 0; i < 1_500_000; i++) many.add(new CompoundTag());
        CompoundTag tag = new CompoundTag();
        tag.put("many", many);
        byte[] file = file(napHolding(tag).toTag());
        assertTrue(file.length < MIB);
        assertNull(NapRestore.read(file));
    }

    @Test
    @DisplayName("this install's own nap over the restore limit still saves and opens")
    void ownNapIsRoomy() throws Exception {
        NapStore store = new NapStore(root);
        NapSnapshot nap = napOf(NapSeal.MAX_RESTORED_BYTES + MIB);
        store.save(player, SLOT, nap);
        NapStore.Loaded loaded = store.loadChecked(player, SLOT).orElseThrow();
        assertEquals(nap.napId(), loaded.nap().napId());
        assertFalse(loaded.tampered());
    }

    @Test
    @DisplayName("a nap too big to open again fails to save, and leaves the slot as it was")
    void neverSavesWhatItCannotOpen() throws Exception {
        NapStore store = new NapStore(root);
        NapSnapshot waiting = napOf(10);
        store.save(player, SLOT, waiting);
        assertThrows(IOException.class, () -> store.save(player, SLOT, napOf(NapSeal.MAX_OWN_BYTES + 1)));
        assertEquals(waiting.napId(), store.load(player, SLOT).orElseThrow().napId());
    }

    @Test
    @DisplayName("fromBytes holds to the limit it is given")
    void fromBytesLimit() throws Exception {
        byte[] bytes = NapSeal.toBytes(napOf(1000).toTag());
        assertNotNull(NapSeal.fromBytes(bytes, bytes.length));
        assertThrows(IOException.class, () -> NapSeal.fromBytes(bytes, bytes.length - 1));
    }
}
