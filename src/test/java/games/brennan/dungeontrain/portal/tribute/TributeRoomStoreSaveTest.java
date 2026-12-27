package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** A room file is never lost to a save: one the save was not built on is kept first, and a write is tried again. */
class TributeRoomStoreSaveTest {

    private static final String ID = "7b7774bd61fc44b59b8b3f38ce70a443";
    private static final long[] NO_WAIT = {1L, 1L, 1L};

    @TempDir
    Path dir;
    private Path file;
    private Path legacy;

    @BeforeEach
    void setUp() {
        file = dir.resolve(ID + ".hard.nbt");
        legacy = dir.resolve(ID + ".nbt");
    }

    private static CompoundTag snapshot(String block) {
        CompoundTag cell = new CompoundTag();
        cell.put("p", new IntArrayTag(new int[]{0, 0, 0}));
        cell.put("s", StringTag.valueOf(block));
        ListTag cells = new ListTag();
        cells.add(cell);
        CompoundTag snap = new CompoundTag();
        snap.put("cells", cells);
        return snap;
    }

    private static TributeRoomBlob room(int revision, String block) {
        return new TributeRoomBlob(ID, "Owner", snapshot(block), revision, 10L, "hard");
    }

    private static String block(TributeRoomBlob room) {
        return room.snapshot().getList("cells", 10).getCompound(0).getString("s");
    }

    private static boolean landed(CompletableFuture<Boolean> save) throws Exception {
        return save.get(10, TimeUnit.SECONDS);
    }

    private List<Path> replaced() throws IOException {
        Path kept = dir.resolve(TributeRoomStore.REPLACED_DIR);
        if (!Files.isDirectory(kept)) return List.of();
        try (Stream<Path> files = Files.list(kept)) {
            return files.toList();
        }
    }

    @Test
    @DisplayName("a file that does not read is not 'no room': it is left alone, and kept when a first save takes its place")
    void unreadableFile() throws Exception {
        byte[] garbage = "not a room at all".getBytes();
        Files.write(file, garbage);

        assertTrue(TributeRoomStore.readFile(file).isEmpty());
        assertArrayEquals(garbage, Files.readAllBytes(file), "reading it changes nothing");

        assertTrue(landed(TributeRoomStore.saveAsync(file, room(1, "default plus a chest"), NO_WAIT)));
        List<Path> kept = replaced();
        assertEquals(1, kept.size());
        assertArrayEquals(garbage, Files.readAllBytes(kept.get(0)), "the bytes as they were");
        assertTrue(kept.get(0).getFileName().toString().startsWith(ID + ".hard."));
        assertEquals("default plus a chest", block(TributeRoomStore.readFile(file).orElseThrow()));
    }

    @Test
    @DisplayName("a room the visit could not stand (another size) is kept when the visit's first save takes its place")
    void wrongSizeFile() throws Exception {
        assertTrue(TributeRoomStore.write(file, room(5, "the real room")));

        assertTrue(landed(TributeRoomStore.saveAsync(file, room(1, "built on the default"), NO_WAIT)));
        List<Path> kept = replaced();
        assertEquals(1, kept.size());
        TributeRoomBlob old = TributeRoomStore.readFile(kept.get(0)).orElseThrow();
        assertEquals(5, old.revision());
        assertEquals("the real room", block(old));
        assertEquals(1, TributeRoomStore.readFile(file).orElseThrow().revision());
    }

    @Test
    @DisplayName("a save built on the room in the file replaces it as ever: nothing is put aside")
    void laterSave() throws Exception {
        assertTrue(TributeRoomStore.write(file, room(1, "first")));
        assertTrue(landed(TributeRoomStore.saveAsync(file, room(2, "second"), NO_WAIT)));
        assertTrue(replaced().isEmpty());
        assertEquals("second", block(TributeRoomStore.readFile(file).orElseThrow()));
    }

    @Test
    @DisplayName("a first save with no file there has nothing to keep")
    void firstEverSave() throws Exception {
        assertTrue(landed(TributeRoomStore.saveAsync(file, room(1, "first"), NO_WAIT)));
        assertTrue(replaced().isEmpty());
    }

    @Test
    @DisplayName("the same file is kept once however often the save fails, and again once it has changed")
    void keptOnce() throws Exception {
        assertTrue(TributeRoomStore.write(file, room(5, "the real room")));
        for (long now = 1; now <= 20; now++) assertTrue(TributeRoomStore.keptBeforeFirstSave(file, room(1, "new"), now));
        assertEquals(1, replaced().size());

        assertTrue(TributeRoomStore.write(file, room(6, "changed since")));
        for (long now = 30; now <= 40; now++) assertTrue(TributeRoomStore.keptBeforeFirstSave(file, room(1, "new"), now));
        assertEquals(2, replaced().size());
    }

    @Test
    @DisplayName("half a copy is not taken for a kept one")
    void halfACopyIsNotKept() throws Exception {
        assertTrue(TributeRoomStore.write(file, room(5, "the real room")));
        byte[] whole = Files.readAllBytes(file);
        Path kept = Files.createDirectories(dir.resolve(TributeRoomStore.REPLACED_DIR));
        Files.write(kept.resolve(ID + ".hard.1.nbt"), java.util.Arrays.copyOf(whole, whole.length / 2));
        assertTrue(TributeRoomStore.keptBeforeFirstSave(file, room(1, "new"), 2L));
        assertArrayEquals(whole, Files.readAllBytes(kept.resolve(ID + ".hard.2.nbt")));
        assertEquals(2, replaced().size(), "and nothing else is left lying there");
    }

    @Test
    @DisplayName("when the file there cannot be kept, nothing is written over it")
    void cannotKeep() throws Exception {
        assertTrue(TributeRoomStore.write(file, room(5, "the real room")));
        // Where the kept copies go is a file, so none can be made.
        Files.write(dir.resolve(TributeRoomStore.REPLACED_DIR), new byte[]{1});
        AtomicInteger writes = new AtomicInteger();

        assertFalse(landed(TributeRoomStore.saveAsync(file, room(1, "built on the default"), NO_WAIT,
            (f, b) -> { writes.incrementAndGet(); return TributeRoomStore.write(f, b); })));
        assertEquals(0, writes.get());
        assertEquals("the real room", block(TributeRoomStore.readFile(file).orElseThrow()));
    }

    @Test
    @DisplayName("a write that fails is tried again, and lands")
    void retried() throws Exception {
        AtomicInteger writes = new AtomicInteger();
        assertTrue(landed(TributeRoomStore.saveAsync(file, room(1, "first"), NO_WAIT,
            (f, b) -> writes.incrementAndGet() >= 3 && TributeRoomStore.write(f, b))));
        assertEquals(3, writes.get());
        assertEquals("first", block(TributeRoomStore.readFile(file).orElseThrow()));
    }

    @Test
    @DisplayName("a write that never lands answers false after every try, and reads go back to what the file holds")
    void neverLands() throws Exception {
        assertTrue(TributeRoomStore.write(file, room(1, "on disk")));
        AtomicInteger writes = new AtomicInteger();

        assertFalse(landed(TributeRoomStore.saveAsync(file, room(2, "lost"), NO_WAIT,
            (f, b) -> { writes.incrementAndGet(); return false; })));
        assertEquals(NO_WAIT.length + 1, writes.get());
        assertEquals("on disk", block(TributeRoomStore.loadByOwner(file, legacy, "hard").orElseThrow()),
            "nothing unsaved is left looking saved");
    }

    @Test
    @DisplayName("a real disk fault (the folder is a file) answers false too")
    void realFault() throws Exception {
        Path blocker = dir.resolve("blocker");
        Files.write(blocker, new byte[]{1});
        assertFalse(landed(TributeRoomStore.saveAsync(blocker.resolve(ID + ".hard.nbt"), room(1, "x"), NO_WAIT)));
    }

    @Test
    @DisplayName("a save with a newer one queued behind it is skipped: only the newer one is written")
    void superseded() throws Exception {
        CountDownLatch busy = new CountDownLatch(1);
        CompletableFuture<Void> holding = TributeRoomStore.runIo(() -> {
            try {
                busy.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        List<String> written = java.util.Collections.synchronizedList(new ArrayList<>());
        java.util.function.BiPredicate<Path, TributeRoomBlob> writer = (f, b) -> {
            written.add(block(b));
            return TributeRoomStore.write(f, b);
        };
        CompletableFuture<Boolean> older = TributeRoomStore.saveAsync(file, room(1, "older"), NO_WAIT, writer);
        CompletableFuture<Boolean> newer = TributeRoomStore.saveAsync(file, room(2, "newer"), NO_WAIT, writer);
        assertEquals("newer", block(TributeRoomStore.loadByOwner(file, legacy, "hard").orElseThrow()), "reads see the newest queued");
        busy.countDown();
        holding.get(10, TimeUnit.SECONDS);

        assertTrue(landed(older), "the newer save decides what the file holds");
        assertTrue(landed(newer));
        assertEquals(List.of("newer"), written);
        assertEquals("newer", block(TributeRoomStore.readFile(file).orElseThrow()));
    }

    @Test
    void onlyAFileOutOfReachIsReadAgain() {
        assertTrue(TributeRoomStore.worthAnotherRead(new java.nio.file.AccessDeniedException("x")));
        assertFalse(TributeRoomStore.worthAnotherRead(new java.util.zip.ZipException("not gzip")));
        assertFalse(TributeRoomStore.worthAnotherRead(new java.io.EOFException()));
        assertFalse(TributeRoomStore.worthAnotherRead(new IllegalStateException("bad tag")));
    }
}
