package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.ship.sable.SableHoldingIndex;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a player left on a resting carriage group is never deleted with the group's snapshot: it is
 * marked at rest, kept through a server stop and a restart, handed back when the snapshot is dropped,
 * and a group that fails to reload is waited for before it is rebuilt.
 */
final class RestedReturnsTest {

    @BeforeEach
    void quietWriter() {
        ContentsSnapshotWriter.setTimingsForTests(600_000L, 600_000L, 60_000L, 3);
        SableHoldingIndex.clear();
    }

    @AfterEach
    void reset() {
        ContentsSnapshotWriter.flush();
        ContentsSnapshotWriter.forgetSession();
        ContentsSnapshotWriter.resetTimingsForTests();
        SableHoldingIndex.clear();
    }

    private static CompoundTag entity(String id) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putUUID("UUID", UUID.randomUUID());
        return tag;
    }

    private static CompoundTag rested(String id, double x, double y, double z) {
        CompoundTag tag = entity(id);
        ContentsEntitySnapshot.markRestWorldPos(tag, x, y, z);
        return tag;
    }

    private static CompoundTag pet(String id, UUID owner) {
        CompoundTag tag = entity(id);
        tag.putUUID(CarriagePets.NBT_OWNER, owner);
        return tag;
    }

    private static ContentsEntitySnapshot snapshot(UUID id, CompoundTag... entities) {
        return new ContentsEntitySnapshot(id, UUID.randomUUID(), 3, 99L, List.of(entities));
    }

    // ---- what is marked ----

    @Test
    @DisplayName("Only what the distance sweep never took, and is nobody's pet, goes back to the world")
    void markingRule() {
        assertTrue(ContentsEntitySnapshot.returnsToWorld(false, false), "boat, minecart, stand, stray mob");
        assertFalse(ContentsEntitySnapshot.returnsToWorld(true, false), "carriage contents mob: goes with the old train");
        assertFalse(ContentsEntitySnapshot.returnsToWorld(false, true), "pet: has its own way home");
        assertFalse(ContentsEntitySnapshot.returnsToWorld(true, true));
    }

    @Test
    @DisplayName("A snapshot lists its marked entities as copies and survives the NBT round trip")
    void roundTrip() {
        UUID id = UUID.randomUUID();
        CompoundTag cart = rested("minecraft:chest_minecart", 100.5, 70.0, -3.25);
        ContentsEntitySnapshot snap = snapshot(id, entity("minecraft:villager"), cart);

        ContentsEntitySnapshot read = ContentsEntitySnapshot.fromNbt(snap.toNbt());
        assertEquals(1, read.worldReturnCount());
        List<CompoundTag> returns = read.worldReturns();
        assertEquals("minecraft:chest_minecart", returns.get(0).getString("id"));
        assertEquals(new Vec3(100.5, 70.0, -3.25), RestedReturns.worldPos(returns.get(0)));

        returns.get(0).putString("id", "changed");
        assertEquals("minecraft:chest_minecart", read.worldReturns().get(0).getString("id"), "handed out as copies");
    }

    @Test
    @DisplayName("A snapshot from before the key existed still reads, with nothing to give back")
    void oldFilesStillRead() {
        ContentsEntitySnapshot old = snapshot(UUID.randomUUID(), entity("minecraft:villager"), entity("minecraft:boat"));
        ContentsEntitySnapshot read = ContentsEntitySnapshot.fromNbt(old.toNbt());
        assertEquals(2, read.entities().size());
        assertEquals(0, read.worldReturnCount());
        assertTrue(read.worldReturns().isEmpty());
        assertNull(RestedReturns.worldPos(read.entities().get(1)));
    }

    // ---- the NBT an entity is put back from ----

    @Test
    @DisplayName("The world NBT has the rest position, none of the snapshot's keys and no carriage anchor")
    void worldNbt() {
        CompoundTag stand = rested("minecraft:armor_stand", 8.0, 64.0, 2.0);
        stand.put(ContentsEntitySnapshot.KEY_SHIP_POS, new net.minecraft.nbt.ListTag());
        stand.putFloat(ContentsEntitySnapshot.KEY_SHIP_YROT, 90.0f);
        stand.putString("CustomName", "kept");
        CompoundTag data = new CompoundTag();
        data.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_X, 1.0);
        data.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Y, 2.0);
        data.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Z, 3.0);
        data.putBoolean("Other", true);
        stand.put("NeoForgeData", data);

        CompoundTag out = RestedReturns.worldNbt(stand, new Vec3(8.0, 64.0, 2.0));
        assertFalse(out.contains(ContentsEntitySnapshot.KEY_REST_WORLD_POS));
        assertFalse(out.contains(ContentsEntitySnapshot.KEY_SHIP_POS));
        assertFalse(out.contains(ContentsEntitySnapshot.KEY_SHIP_YROT));
        assertEquals(8.0, out.getList("Pos", Tag.TAG_DOUBLE).getDouble(0));
        assertEquals(64.0, out.getList("Pos", Tag.TAG_DOUBLE).getDouble(1));
        assertEquals(2.0, out.getList("Pos", Tag.TAG_DOUBLE).getDouble(2));
        assertEquals("kept", out.getString("CustomName"));
        assertEquals(stand.getUUID("UUID"), out.getUUID("UUID"), "same UUID, so a second copy is refused");
        CompoundTag outData = out.getCompound("NeoForgeData");
        assertFalse(outData.contains(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_X));
        assertFalse(outData.contains(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Y));
        assertFalse(outData.contains(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Z));
        assertTrue(outData.getBoolean("Other"));
        assertTrue(stand.contains(ContentsEntitySnapshot.KEY_REST_WORLD_POS), "the stored tag is not changed");
    }

    @Test
    @DisplayName("A broken rest position is no position")
    void brokenPosition() {
        CompoundTag tag = entity("minecraft:boat");
        assertNull(RestedReturns.worldPos(tag));
        ContentsEntitySnapshot.markRestWorldPos(tag, Double.NaN, 1, 2);
        assertNull(RestedReturns.worldPos(tag));
    }

    // ---- clean stop, restart, crash ----

    @Test
    @DisplayName("Server stop: a queued snapshot with a rested minecart is written, not deleted")
    void cleanStopKeepsMarkedSnapshots(@TempDir Path dim) {
        UUID marked = UUID.randomUUID();
        UUID plain = UUID.randomUUID();
        Path markedFile = ContentsSnapshotStore.fileIn(dim, marked);
        Path plainFile = ContentsSnapshotStore.fileIn(dim, plain);
        // Hold the writer, or a fast disk lands the plain file before the stop looks at the queue. The
        // flush first reads its clock after the stop has dropped what it does not need: let go there.
        CountDownLatch disk = new CountDownLatch(1);
        ContentsSnapshotWriter.setFlushClockForTests(() -> {
            disk.countDown();
            return System.currentTimeMillis();
        });
        ContentsSnapshotWriter.runOnWriterForTests(() -> {
            try {
                disk.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        ContentsSnapshotWriter.write(markedFile, snapshot(marked, rested("minecraft:chest_minecart", 1, 2, 3)));
        ContentsSnapshotWriter.write(plainFile, snapshot(plain, entity("minecraft:villager")));

        try {
            ContentsSnapshotStore.flushOnServerStopped();
        } finally {
            disk.countDown();
        }

        assertTrue(Files.exists(markedFile), "the next start gives the minecart back from this file");
        assertFalse(Files.exists(plainFile));
    }

    @Test
    @DisplayName("Restart or crash: the next session reads what to give back from the file on disk")
    void nextSessionReadsFromDisk(@TempDir Path dim) {
        UUID id = UUID.randomUUID();
        Path file = ContentsSnapshotStore.fileIn(dim, id);
        CompoundTag cart = rested("minecraft:chest_minecart", 40.0, 65.0, 0.5);
        cart.putString("Items", "five diamonds");
        ContentsSnapshotWriter.write(file, snapshot(id, entity("minecraft:zombie"), cart));
        ContentsSnapshotWriter.flush();
        // The session ends here (a stop, or a crash after the file landed): memory is gone.
        ContentsSnapshotWriter.forgetSession();
        assertNull(ContentsSnapshotIndex.get(file));

        ContentsSnapshotIndex.Entry entry = ContentsSnapshotStore.entryIncludingDisk(file);
        assertNotNull(entry);
        List<CompoundTag> returns = ContentsSnapshotStore.worldReturnsIn(entry);
        assertEquals(1, returns.size(), "the zombie goes with the old train");
        assertEquals("five diamonds", returns.get(0).getString("Items"));
        assertEquals(new Vec3(40.0, 65.0, 0.5), RestedReturns.worldPos(returns.get(0)));
    }

    @Test
    @DisplayName("The wipe hands each group over once, queued or on disk, and a second wipe finds nothing")
    void wipeHandsOverOnce(@TempDir Path dim) {
        UUID onDisk = UUID.randomUUID();
        UUID queued = UUID.randomUUID();
        ContentsSnapshotWriter.write(ContentsSnapshotStore.fileIn(dim, onDisk),
            snapshot(onDisk, rested("minecraft:boat", 1, 2, 3)));
        ContentsSnapshotWriter.flush();
        ContentsSnapshotWriter.forgetSession();
        ContentsSnapshotWriter.write(ContentsSnapshotStore.fileIn(dim, queued),
            snapshot(queued, rested("minecraft:armor_stand", 4, 5, 6)));

        List<String> given = new ArrayList<>();
        java.util.function.Consumer<UUID> rescue = id -> ContentsSnapshotStore
            .worldReturnsIn(ContentsSnapshotStore.entryIncludingDisk(ContentsSnapshotStore.fileIn(dim, id)))
            .forEach(tag -> given.add(tag.getString("id")));

        assertEquals(2, ContentsSnapshotStore.clearDirectory(dim, rescue));
        assertEquals(Set.of("minecraft:boat", "minecraft:armor_stand"), Set.copyOf(given));
        assertEquals(2, given.size());

        // The bootstrap wipe is followed by the despawn controller's prune: nothing twice.
        ContentsSnapshotStore.clearDirectory(dim, rescue);
        assertEquals(2, given.size());
        ContentsSnapshotWriter.flush();
        assertFalse(Files.exists(ContentsSnapshotStore.fileIn(dim, onDisk)));
        assertFalse(Files.exists(ContentsSnapshotStore.fileIn(dim, queued)));
    }

    @Test
    @DisplayName("Taking a drifted pet out of a snapshot keeps what goes back to the world")
    void removePetsKeepsReturns(@TempDir Path dim) {
        UUID id = UUID.randomUUID();
        Path file = ContentsSnapshotStore.fileIn(dim, id);
        CompoundTag wolf = pet("minecraft:wolf", UUID.randomUUID());
        ContentsSnapshotWriter.write(file, snapshot(id, wolf, rested("minecraft:chest_minecart", 1, 2, 3)));

        assertEquals(1, ContentsSnapshotStore.removePets(file, id, Set.of(wolf.getUUID("UUID"))));

        ContentsSnapshotIndex.Entry entry = ContentsSnapshotIndex.get(file);
        assertNotNull(entry, "still a snapshot: the minecart is in it");
        assertTrue(entry.pets().isEmpty());
        assertEquals(1, entry.worldReturns().size());
    }

    // ---- a group that will not reload ----

    @Test
    @DisplayName("A failing in-window reload is asked 6 times over a minute before the claim is dropped")
    void failedReloadIsWaitedFor() {
        UUID group = UUID.randomUUID();
        SableHoldingIndex.filed(group, new ChunkPos(3, 0));
        TrainCarriageAppender.RangeAsk ask = null;
        List<Long> askedAt = new ArrayList<>();
        long gaveUpAt = -1;
        for (long now = 0; now <= 2_000 && gaveUpAt < 0; now++) {
            boolean held = SableHoldingIndex.contains(group);
            if (TrainCarriageAppender.decideRangeAction(held, false, ask, now) != TrainCarriageAppender.RangeAction.ASK) continue;
            ask = (ask == null ? TrainCarriageAppender.RangeAsk.NONE : ask).asked(now);
            askedAt.add(now);
            SableHoldingIndex.recordFailure(group); // every reload fails
            if (!SableHoldingIndex.contains(group)) gaveUpAt = now;
        }
        assertEquals(List.of(0L, 40L, 120L, 280L, 600L, 1200L), askedAt, "the whole back-off is used");
        assertEquals(1200L, gaveUpAt, "a minute, not six seconds");
        assertEquals(6, SableHoldingIndex.MAX_RECOVERY_ATTEMPTS);
    }

    @Test
    @DisplayName("Once the claim is dropped the group is reaped only after the grace wait")
    void reapAfterGiveUp() {
        TrainCarriageAppender.RangeAsk ask = TrainCarriageAppender.RangeAsk.NONE.asked(1200L);
        assertEquals(TrainCarriageAppender.RangeAction.MARK_GONE,
            TrainCarriageAppender.decideRangeAction(false, false, ask, 1201L));
        ask = ask.gone(1201L);
        assertEquals(TrainCarriageAppender.RangeAction.WAIT,
            TrainCarriageAppender.decideRangeAction(false, false, ask, 1201L + TrainCarriageAppender.RANGE_REAP_GRACE_TICKS - 1));
        assertEquals(TrainCarriageAppender.RangeAction.REAP,
            TrainCarriageAppender.decideRangeAction(false, false, ask, 1201L + TrainCarriageAppender.RANGE_REAP_GRACE_TICKS));
    }

    // ---- budget ----

    @Test
    @DisplayName("At most two groups with entities aboard are put to rest in one tick")
    void restBudget() {
        assertTrue(TrainCarriageAppender.mayRestMore(0));
        assertTrue(TrainCarriageAppender.mayRestMore(1));
        assertFalse(TrainCarriageAppender.mayRestMore(2));
        assertFalse(TrainCarriageAppender.mayRestMore(3));
    }
}
