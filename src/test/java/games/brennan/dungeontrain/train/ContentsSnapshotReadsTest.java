package games.brennan.dungeontrain.train;

import net.minecraft.nbt.CompoundTag;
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
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reads of contents snapshots stay off the server thread's disk: what a snapshot holds is answered
 * from memory ({@link ContentsSnapshotIndex}), and a restore's file is loaded on the reader thread
 * ({@link ContentsSnapshotReader}), never handed out stale.
 */
final class ContentsSnapshotReadsTest {

    @BeforeEach
    void timings() {
        ContentsSnapshotWriter.setTimingsForTests(600_000L, 600_000L, 60_000L, 3);
    }

    @AfterEach
    void reset() {
        ContentsSnapshotReader.setReadHook(null);
        ContentsSnapshotWriter.setDiskHook(null);
        ContentsSnapshotWriter.flush();
        ContentsSnapshotWriter.forgetSession();
        ContentsSnapshotWriter.resetTimingsForTests();
    }

    private static CompoundTag mob(UUID id, boolean pet) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", pet ? "minecraft:wolf" : "minecraft:villager");
        tag.putUUID("UUID", id);
        if (pet) tag.putUUID(CarriagePets.NBT_OWNER, UUID.randomUUID());
        return tag;
    }

    private static ContentsEntitySnapshot snapshot(UUID group, CompoundTag... mobs) {
        return new ContentsEntitySnapshot(group, UUID.randomUUID(), 1, 1L, List.of(mobs));
    }

    private static ContentsSnapshotReader.Result awaitLoad(Path file) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (true) {
            ContentsSnapshotReader.Result r = ContentsSnapshotReader.load(file);
            if (r.state() != ContentsSnapshotReader.State.LOADING) return r;
            if (System.currentTimeMillis() > deadline) throw new AssertionError("still loading");
            Thread.sleep(5);
        }
    }

    private static void awaitDisk(Supplier<Boolean> done) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (!done.get()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("timed out");
            Thread.sleep(5);
        }
    }

    @Test
    @DisplayName("The index knows a written snapshot's mobs and pets at once, and forgets them on delete")
    void indexFollowsWritesAndDeletes(@TempDir Path dir) {
        UUID villager = UUID.randomUUID();
        UUID wolf = UUID.randomUUID();
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot(UUID.randomUUID(), mob(villager, false), mob(wolf, true)));

        ContentsSnapshotIndex.Entry entry = ContentsSnapshotIndex.get(file);
        assertNotNull(entry);
        assertTrue(entry.entityIds().containsAll(List.of(villager, wolf)));
        List<CompoundTag> pets = ContentsSnapshotStore.petsIn(entry);
        assertEquals(1, pets.size());
        assertEquals(wolf, pets.get(0).getUUID("UUID"));
        pets.get(0).putString("CustomName", "changed");
        assertFalse(ContentsSnapshotStore.petsIn(entry).get(0).contains("CustomName"), "handed out as copies");

        ContentsSnapshotWriter.delete(file);
        assertNull(ContentsSnapshotIndex.get(file), "reads as gone at once, before the disk");
    }

    @Test
    @DisplayName("The session ending clears the index")
    void forgetSessionClears(@TempDir Path dir) {
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot(UUID.randomUUID(), mob(UUID.randomUUID(), true)));
        ContentsSnapshotWriter.flush();
        ContentsSnapshotWriter.forgetSession();
        assertNull(ContentsSnapshotIndex.get(file));
    }

    @Test
    @DisplayName("A queued snapshot loads at once, the very object queued (no copy)")
    void queuedIsReadyAtOnce(@TempDir Path dir) {
        Path file = dir.resolve("a.nbt");
        CountDownLatch disk = new CountDownLatch(1);
        ContentsSnapshotWriter.runOnWriterForTests(() -> {
            try {
                disk.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        ContentsEntitySnapshot s = snapshot(UUID.randomUUID(), mob(UUID.randomUUID(), false));
        ContentsSnapshotWriter.write(file, s);
        try {
            ContentsSnapshotReader.Result r = ContentsSnapshotReader.load(file);
            assertEquals(ContentsSnapshotReader.State.READY, r.state());
            assertSame(s, r.snapshot());
        } finally {
            disk.countDown();
        }
    }

    @Test
    @DisplayName("A landed file is loading first, then ready with what was written, then claimed")
    void landedFileLoadsOffThread(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("a.nbt");
        UUID villager = UUID.randomUUID();
        ContentsSnapshotWriter.write(file, snapshot(UUID.randomUUID(), mob(villager, false)));
        assertTrue(ContentsSnapshotWriter.flush());

        CountDownLatch disk = new CountDownLatch(1);
        ContentsSnapshotReader.setReadHook(f -> {
            try {
                disk.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        assertEquals(ContentsSnapshotReader.State.LOADING, ContentsSnapshotReader.load(file).state());
        assertEquals(ContentsSnapshotReader.State.LOADING, ContentsSnapshotReader.load(file).state(), "a slow disk keeps it loading");
        disk.countDown();

        ContentsSnapshotReader.Result r = awaitLoad(file);
        assertEquals(ContentsSnapshotReader.State.READY, r.state());
        assertEquals(villager, r.snapshot().entities().get(0).getUUID("UUID"));
        assertEquals(0, ContentsSnapshotReader.held(), "handed over, not kept");
    }

    @Test
    @DisplayName("A delete queued while a read runs wins: the group reads as absent, never the stale file")
    void deleteDuringReadWins(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("a.nbt");
        ContentsSnapshotWriter.write(file, snapshot(UUID.randomUUID(), mob(UUID.randomUUID(), false)));
        assertTrue(ContentsSnapshotWriter.flush());

        CountDownLatch disk = new CountDownLatch(1);
        ContentsSnapshotReader.setReadHook(f -> {
            try {
                disk.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        assertEquals(ContentsSnapshotReader.State.LOADING, ContentsSnapshotReader.load(file).state());
        ContentsSnapshotWriter.delete(file);
        disk.countDown();
        // Never the stale file. ABSENT while the delete is still queued; LOADING once the writer has
        // already deleted it (a fresh read starts, and finds nothing). Which one depends on timing.
        assertNotEquals(ContentsSnapshotReader.State.READY, ContentsSnapshotReader.load(file).state());

        awaitDisk(() -> ContentsSnapshotWriter.pending(file) == null);
        ContentsSnapshotReader.setReadHook(null);
        assertEquals(ContentsSnapshotReader.State.ABSENT, awaitLoad(file).state(), "and stays absent once deleted");
    }

    @Test
    @DisplayName("No file is absent; a corrupt file is absent and dropped")
    void missingAndCorrupt(@TempDir Path dir) throws Exception {
        assertEquals(ContentsSnapshotReader.State.ABSENT, awaitLoad(dir.resolve("none.nbt")).state());

        Path bad = dir.resolve("bad.nbt");
        Files.writeString(bad, "not nbt");
        assertEquals(ContentsSnapshotReader.State.ABSENT, awaitLoad(bad).state());
        awaitDisk(() -> !Files.exists(bad));
    }

    @Test
    @DisplayName("A finished read nobody claims is dropped after a while")
    void unclaimedReadIsEvicted(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("a.nbt");
        Files.createDirectories(dir);
        NbtIo.writeCompressed(snapshot(UUID.randomUUID(), mob(UUID.randomUUID(), false)).toNbt(), file);
        assertEquals(ContentsSnapshotReader.State.LOADING, ContentsSnapshotReader.load(file).state());
        ContentsSnapshotReader.evictUnclaimed(System.currentTimeMillis());
        assertEquals(1, ContentsSnapshotReader.held(), "kept while fresh");
        // Once the read finishes and sits unclaimed past the limit, it goes.
        awaitDisk(() -> {
            ContentsSnapshotReader.evictUnclaimed(System.currentTimeMillis() + ContentsSnapshotReader.UNCLAIMED_MS + 1_000);
            return ContentsSnapshotReader.held() == 0;
        });
    }
}
