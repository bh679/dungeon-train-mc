package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * On-disk home for {@link ContentsEntitySnapshot} blobs — the mobs of a carriage group that the
 * distance gate has swept out of the level while no player is nearby.
 *
 * <h2>Why disk rather than the provider</h2>
 * The snapshot could live in a field on {@link TrainTransformProvider} beside
 * {@code pendingContentsEntitySpawns}. It does not, because the whole point of the sweep is that a
 * long train stops costing anything per carriage — holding every abandoned carriage's mob NBT in the
 * Java heap would trade a tick cost for a memory cost that grows with exactly the same term
 * (train length × mobs per carriage). Writing the blob out keeps the resident cost O(1).
 *
 * <h2>Layout</h2>
 * {@code <world_save>/dungeontrain/contents-despawn/<namespace>__<path>/<subLevelUuid>.nbt}. The dim
 * segment is sanitised the same way {@link CarriagePersistenceStore} does it — colons are reserved
 * on Windows.
 *
 * <h2>Why the key is the sub-level UUID</h2>
 * One carriage group is one Sable sub-level is one {@link TrainTransformProvider} is one snapshot,
 * so {@link games.brennan.dungeontrain.ship.ManagedShip#subLevelId()} is the natural identity. It is
 * also the <i>safe</i> identity: a rolling-window slot that gets recycled is assembled as a brand new
 * sub-level with a brand new UUID, so a stale snapshot can never be picked up by the carriage that
 * later occupies the same shipyard coordinates. Keying on {@code (trainId, pIdx)} would have exactly
 * that collision. {@code anchorPIdx} and {@code trainId} still ride <i>inside</i> the file for
 * diagnostics.
 *
 * <h2>Lifecycle</h2>
 * Written by {@link ContentsEntitySnapshot#captureAndDiscard}; deleted on successful restore, on
 * group cull (from {@code TrainCarriageAppender}'s unregister branch), and wholesale by
 * {@link #clear} from {@code TrainAssembler.deleteExistingTrains} beside
 * {@link CarriagePersistenceStore#clear}. {@link #pruneStaleFromPreviousSession} reclaims anything a
 * hard crash left behind.
 *
 * <p><b>Disk work is off the server thread.</b> Writes and deletes are queued on
 * {@link ContentsSnapshotWriter}; until a write lands, the queued snapshot is what {@link #load}
 * returns. Reads during play never touch the disk on the server thread either: what a snapshot
 * holds is kept in memory ({@link ContentsSnapshotIndex}), and a restore loads the file on a reader
 * thread ({@link #load}). The server stopping flushes the queue ({@link #flushOnServerStopped}).</p>
 *
 * <p><b>What a restart keeps.</b> After a server restart no kinematic driver exists, so
 * {@code TrainBootstrapEvents} rebuilds the train from scratch and the bootstrap wipe empties this
 * directory. The carriage contents mobs in these files go with the old train. Two things do not:
 * pets go to their owner ({@link CarriagePets#rescuePets}), and what a player left on a resting
 * group (boats, minecarts and their contents, armour stands) goes back into the world where the
 * group rested ({@link RestedReturns}). The same hand-back runs when one group is torn down for
 * good.</p>
 */
public final class ContentsSnapshotStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SUBDIR = "dungeontrain/contents-despawn";
    private static final String EXT = ".nbt";

    /** Dev builds: fake write delay, set by {@code /dungeontrain debug contentsdespawn disk slow <ms>}. */
    static final String DEV_WRITE_DELAY_PROPERTY = "dungeontrain.snapshotWriteDelayMs";
    /** Dev builds: every write fails, set by {@code /dungeontrain debug contentsdespawn disk fail}. */
    static final String DEV_WRITE_FAIL_PROPERTY = "dungeontrain.snapshotWriteFail";

    private ContentsSnapshotStore() {}

    /** Dev builds: fake a slow ({@code delayMs}) or failing disk under the writer. The debug command's seam. */
    public static void setDevDisk(int delayMs, boolean fail) {
        System.setProperty(DEV_WRITE_DELAY_PROPERTY, Integer.toString(Math.max(0, delayMs)));
        System.setProperty(DEV_WRITE_FAIL_PROPERTY, Boolean.toString(fail));
        // Reads are slowed too (never failed: a failed read drops the snapshot, which would lose mobs).
        ContentsSnapshotReader.setReadHook(delayMs <= 0 ? null : file -> {
            try {
                Thread.sleep(Long.getLong(DEV_WRITE_DELAY_PROPERTY, 0L));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        ContentsSnapshotWriter.setDiskHook(delayMs <= 0 && !fail ? null : file -> {
            long delay = Long.getLong(DEV_WRITE_DELAY_PROPERTY, 0L);
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (Boolean.getBoolean(DEV_WRITE_FAIL_PROPERTY)) {
                throw new IOException("forced by /dungeontrain debug contentsdespawn disk fail");
            }
        });
    }

    private static Path dimDirectory(ServerLevel level) {
        Path worldRoot = level.getServer().getWorldPath(LevelResource.ROOT);
        ResourceLocation dim = level.dimension().location();
        String dimSeg = dim.getNamespace() + "__" + dim.getPath();
        return worldRoot.resolve(SUBDIR).resolve(dimSeg);
    }

    private static Path fileFor(ServerLevel level, UUID subLevelId) {
        return fileIn(dimDirectory(level), subLevelId);
    }

    /**
     * Persist one group's snapshot, off the server thread.
     *
     * <p>The snapshot is queued on {@link ContentsSnapshotWriter} and is readable through
     * {@link #load} and {@link #holds} from this moment on, so the caller may discard the live entities as soon as this
     * returns {@code true}. A write that later fails is held in memory, not dropped: there is no
     * regeneration path for a swept mob's state, so the degraded mode must be "the mobs are held
     * until a player comes back", never "the mobs are gone".</p>
     *
     * <p>Returns {@code false}, and queues nothing, while the disk is failing or behind
     * ({@link #hasBacklog}). The caller then abandons the sweep and the mobs stay live, which is
     * the old degraded mode and keeps memory bounded on a bad disk.</p>
     */
    public static boolean write(ServerLevel level, ContentsEntitySnapshot snapshot) {
        if (ContentsSnapshotWriter.hasBacklog()) return false;
        ContentsSnapshotWriter.write(fileFor(level, snapshot.subLevelId()), snapshot);
        return true;
    }

    /** The disk is failing or behind on snapshot writes; new sweeps should wait. */
    public static boolean hasBacklog() {
        return ContentsSnapshotWriter.hasBacklog();
    }

    /**
     * A group's snapshot for {@link ContentsEntitySnapshot#restore}, without reading the disk on this
     * thread: ready (queued, or read already), absent, or loading (ask again next tick). See
     * {@link ContentsSnapshotReader}.
     */
    static ContentsSnapshotReader.Result load(ServerLevel level, UUID subLevelId) {
        return ContentsSnapshotReader.load(fileFor(level, subLevelId));
    }

    /**
     * Whether this session's snapshot of the group holds the entity {@code entityId}. From memory
     * ({@link ContentsSnapshotIndex}), never the disk: false when the group has no snapshot.
     */
    public static boolean holds(ServerLevel level, UUID subLevelId, UUID entityId) {
        ContentsSnapshotIndex.Entry entry = ContentsSnapshotIndex.get(fileFor(level, subLevelId));
        return entry != null && entry.entityIds().contains(entityId);
    }

    /** Copies of the pets in this session's snapshot of the group, from memory; empty when it has none. */
    public static java.util.List<CompoundTag> pets(ServerLevel level, UUID subLevelId) {
        return petsIn(ContentsSnapshotIndex.get(fileFor(level, subLevelId)));
    }

    static java.util.List<CompoundTag> petsIn(ContentsSnapshotIndex.Entry entry) {
        if (entry == null) return java.util.List.of();
        java.util.List<CompoundTag> copies = new java.util.ArrayList<>(entry.pets().size());
        for (CompoundTag pet : entry.pets()) copies.add(pet.copy());
        return copies;
    }

    /**
     * Copies of what goes back to the world if this session's snapshot of the group is dropped
     * unrestored ({@link RestedReturns}), from memory; empty when it has none.
     */
    public static java.util.List<CompoundTag> worldReturns(ServerLevel level, UUID subLevelId) {
        return worldReturnsIn(ContentsSnapshotIndex.get(fileFor(level, subLevelId)));
    }

    static java.util.List<CompoundTag> worldReturnsIn(ContentsSnapshotIndex.Entry entry) {
        if (entry == null) return java.util.List.of();
        java.util.List<CompoundTag> copies = new java.util.ArrayList<>(entry.worldReturns().size());
        for (CompoundTag tag : entry.worldReturns()) copies.add(tag.copy());
        return copies;
    }

    /**
     * What a group's snapshot holds, read from the disk when this session has no entry for it; null
     * when there is no snapshot. For the bootstrap wipe only ({@link #clear}), whose files a previous
     * session wrote.
     */
    static ContentsSnapshotIndex.Entry entryIncludingDisk(Path file) {
        ContentsSnapshotIndex.Entry entry = ContentsSnapshotIndex.get(file);
        if (entry != null) return entry;
        ContentsEntitySnapshot snapshot = readFile(file);
        return snapshot == null ? null : ContentsSnapshotIndex.entryFor(snapshot);
    }

    /** A synchronous read on a path: the queue first, then the disk. Bootstrap wipe and tests only. */
    static ContentsEntitySnapshot readFile(Path file) {
        ContentsSnapshotWriter.Queued queued = ContentsSnapshotWriter.pending(file);
        if (queued != null) {
            return queued.isDelete() ? null : queued.snapshot().deepCopy();
        }
        return ContentsSnapshotReader.readNow(file);
    }

    /**
     * Remove a group's snapshot. Reads as gone at once; the file goes off-thread. Queued even when
     * there may be nothing there, so no disk check runs on the server thread.
     */
    public static void delete(ServerLevel level, UUID subLevelId) {
        ContentsSnapshotWriter.delete(fileFor(level, subLevelId));
    }

    /**
     * Take the pets in {@code gone} out of a group's snapshot: they have left with their drifting
     * carriage. For a group that is going away only (server stopping, train wipe), because what stays
     * behind is just its other pets and what goes back to the world ({@link RestedReturns}), the
     * parts that outlive the group.
     *
     * @return how many were taken out
     */
    public static int removePets(ServerLevel level, UUID subLevelId, Set<UUID> gone) {
        return removePets(fileFor(level, subLevelId), subLevelId, gone);
    }

    /** {@link #removePets(ServerLevel, UUID, Set)}'s core, on a path. */
    static int removePets(Path file, UUID subLevelId, Set<UUID> gone) {
        ContentsSnapshotIndex.Entry entry = ContentsSnapshotIndex.get(file);
        java.util.List<CompoundTag> pets = petsIn(entry);
        java.util.List<CompoundTag> left = new java.util.ArrayList<>(pets.stream()
            .filter(pet -> !CarriagePets.leftWithCarriage(pet, gone)).toList());
        int removed = pets.size() - left.size();
        if (removed == 0) return 0;
        left.addAll(worldReturnsIn(entry));
        if (left.isEmpty()) {
            ContentsSnapshotWriter.delete(file);
        } else {
            ContentsSnapshotWriter.write(file,
                new ContentsEntitySnapshot(subLevelId, null, 0, 0L, java.util.List.copyOf(left)));
        }
        return removed;
    }

    /**
     * Get every queued pet, and everything that goes back to the world, onto the disk, then forget
     * the queue. For the server stopping only: the next start empties this folder and hands back the
     * pets and the rested boats, minecarts and stands frozen in these files, so a queued snapshot
     * with neither in it is deleted instead of written. The rest are waited for however slow
     * the disk is ({@link ContentsSnapshotWriter#flush}); anything that still cannot be written is
     * logged as an error.
     */
    public static void flushOnServerStopped() {
        int dropped = ContentsSnapshotWriter.dropPetlessWrites();
        if (dropped > 0) {
            LOGGER.info("[DungeonTrain] Server stopping: {} queued contents-despawn snapshots hold nothing to hand back; deleting them instead", dropped);
        }
        ContentsSnapshotWriter.flush();
        ContentsSnapshotWriter.forgetSession();
    }

    /**
     * Delete every snapshot for this level. Called from
     * {@code TrainAssembler.deleteExistingTrains} beside {@link CarriagePersistenceStore#clear} so a
     * fresh train — including the one the bootstrap builds on every server start — never inherits a
     * previous train's swept mobs. Pets go to their owner first, and what a player left on a resting
     * group goes back into the world ({@link RestedReturns}).
     */
    public static void clear(ServerLevel level) {
        Path dim = dimDirectory(level);
        int cleared = clearDirectory(dim, id -> {
            ContentsSnapshotIndex.Entry entry = entryIncludingDisk(fileIn(dim, id));
            CarriagePets.rescuePets(level, petsIn(entry), Set.of());
            RestedReturns.giveBack(level, worldReturnsIn(entry), "train wiped");
        });
        if (cleared > 0) {
            LOGGER.info("[DungeonTrain] Cleared {} contents-despawn snapshots under {}", cleared, dim);
        }
    }

    /**
     * {@link #clear}'s core, on a path. {@code rescue} runs once per group with a snapshot (queued or
     * on disk) while it can still be read; then every one is deleted through the writer's queue, so a
     * write still in flight cannot land after its delete.
     *
     * @return number of groups cleared
     */
    static int clearDirectory(Path dim, java.util.function.Consumer<UUID> rescue) {
        Set<UUID> ids = snapshotIds(dim);
        for (UUID id : ids) rescue.accept(id);
        for (UUID id : ids) ContentsSnapshotWriter.delete(dim.resolve(id + EXT));
        deleteStrayTmpFiles(dim);
        return ids.size();
    }

    /** The snapshot file for {@code subLevelId} under {@code dim}. */
    static Path fileIn(Path dim, UUID subLevelId) {
        return dim.resolve(subLevelId + EXT);
    }

    /**
     * Reclaim files left behind by a hard crash. Called once per level, from the despawn
     * controller's first reconcile — the point at which no snapshot from <i>this</i> session can
     * exist yet, so everything on disk is by definition stale and a blanket {@link #clear} is
     * provably safe.
     *
     * <p>Deliberately not "delete anything whose sub-level is not in {@code Shipyard.findAll()}":
     * {@code findAll} omits sub-levels that have been culled to holding, and a held group's snapshot
     * must survive until the group either resolves or is genuinely deleted.</p>
     */
    public static void pruneStaleFromPreviousSession(ServerLevel level) {
        clear(level);
    }

    /** Every group with a snapshot under {@code dim}: queued writes and files on disk, each once. */
    private static Set<UUID> snapshotIds(Path dim) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (Path queued : ContentsSnapshotWriter.pendingWritesIn(dim)) addId(ids, queued);
        if (Files.isDirectory(dim)) {
            try (Stream<Path> files = Files.list(dim)) {
                files.forEach(file -> addId(ids, file));
            } catch (IOException e) {
                LOGGER.warn("[DungeonTrain] Failed to list contents-despawn dir {}: {}", dim, e.toString());
            }
        }
        return ids;
    }

    private static void addId(Set<UUID> ids, Path file) {
        String name = file.getFileName().toString();
        if (!name.endsWith(EXT)) return;
        try {
            ids.add(UUID.fromString(name.substring(0, name.length() - EXT.length())));
        } catch (IllegalArgumentException notASnapshot) {
            // Not one of ours.
        }
    }

    /** {@code .tmp} files a crash left mid-write. Ones the writer still owns are re-deleted by its queue. */
    private static void deleteStrayTmpFiles(Path dim) {
        if (!Files.isDirectory(dim)) return;
        try (Stream<Path> files = Files.list(dim)) {
            for (Path file : files.toList()) {
                if (!file.getFileName().toString().endsWith(EXT + ContentsSnapshotWriter.TMP_SUFFIX)) continue;
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ignore) {
                    // The next clear retries.
                }
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Failed to list contents-despawn dir {}: {}", dim, e.toString());
        }
    }
}
