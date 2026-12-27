package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The room kept in memory between saves is always the one in the file. Through the store, as the saves go. */
class TributeRoomBasesTest {

    private static final String ID = "7b7774bd61fc44b59b8b3f38ce70a443";

    @TempDir
    Path dir;
    private Path file;

    @BeforeEach
    void setUp() {
        file = dir.resolve(ID + ".hard.nbt");
    }

    private static CompoundTag cells(String list, int x, String block) {
        CompoundTag cell = new CompoundTag();
        cell.put("p", new IntArrayTag(new int[]{x, 0, 0}));
        CompoundTag state = new CompoundTag();
        state.putString("Name", block);
        cell.put("s", state);
        ListTag cells = new ListTag();
        cells.add(cell);
        CompoundTag out = new CompoundTag();
        out.put(list, cells);
        return out;
    }

    private static TributeRoomBlob room(String block, int revision) {
        return new TributeRoomBlob(ID, "Ash", cells("cells", 0, block), revision, 1L, "hard");
    }

    private TributeRoomBlob onDisk() throws IOException {
        return TributeRoomBlob.decode(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
    }

    private TributeRoomBlob toEdit() {
        return TributeRoomStore.loadToEdit(file).orElseThrow();
    }

    /** One save of the owner's build, as {@code TributeRoomLiveEdits} makes it. */
    private boolean build(int x, String block) {
        TributeRoomBlob base = toEdit();
        return TributeRoomStore.saveOver(file, base, base.saved(TributeRoomLiveEdits.fold(base.snapshot(), cells("set", x, block)), "Ash", 2L, "hard"));
    }

    private void same() throws IOException {
        assertEquals(onDisk().encode(), toEdit().encode());
    }

    @Test
    @DisplayName("save after save, the kept room is the file, and it is not read again")
    void inStep() throws IOException {
        assertTrue(TributeRoomStore.write(file, room("minecraft:stone", 1)));
        for (int i = 1; i <= 5; i++) {
            assertTrue(build(i, "minecraft:block_" + i));
            same();
            assertSame(toEdit(), toEdit());
        }
        assertEquals(6, onDisk().revision());
        assertEquals(6, onDisk().snapshot().getList("cells", 10).size());
    }

    @Test
    @DisplayName("a room somebody else wrote is read again: a visit's save, a restore, a file put back by hand")
    void writtenElsewhere() throws IOException {
        TributeRoomStore.write(file, room("minecraft:stone", 1));
        assertTrue(build(1, "minecraft:dirt"));
        assertTrue(TributeRoomStore.write(file, room("minecraft:diamond_block", 9)));
        same();
        assertTrue(build(2, "minecraft:dirt"));
        assertEquals(10, onDisk().revision());

        Path other = dir.resolve("copy.nbt");
        NbtIo.writeCompressed(room("minecraft:gold_block", 30).encode(), other);
        Files.move(other, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        same();
        assertEquals(30, toEdit().revision());
    }

    @Test
    @DisplayName("a deleted room is gone")
    void deleted() throws IOException {
        TributeRoomStore.write(file, room("minecraft:stone", 1));
        toEdit();
        Files.delete(file);
        assertEquals(Optional.empty(), TributeRoomStore.loadToEdit(file));
        TributeRoomStore.write(file, room("minecraft:dirt", 4));
        assertEquals(4, toEdit().revision());
    }

    @Test
    @DisplayName("a whole room queued while a build's save was reading is written, not taken for part of that save")
    void queuedMeanwhile() throws Exception {
        TributeRoomStore.write(file, room("minecraft:stone", 1));
        TributeRoomBlob base = toEdit();
        TributeRoomBlob built = base.saved(TributeRoomLiveEdits.fold(base.snapshot(), cells("set", 1, "minecraft:dirt")), "Ash", 2L, "hard");
        CountDownLatch go = new CountDownLatch(1);
        TributeRoomStore.runIo(() -> {
            try {
                go.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        CompletableFuture<Boolean> visit = TributeRoomStore.saveAsync(file, room("minecraft:diamond_block", 9));
        assertFalse(TributeRoomStore.saveOver(file, base, built));
        // The next try reads the queued room, and builds on that.
        assertEquals(9, toEdit().revision());
        go.countDown();
        assertTrue(visit.get(10, TimeUnit.SECONDS));
        assertEquals(9, onDisk().revision());
        assertTrue(build(1, "minecraft:dirt"));
        assertEquals(10, onDisk().revision());
        String saved = onDisk().encode().toString();
        assertTrue(saved.contains("diamond_block") && saved.contains("dirt"));
    }

    @Test
    @DisplayName("a save that failed leaves the old room in the file, and that is what the next one builds on")
    void failed() throws IOException {
        TributeRoomStore.write(file, room("minecraft:stone", 1));
        assertTrue(build(1, "minecraft:dirt"));
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.createDirectories(tmp);
        assertFalse(build(2, "minecraft:tnt"));
        same();
        assertEquals(2, toEdit().revision());
        Files.delete(tmp);
        assertTrue(build(3, "minecraft:dirt"));
        same();
        assertFalse(onDisk().encode().toString().contains("tnt"));
    }
}
