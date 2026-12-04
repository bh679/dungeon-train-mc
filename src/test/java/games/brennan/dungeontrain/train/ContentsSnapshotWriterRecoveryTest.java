package games.brennan.dungeontrain.train;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How the writer recovers: a slow disk at stop is waited for past any fixed cap, a hung or failing one
 * is reported instead of dropped quietly, a write that fails during play is retried on its own, a
 * failed delete keeps the group reading as gone, and the stop keeps the pets and skips the rest.
 */
final class ContentsSnapshotWriterRecoveryTest {

    @AfterEach
    void reset() {
        ContentsSnapshotWriter.setDiskHook(null);
        ContentsSnapshotWriter.flush();
        ContentsSnapshotWriter.forgetSession();
        ContentsSnapshotWriter.resetTimingsForTests();
    }

    private static ContentsEntitySnapshot snapshot(UUID id, boolean pet) {
        CompoundTag mob = new CompoundTag();
        mob.putString("id", pet ? "minecraft:wolf" : "minecraft:villager");
        if (pet) mob.putUUID(CarriagePets.NBT_OWNER, UUID.randomUUID());
        return new ContentsEntitySnapshot(id, UUID.randomUUID(), 1, 1L, List.of(mob));
    }

    private static void waitUntil(BooleanSupplier done, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!done.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("timed out");
            Thread.sleep(10);
        }
    }

    @Test
    @DisplayName("A slow disk at stop is waited for as long as it keeps writing, past the no-progress limit in total")
    void slowDiskIsWaitedFor(@TempDir Path dir) {
        ContentsSnapshotWriter.setTimingsForTests(600_000L, 600_000L, 300L, 3);
        ContentsSnapshotWriter.setDiskHook(f -> {
            try {
                Thread.sleep(150);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        for (int i = 0; i < 6; i++) {
            ContentsSnapshotWriter.write(dir.resolve(i + ".nbt"), snapshot(UUID.randomUUID(), true));
        }

        long started = System.currentTimeMillis();
        assertTrue(ContentsSnapshotWriter.flush(), "every write lands");
        assertTrue(System.currentTimeMillis() - started >= 600, "longer than the no-progress limit");
        for (int i = 0; i < 6; i++) assertTrue(Files.exists(dir.resolve(i + ".nbt")));
    }

    @Test
    @DisplayName("A disk that stops answering ends the flush and the write is reported, not landed")
    void hungDiskGivesUp(@TempDir Path dir) {
        ContentsSnapshotWriter.setTimingsForTests(600_000L, 600_000L, 300L, 3);
        CountDownLatch hung = new CountDownLatch(1);
        ContentsSnapshotWriter.setDiskHook(f -> {
            try {
                hung.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot(UUID.randomUUID(), true));
        try {
            assertFalse(ContentsSnapshotWriter.flush(), "reported as not landed");
            assertNotNull(ContentsSnapshotWriter.pending(file));
        } finally {
            hung.countDown();
        }
    }

    @Test
    @DisplayName("A write that keeps failing through the flush is retried a bounded number of times, then reported")
    void persistentFailureReported(@TempDir Path dir) {
        ContentsSnapshotWriter.setTimingsForTests(600_000L, 600_000L, 60_000L, 2);
        AtomicInteger attempts = new AtomicInteger();
        ContentsSnapshotWriter.setDiskHook(f -> {
            attempts.incrementAndGet();
            throw new IOException("disk on fire");
        });
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot(UUID.randomUUID(), true));

        assertFalse(ContentsSnapshotWriter.flush());
        assertEquals(3, attempts.get(), "the first try plus two flush retries");
        assertTrue(ContentsSnapshotWriter.pending(file).failed(), "still held, not silently gone");
    }

    @Test
    @DisplayName("A write that fails during play is retried on its own, and sweeping resumes when it lands")
    void retriedDuringPlay(@TempDir Path dir) throws Exception {
        ContentsSnapshotWriter.setTimingsForTests(50L, 100L, 60_000L, 3);
        AtomicBoolean broken = new AtomicBoolean(true);
        ContentsSnapshotWriter.setDiskHook(f -> {
            if (broken.get()) throw new IOException("disk on fire");
        });
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot(UUID.randomUUID(), false));

        waitUntil(ContentsSnapshotWriter::hasBacklog, 5_000);
        Thread.sleep(250); // a few retries, all failing
        assertTrue(ContentsSnapshotWriter.hasBacklog());
        assertFalse(Files.exists(file));

        broken.set(false);
        waitUntil(() -> ContentsSnapshotWriter.pending(file) == null, 5_000);
        assertFalse(ContentsSnapshotWriter.hasBacklog(), "no flush needed");
        assertTrue(Files.exists(file));
    }

    @Test
    @DisplayName("A failed delete keeps the group reading as gone, and the retry removes the file")
    void failedDeleteKeepsTombstone(@TempDir Path dir) throws Exception {
        ContentsSnapshotWriter.setTimingsForTests(50L, 100L, 60_000L, 3);
        Path file = ContentsSnapshotStore.fileIn(dir, UUID.randomUUID());
        // A non-empty directory at the file's path: deleteIfExists throws, like a locked file.
        Files.createDirectories(file);
        Path blocker = file.resolve("blocker");
        Files.writeString(blocker, "x");

        ContentsSnapshotWriter.delete(file);
        waitUntil(() -> {
            ContentsSnapshotWriter.Queued q = ContentsSnapshotWriter.pending(file);
            return q != null && q.failed();
        }, 5_000);
        assertNull(ContentsSnapshotStore.readFile(file), "still reads as gone");
        assertFalse(ContentsSnapshotWriter.hasBacklog(), "a delete holds no mobs");

        Files.delete(blocker);
        waitUntil(() -> ContentsSnapshotWriter.pending(file) == null, 5_000);
        assertFalse(Files.exists(file));
    }

    @Test
    @DisplayName("Stopping deletes a queued write with no pet (and its older file) and writes the one with a pet")
    void stopKeepsPetsSkipsTheRest(@TempDir Path dir) throws IOException {
        ContentsSnapshotWriter.setTimingsForTests(600_000L, 600_000L, 60_000L, 3);
        UUID noPet = UUID.randomUUID();
        UUID withPet = UUID.randomUUID();
        Path noPetFile = ContentsSnapshotStore.fileIn(dir, noPet);
        Path petFile = ContentsSnapshotStore.fileIn(dir, withPet);
        Files.createDirectories(dir);
        // An older file of the pet-less group, with a pet in it from an earlier sweep.
        NbtIo.writeCompressed(snapshot(noPet, true).toNbt(), noPetFile);

        CountDownLatch disk = new CountDownLatch(1);
        ContentsSnapshotWriter.runOnWriterForTests(() -> {
            try {
                disk.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        ContentsSnapshotWriter.write(noPetFile, snapshot(noPet, false));
        ContentsSnapshotWriter.write(petFile, snapshot(withPet, true));

        assertEquals(1, ContentsSnapshotWriter.dropPetlessWrites());
        disk.countDown();
        ContentsSnapshotStore.flushOnServerStopped();

        assertFalse(Files.exists(noPetFile), "never read again, so not written; the stale one goes too");
        assertTrue(Files.exists(petFile));
    }
}
