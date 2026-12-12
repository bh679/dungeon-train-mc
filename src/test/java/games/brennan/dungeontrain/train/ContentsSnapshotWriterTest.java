package games.brennan.dungeontrain.train;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The queue between a sweep and the disk. The writer is held back with a latch, which is what a slow
 * disk looks like from here: a swept carriage's mobs have to stay readable until their file lands,
 * the newest operation has to win, and a failed write must never lose them.
 */
final class ContentsSnapshotWriterTest {

    private CountDownLatch disk;

    @BeforeEach
    void stallTheDisk() {
        // No background retries mid-test: these tests drive retries through flush().
        ContentsSnapshotWriter.setTimingsForTests(600_000L, 600_000L, 60_000L, 3);
        disk = new CountDownLatch(1);
        CountDownLatch held = disk;
        ContentsSnapshotWriter.runOnWriterForTests(() -> {
            try {
                held.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    @AfterEach
    void releaseTheDisk() {
        ContentsSnapshotWriter.setDiskHook(null);
        disk.countDown();
        ContentsSnapshotWriter.flush();
        ContentsSnapshotWriter.forgetSession();
        ContentsSnapshotWriter.resetTimingsForTests();
    }

    private void land() {
        disk.countDown();
        ContentsSnapshotWriter.flush();
    }

    private static ContentsEntitySnapshot snapshot(String mobName) {
        CompoundTag mob = new CompoundTag();
        mob.putString("id", "minecraft:villager");
        mob.putString("CustomName", mobName);
        return new ContentsEntitySnapshot(UUID.randomUUID(), UUID.randomUUID(), 7, 1234L, List.of(mob));
    }

    private static String mobOnDisk(Path file) throws IOException {
        CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        return ContentsEntitySnapshot.fromNbt(tag).entities().get(0).getString("CustomName");
    }

    private static String mobQueued(Path file) {
        return ContentsSnapshotWriter.pending(file).snapshot().entities().get(0).getString("CustomName");
    }

    @Test
    @DisplayName("A queued snapshot reads back before it lands, then lands via tmp + move and leaves the queue")
    void queuedWriteReadsBackThenLands(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot("Bob"));

        assertFalse(Files.exists(file));
        assertEquals("Bob", mobQueued(file));

        land();
        assertNull(ContentsSnapshotWriter.pending(file));
        assertEquals("Bob", mobOnDisk(file));
        assertFalse(Files.exists(ContentsSnapshotWriter.tmpFor(file)));
    }

    @Test
    @DisplayName("A deep copy of a queued snapshot can be changed without touching what the writer saves")
    void deepCopyIsIndependent(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot("Bob"));

        ContentsEntitySnapshot copy = ContentsSnapshotWriter.pending(file).snapshot().deepCopy();
        copy.entities().get(0).putString("CustomName", "Mangled");

        land();
        assertEquals("Bob", mobOnDisk(file));
    }

    @Test
    @DisplayName("Restored before its write lands: no file is left behind")
    void restoreBeforeWriteLeavesNoFile(@TempDir Path dir) {
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot("Bob"));
        ContentsSnapshotWriter.delete(file);

        assertTrue(ContentsSnapshotWriter.pending(file).isDelete(), "reads as gone at once");

        land();
        assertFalse(Files.exists(file));
        assertNull(ContentsSnapshotWriter.pending(file));
    }

    @Test
    @DisplayName("The reader dropping an unreadable file never replaces a newer queued write")
    void readerDeleteKeepsQueuedWrite(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot("Newer"));
        ContentsSnapshotWriter.deleteIfIdle(file);

        assertEquals("Newer", mobQueued(file));
        land();
        assertEquals("Newer", mobOnDisk(file));
    }

    @Test
    @DisplayName("A sweep queued while the reader drops a bad file keeps its index entry")
    void sweepDuringReaderDropKeepsIndex(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("a.nbt");
        Files.writeString(file, "junk");
        // The sweep (server thread) queues a write right after the reader claims the file.
        ContentsSnapshotWriter.afterIdleClaimForTests(() -> {
            Thread sweep = new Thread(() -> ContentsSnapshotWriter.write(file, snapshot("Newer")));
            sweep.start();
            try {
                sweep.join(300); // with the fix it waits for the reader's step to finish
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            ContentsSnapshotWriter.deleteIfIdle(file);
        } finally {
            ContentsSnapshotWriter.afterIdleClaimForTests(null);
        }
        long until = System.currentTimeMillis() + 5_000;
        while (ContentsSnapshotWriter.pending(file).isDelete() && System.currentTimeMillis() < until) Thread.sleep(10);

        assertEquals("Newer", mobQueued(file));
        assertTrue(ContentsSnapshotIndex.get(file) != null, "the queued write is still indexed");
        land();
        assertEquals("Newer", mobOnDisk(file));
    }

    @Test
    @DisplayName("With nothing queued, the reader's drop deletes the file")
    void readerDeleteWhenIdle(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("a.nbt");
        Files.writeString(file, "junk");
        ContentsSnapshotWriter.deleteIfIdle(file);

        assertTrue(ContentsSnapshotWriter.pending(file).isDelete());
        land();
        assertFalse(Files.exists(file));
    }

    @Test
    @DisplayName("Swept, restored and swept again while the disk is slow: the newest sweep is what lands")
    void sweptTwiceNewestWins(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot("First"));
        ContentsSnapshotWriter.delete(file);
        ContentsSnapshotWriter.write(file, snapshot("Second"));

        assertEquals("Second", mobQueued(file));

        land();
        assertEquals("Second", mobOnDisk(file));
    }

    @Test
    @DisplayName("A failed write keeps the snapshot readable, reports a backlog, and lands on the shutdown flush")
    void failedWriteIsHeldNotLost(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.setDiskHook(f -> {
            throw new IOException("disk on fire");
        });
        ContentsSnapshotWriter.write(file, snapshot("Bob"));
        land();

        ContentsSnapshotWriter.Queued held = ContentsSnapshotWriter.pending(file);
        assertNotNull(held, "the only copy of the mobs must not be dropped");
        assertTrue(held.failed());
        assertEquals("Bob", mobQueued(file));
        assertTrue(ContentsSnapshotWriter.hasBacklog(), "no new sweeps while the disk is failing");
        assertFalse(Files.exists(file));

        // The disk recovers by the time the server stops: the flush retries it.
        ContentsSnapshotWriter.setDiskHook(null);
        ContentsSnapshotWriter.flush();
        assertNull(ContentsSnapshotWriter.pending(file));
        assertEquals("Bob", mobOnDisk(file));
        assertFalse(ContentsSnapshotWriter.hasBacklog());
    }

    @Test
    @DisplayName("A failed write that is then restored is cleared, with no file and no backlog")
    void failedThenRestored(@TempDir Path dir) {
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.setDiskHook(f -> {
            throw new IOException("disk on fire");
        });
        ContentsSnapshotWriter.write(file, snapshot("Bob"));
        land();
        assertTrue(ContentsSnapshotWriter.hasBacklog());

        ContentsSnapshotWriter.delete(file);
        ContentsSnapshotWriter.flush();
        assertNull(ContentsSnapshotWriter.pending(file));
        assertFalse(ContentsSnapshotWriter.hasBacklog());
        assertFalse(Files.exists(file));
    }

    @Test
    @DisplayName("More queued writes than the cap is a backlog")
    void tooManyQueuedIsBacklog(@TempDir Path dir) {
        for (int i = 0; i < ContentsSnapshotWriter.MAX_QUEUED_WRITES; i++) {
            ContentsSnapshotWriter.write(dir.resolve(i + ".nbt"), snapshot("m" + i));
        }
        assertFalse(ContentsSnapshotWriter.hasBacklog());
        ContentsSnapshotWriter.write(dir.resolve("one-more.nbt"), snapshot("extra"));
        assertTrue(ContentsSnapshotWriter.hasBacklog());

        land();
        assertFalse(ContentsSnapshotWriter.hasBacklog());
    }

    @Test
    @DisplayName("Queued writes are listed per directory, so a clear can rescue pets from them")
    void pendingWritesListedPerDirectory(@TempDir Path dir) {
        Path here = dir.resolve("overworld");
        Path there = dir.resolve("nether");
        ContentsSnapshotWriter.write(here.resolve("a.nbt"), snapshot("a"));
        ContentsSnapshotWriter.write(there.resolve("b.nbt"), snapshot("b"));
        ContentsSnapshotWriter.delete(here.resolve("c.nbt"));

        assertEquals(List.of(here.resolve("a.nbt")), ContentsSnapshotWriter.pendingWritesIn(here));
    }

    @Test
    @DisplayName("A delete also removes a tmp file a crash left mid-write")
    void deleteRemovesStrayTmp(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("a.nbt");
        Files.writeString(ContentsSnapshotWriter.tmpFor(file), "half a file");
        ContentsSnapshotWriter.delete(file);
        land();
        assertFalse(Files.exists(ContentsSnapshotWriter.tmpFor(file)));
    }
}
