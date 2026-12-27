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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The store's reads and clears against the writer's queue, with the disk held back: a read must see
 * a snapshot that has not landed yet (as a copy), and a clear must hand back every group's pets once,
 * whether its snapshot is queued or on disk, and leave nothing behind.
 */
final class ContentsSnapshotStoreTest {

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
        disk.countDown();
        ContentsSnapshotWriter.flush();
        ContentsSnapshotWriter.forgetSession();
        ContentsSnapshotWriter.resetTimingsForTests();
    }

    private void land() {
        disk.countDown();
        ContentsSnapshotWriter.flush();
    }

    private static ContentsEntitySnapshot snapshot(UUID id, String mobName) {
        CompoundTag mob = new CompoundTag();
        mob.putString("id", "minecraft:wolf");
        mob.putString("CustomName", mobName);
        return new ContentsEntitySnapshot(id, UUID.randomUUID(), 3, 99L, List.of(mob));
    }

    @Test
    @DisplayName("A read before the write lands returns the queued snapshot, as a copy")
    void readServesQueuedCopy(@TempDir Path dim) {
        UUID id = UUID.randomUUID();
        Path file = ContentsSnapshotStore.fileIn(dim, id);
        ContentsSnapshotWriter.write(file, snapshot(id, "Rex"));

        ContentsEntitySnapshot read = ContentsSnapshotStore.readFile(file);
        assertNotNull(read);
        assertEquals("Rex", read.entities().get(0).getString("CustomName"));

        // Whoever got the read may change it (a pet handed on); the queued one must not move.
        read.entities().get(0).putString("CustomName", "Changed");
        assertEquals("Rex", ContentsSnapshotStore.readFile(file).entities().get(0).getString("CustomName"));
    }

    @Test
    @DisplayName("After the write lands the read comes from disk with the same content")
    void readFromDiskAfterLanding(@TempDir Path dim) {
        UUID id = UUID.randomUUID();
        Path file = ContentsSnapshotStore.fileIn(dim, id);
        ContentsSnapshotWriter.write(file, snapshot(id, "Rex"));
        land();

        assertNull(ContentsSnapshotWriter.pending(file));
        ContentsEntitySnapshot read = ContentsSnapshotStore.readFile(file);
        assertNotNull(read);
        assertEquals(id, read.subLevelId());
        assertEquals("Rex", read.entities().get(0).getString("CustomName"));
    }

    @Test
    @DisplayName("A queued delete reads as gone even while the file is still on disk")
    void queuedDeleteReadsAsGone(@TempDir Path dim) {
        UUID id = UUID.randomUUID();
        Path file = ContentsSnapshotStore.fileIn(dim, id);
        ContentsSnapshotWriter.write(file, snapshot(id, "Rex"));
        land();
        stallTheDisk();

        ContentsSnapshotWriter.delete(file);
        assertTrue(Files.exists(file));
        assertNull(ContentsSnapshotStore.readFile(file));
    }

    @Test
    @DisplayName("A corrupt file reads as nothing and is deleted")
    void corruptFileDropped(@TempDir Path dim) throws IOException {
        Path file = ContentsSnapshotStore.fileIn(dim, UUID.randomUUID());
        Files.writeString(file, "not nbt");

        assertNull(ContentsSnapshotStore.readFile(file));
        land();
        assertFalse(Files.exists(file));
    }

    @Test
    @DisplayName("Clear rescues every group once, queued or on disk, and leaves no file or tmp behind")
    void clearRescuesEachOnceAndLeavesNothing(@TempDir Path dim) throws IOException {
        UUID onDisk = UUID.randomUUID();
        UUID queued = UUID.randomUUID();
        UUID both = UUID.randomUUID();
        Files.createDirectories(dim);
        // On disk from a previous session.
        NbtIo.writeCompressed(snapshot(onDisk, "a").toNbt(), ContentsSnapshotStore.fileIn(dim, onDisk));
        NbtIo.writeCompressed(snapshot(both, "old").toNbt(), ContentsSnapshotStore.fileIn(dim, both));
        // Still queued (the disk is held).
        ContentsSnapshotWriter.write(ContentsSnapshotStore.fileIn(dim, queued), snapshot(queued, "b"));
        ContentsSnapshotWriter.write(ContentsSnapshotStore.fileIn(dim, both), snapshot(both, "new"));
        // A crash's half-written file.
        Path strayTmp = ContentsSnapshotWriter.tmpFor(ContentsSnapshotStore.fileIn(dim, UUID.randomUUID()));
        Files.writeString(strayTmp, "half");

        List<UUID> rescued = new ArrayList<>();
        List<String> rescuedNames = new ArrayList<>();
        int cleared = ContentsSnapshotStore.clearDirectory(dim, id -> {
            rescued.add(id);
            rescuedNames.add(ContentsSnapshotStore.readFile(ContentsSnapshotStore.fileIn(dim, id))
                .entities().get(0).getString("CustomName"));
        });

        assertEquals(3, cleared);
        assertEquals(3, rescued.size(), "each group handed back exactly once");
        assertTrue(rescued.containsAll(List.of(onDisk, queued, both)));
        assertTrue(rescuedNames.contains("new"), "the queued snapshot wins over the older file");
        assertFalse(rescuedNames.contains("old"));
        assertFalse(Files.exists(strayTmp));

        land();
        try (var files = Files.list(dim)) {
            assertEquals(List.of(), files.toList(), "the in-flight writes must not land after the clear");
        }
    }

    private static CompoundTag pet(UUID id) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:wolf");
        tag.putUUID("UUID", id);
        tag.putUUID("Owner", new UUID(9, 9));
        return tag;
    }

    @Test
    @DisplayName("Pets that drifted leave the snapshot; the others stay for their owner")
    void removePetsKeepsTheRest(@TempDir Path dim) {
        UUID id = UUID.randomUUID();
        UUID drifted = new UUID(1, 1);
        UUID kept = new UUID(1, 2);
        Path file = ContentsSnapshotStore.fileIn(dim, id);
        ContentsSnapshotWriter.write(file, new ContentsEntitySnapshot(id, null, 3, 99L, List.of(pet(drifted), pet(kept))));

        ContentsSnapshotStore.removePets(file, id, java.util.Set.of(drifted));
        land();
        ContentsEntitySnapshot left = ContentsSnapshotStore.readFile(file);
        assertNotNull(left);
        assertEquals(1, left.entities().size());
        assertEquals(kept, left.entities().get(0).getUUID("UUID"));

        ContentsSnapshotStore.removePets(file, id, java.util.Set.of(kept));
        land();
        assertNull(ContentsSnapshotStore.readFile(file));
    }

    @Test
    @DisplayName("A snapshot none of whose pets drifted is left alone")
    void removePetsLeavesOthersAlone(@TempDir Path dim) {
        UUID id = UUID.randomUUID();
        Path file = ContentsSnapshotStore.fileIn(dim, id);
        ContentsSnapshotWriter.write(file, snapshot(id, "Rex"));
        ContentsSnapshotStore.removePets(file, id, java.util.Set.of(new UUID(1, 1)));
        land();
        assertNotNull(ContentsSnapshotStore.readFile(file));
    }
}
