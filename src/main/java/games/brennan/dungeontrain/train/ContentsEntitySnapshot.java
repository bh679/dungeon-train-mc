package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.sable.PhysicsFreeze;
import games.brennan.dungeontrain.ship.sable.SableEntityCarry;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One carriage group's contents mobs, frozen to NBT while no player is near enough to see them.
 *
 * <h2>Why not reuse {@link PendingContentsEntitySpawn}</h2>
 * That record carries {@code (shipyardOrigin, variant, dims, config, carriageIndex,
 * groupAnchorWorldX)} and rebuilds the carriage's contents from the generation seed. Handing a
 * swept carriage back to it would <b>re-roll</b> the mobs: fresh villager trades, fresh equipment,
 * a fresh loot state. A player who half-looted a carriage, walked away and came back would find a
 * different carriage. So the two are siblings, not one mechanism — the pending record is
 * "generate this carriage", this one is "put back exactly what was here".
 *
 * <h2>Ship space, not world space</h2>
 * Live contents mobs are ordinary <b>world-space</b> entities that Sable re-anchors onto the moving
 * carriage each tick (see {@link TrainStaticContentsCarrier}'s class javadoc). Their world position
 * is therefore meaningless minutes later, once the train has driven on. Each captured entity stores
 * its position converted through {@link ManagedShip#worldToShip}, and restore converts back through
 * {@link ManagedShip#shipToWorld} against the carriage's <i>current</i> pose. That is what makes a
 * mob reappear in the seat it was in rather than stranded where the carriage used to be.
 *
 * <h2>What survives the round trip</h2>
 * Capture goes through {@link Entity#saveAsPassenger}, i.e. the same serialisation vanilla uses to
 * write an entity into a chunk, so inventories, health, attributes, gear, brains, names, custom
 * data and nested passengers all come back untouched. Only {@code Pos} and {@code Motion} are
 * stripped — position because it is re-derived from ship space, motion because a mob restored with
 * a minutes-old velocity lurches on arrival.
 *
 * <p>Villager trades in particular survive because {@code Tags} is preserved, and with it
 * {@code VillagerTrainSpawnEvents.REROLLED_TAG} — the join handler that would otherwise re-roll
 * offers returns early when that tag is present.</p>
 */
public record ContentsEntitySnapshot(
    UUID subLevelId,
    UUID trainId,
    int anchorPIdx,
    long capturedGameTick,
    List<CompoundTag> entities
) {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Captured position in ship space — 3 doubles. Removed from the tag before the entity loads. */
    static final String KEY_SHIP_POS = "DtDespawnShipPos";
    /** Captured yaw, so a restored mob faces the way it did. Removed before load. */
    static final String KEY_SHIP_YROT = "DtDespawnShipYRot";

    /**
     * Where in the world a rested entity stood when its group was released: 3 doubles. Only on
     * entities that are given back to the world if the snapshot is dropped without a restore
     * ({@link #returnsToWorld}, {@link RestedReturns}). Optional, so files without it still read.
     */
    static final String KEY_REST_WORLD_POS = "DtRestWorldPos";

    private static final String NBT_VERSION = "DtSnapshotVersion";
    private static final String NBT_SUB_LEVEL = "SubLevel";
    private static final String NBT_TRAIN_ID = "TrainId";
    private static final String NBT_ANCHOR_PIDX = "AnchorPIdx";
    private static final String NBT_TICK = "Tick";
    private static final String NBT_ENTITIES = "Entities";
    private static final int CURRENT_VERSION = 1;

    /**
     * Sweep one group: enumerate its contents mobs, serialise them, discard the live entities, and
     * write the snapshot to disk.
     *
     * <p><b>Ordering matters.</b> The snapshot is handed to {@link ContentsSnapshotStore#write}
     * <i>before</i> anything is discarded. The store queues the file write off the server thread and
     * serves the queued snapshot to every read until the file lands (holding it in memory if the
     * write fails), so once it accepts, the snapshot is the mobs. If it refuses (the disk is failing
     * or behind) nothing is discarded and the sweep is abandoned — the mobs stay live. The failure
     * mode is "this carriage keeps costing tick time", never "these mobs are gone".</p>
     *
     * @return number of root entities captured, or -1 if the sweep was abandoned (nothing changed)
     */
    public static int captureAndDiscard(ServerLevel level, Trains.Carriage carriage) {
        ManagedShip ship = carriage.ship();
        TrainTransformProvider provider = carriage.provider();
        if (!ship.isResident()) return -1;

        List<Mob> candidates = sweepableMobsAboard(level, ship);
        if (candidates.isEmpty()) {
            // Nothing to hold. Still mark the group despawned so it stops being re-scanned every
            // tick; restore on an absent file is a no-op that just clears the flag again.
            provider.setContentsSnapshotSize(0);
            return 0;
        }

        long captureStarted = System.nanoTime();
        List<CompoundTag> captured = new ArrayList<>(candidates.size());
        List<Entity> roots = new ArrayList<>(candidates.size());
        for (Mob mob : candidates) {
            // A mob riding another swept mob is written as a Passengers entry of its vehicle, so it
            // must not also be captured as a root. A mob riding something we are NOT sweeping (an
            // exempt PlayerMob, a boat a player left) is skipped entirely rather than dismounted —
            // pulling it off its vehicle would be a visible gameplay change for a rare case.
            if (mob.isPassenger()) continue;

            CompoundTag nbt = new CompoundTag();
            if (!mob.saveAsPassenger(nbt)) continue;

            // Position is re-derived from ship space at restore; a stale world Pos would drop the mob
            // where the carriage was minutes ago. Motion goes for the same reason — a mob restored
            // with an old velocity lurches on arrival.
            nbt.remove("Pos");
            nbt.remove("Motion");

            // worldToShip mutates its argument in place, so this must be a fresh vector per entity.
            Vector3d shipPos = ship.worldToShip(new Vector3d(mob.getX(), mob.getY(), mob.getZ()));
            ListTag posTag = new ListTag();
            posTag.add(DoubleTag.valueOf(shipPos.x));
            posTag.add(DoubleTag.valueOf(shipPos.y));
            posTag.add(DoubleTag.valueOf(shipPos.z));
            nbt.put(KEY_SHIP_POS, posTag);
            nbt.putFloat(KEY_SHIP_YROT, mob.getYRot());

            captured.add(nbt);
            roots.add(mob);
        }

        if (captured.isEmpty()) {
            provider.setContentsSnapshotSize(0);
            return 0;
        }

        ContentsEntitySnapshot snapshot = new ContentsEntitySnapshot(
            ship.subLevelId(), provider.getTrainId(), provider.getPIdx(),
            level.getGameTime(), captured);

        long capturedNanos = System.nanoTime();
        if (!ContentsSnapshotStore.write(level, snapshot)) {
            // The disk is failing or behind — leave every entity exactly where it is.
            return -1;
        }
        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug("[despawn] captured pIdx={} entities={} types={} capture={} ms queue={} ms",
                provider.getPIdx(), captured.size(), typeCounts(captured),
                String.format("%.2f", (capturedNanos - captureStarted) / 1_000_000.0),
                String.format("%.2f", (System.nanoTime() - capturedNanos) / 1_000_000.0));
        }

        // Still part of any drifting carriage they stand in, so its uploads must go on carrying them.
        CarriagePets.holdForUploads(ship, roots);

        for (Entity root : roots) {
            // discard(), not kill(): no drops, no death event, no XP, no death report. This is a
            // move, not a death.
            root.getSelfAndPassengers().toList().forEach(Entity::discard);
        }

        provider.setContentsSnapshotSize(captured.size());
        return captured.size();
    }

    /** What kind of thing an entity aboard a carriage is, for {@link #restsWithGroup}. */
    enum RestKind { MOB, VEHICLE, ARMOR_STAND, OTHER }

    /**
     * Pure: whether an entity aboard a carriage group goes into the group's snapshot when the
     * group is released to rest, and comes back with it.
     *
     * <p>The distance sweep only takes template mobs and sitting pets, which is enough behind a
     * lone rider. Between two players far apart on one train the released groups used to ride
     * along loaded, and what stood on them rode too; now the group rests and the train moves on,
     * so anything left in the world is left behind on the track. Mobs of any origin, boats,
     * minecarts and armour stands rest with the group. Dropped items and experience do not (they
     * fall to the track, as they do behind a lone rider), nor do hanging entities and end
     * crystals ({@code TrainStaticContentsCarrier} owns those). A PlayerMob, a Death Note echo
     * and anything a player is riding stay live.</p>
     */
    static boolean restsWithGroup(RestKind kind, String entityTypeId,
                                  java.util.Collection<String> persistentDataKeys, boolean carriesPlayer) {
        if (carriesPlayer || kind == RestKind.OTHER) return false;
        if (ContentsDespawnController.PLAYER_MOB_ID.equals(entityTypeId)) return false;
        if (persistentDataKeys != null) {
            for (String key : persistentDataKeys) {
                if (key.startsWith(ContentsDespawnController.DEATH_NOTE_KEY_PREFIX)) return false;
            }
        }
        return true;
    }

    /**
     * Pure: whether a rested entity goes back into the world when its snapshot is dropped without
     * a restore (the train is wiped at a server start, or its group is torn down for good).
     *
     * <p>Everything the distance sweep would never have taken: a boat, a minecart and what is in
     * it, an armour stand, a mob that is not carriage contents. Before groups rested, those stayed
     * in the world whatever happened to the train, so dropping the snapshot must not delete them.
     * Carriage contents mobs are not given back (a new train must not inherit the old one's), and
     * pets have their own way home ({@link CarriagePets}).</p>
     */
    static boolean returnsToWorld(boolean sweepable, boolean pet) {
        return !sweepable && !pet;
    }

    private static boolean returnsToWorld(Entity entity) {
        return returnsToWorld(
            ContentsDespawnController.isSweepable(
                BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(),
                entity.getTags(), entity.getPersistentData().getAllKeys()),
            CarriagePets.ownerOf(entity) != null);
    }

    private static RestKind restKind(Entity entity) {
        if (entity instanceof Mob) return RestKind.MOB;
        if (entity instanceof net.minecraft.world.entity.vehicle.VehicleEntity) return RestKind.VEHICLE;
        if (entity instanceof net.minecraft.world.entity.decoration.ArmorStand) return RestKind.ARMOR_STAND;
        return RestKind.OTHER;
    }

    /**
     * A group is about to be released to rest: put what stands on it into its snapshot, merged
     * with whatever the distance sweep already holds, so it comes back with the group at its new
     * place ({@link #restore} is carriage-local).
     *
     * <p>Same ordering as {@link #captureAndDiscard}: nothing is discarded until the store has
     * accepted the merged snapshot. A container's items are emptied from the live entity before it
     * goes (a discarded chest minecart drops its contents, and the snapshot already has them).</p>
     *
     * @return {@link #REST_LOADING} when the group's existing snapshot is still being read from
     *         disk: keep the group pinned and ask again next tick. Otherwise how many entities were
     *         captured, 0 when there was nothing to take.
     */
    public static int captureForRest(ServerLevel level, Trains.Carriage carriage) {
        ManagedShip ship = carriage.ship();
        TrainTransformProvider provider = carriage.provider();
        if (!ship.isResident() || !provider.isPlacedSuccessfully()) return 0;
        if (provider.hasPendingContentsEntitySpawns()) return 0; // never had contents live

        boolean alreadySwept = provider.isContentsDespawned();
        if (!alreadySwept) CarriagePets.onCarriageUnloading(level, ship);

        var b = ship.worldAABB();
        AABB box = new AABB(
            b.minX() - 1, b.minY() - 1, b.minZ() - 1,
            b.maxX() + 1, b.maxY() + 2, b.maxZ() + 1);
        UUID subLevelId = ship.subLevelId();
        List<Entity> roots = level.getEntities((Entity) null, box, e -> e.isAlive() && !e.isPassenger()
            && restsWithGroup(restKind(e),
                BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(),
                e.getPersistentData().getAllKeys(),
                e.hasPassenger(p -> p instanceof net.minecraft.world.entity.player.Player))
            && ContentsDespawnController.isAboard(
                e instanceof Mob mob && isCarriedBy(mob, subLevelId),
                e.getX(), e.getY(), e.getZ(),
                b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()));
        if (roots.isEmpty()) return 0;

        List<CompoundTag> merged = new ArrayList<>();
        if (alreadySwept) {
            ContentsSnapshotReader.Result loaded = ContentsSnapshotStore.load(level, subLevelId);
            if (loaded.state() == ContentsSnapshotReader.State.LOADING) return REST_LOADING;
            if (loaded.snapshot() != null) merged.addAll(loaded.snapshot().entities());
        }
        List<Entity> captured = new ArrayList<>(roots.size());
        for (Entity root : roots) {
            CompoundTag nbt = shipLocalNbt(ship, root);
            if (nbt == null) continue;
            if (returnsToWorld(root)) markRestWorldPos(nbt, root.getX(), root.getY(), root.getZ());
            merged.add(nbt);
            captured.add(root);
        }
        if (captured.isEmpty()) return 0;

        ContentsEntitySnapshot snapshot = new ContentsEntitySnapshot(
            subLevelId, provider.getTrainId(), provider.getPIdx(), level.getGameTime(), List.copyOf(merged));
        if (!ContentsSnapshotStore.write(level, snapshot)) return 0; // disk behind: leave them live

        CarriagePets.holdForUploads(ship, captured);
        for (Entity root : captured) {
            for (Entity e : root.getSelfAndPassengers().toList()) {
                if (e instanceof net.minecraft.world.Container container) container.clearContent();
                e.discard();
            }
        }
        provider.setContentsDespawned(true);
        provider.setContentsSnapshotSize(merged.size());
        LOGGER.info("[despawn] rest pIdx={} captured={} types={} held={}",
            provider.getPIdx(), captured.size(), typeCounts(merged.subList(merged.size() - captured.size(), merged.size())),
            merged.size());
        return captured.size();
    }

    /** {@link #captureForRest}'s answer while the group's snapshot is still being read from disk. */
    public static final int REST_LOADING = -1;

    /** Record where in the world a rested entity stood. Mutates {@code nbt}, the caller's fresh tag. */
    static void markRestWorldPos(CompoundTag nbt, double x, double y, double z) {
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(x));
        pos.add(DoubleTag.valueOf(y));
        pos.add(DoubleTag.valueOf(z));
        nbt.put(KEY_REST_WORLD_POS, pos);
    }

    /** Copies of the captured entities that go back to the world if this snapshot is dropped. */
    public List<CompoundTag> worldReturns() {
        List<CompoundTag> out = new ArrayList<>();
        for (CompoundTag tag : entities) {
            if (tag.contains(KEY_REST_WORLD_POS, Tag.TAG_LIST)) out.add(tag.copy());
        }
        return out;
    }

    /** How many captured entities go back to the world if this snapshot is dropped. */
    public int worldReturnCount() {
        int n = 0;
        for (CompoundTag tag : entities) {
            if (tag.contains(KEY_REST_WORLD_POS, Tag.TAG_LIST)) n++;
        }
        return n;
    }

    /** One root entity as snapshot NBT: ship-space position and yaw, no world Pos or Motion. */
    private static CompoundTag shipLocalNbt(ManagedShip ship, Entity entity) {
        CompoundTag nbt = new CompoundTag();
        if (!entity.saveAsPassenger(nbt)) return null;
        nbt.remove("Pos");
        nbt.remove("Motion");
        Vector3d shipPos = ship.worldToShip(new Vector3d(entity.getX(), entity.getY(), entity.getZ()));
        ListTag posTag = new ListTag();
        posTag.add(DoubleTag.valueOf(shipPos.x));
        posTag.add(DoubleTag.valueOf(shipPos.y));
        posTag.add(DoubleTag.valueOf(shipPos.z));
        nbt.put(KEY_SHIP_POS, posTag);
        nbt.putFloat(KEY_SHIP_YROT, entity.getYRot());
        return nbt;
    }

    /** {@link #restore}'s answer while the snapshot file is still being read on the reader thread. */
    public static final int RESTORE_LOADING = -2;

    /**
     * Put a group's mobs back. Returns the number restored, -1 if the restore was deferred and
     * should be retried next tick, or {@link #RESTORE_LOADING} while the snapshot is still being read
     * from disk (also retried next tick, but not a deferral: forcing can't help it).
     *
     * <p><b>Deferred while frozen.</b> A soft-frozen carriage stops advancing its pose
     * ({@code SableManagedShip.applyTickOutput} early-returns). The risk is not the parked pose
     * itself — a parked carriage is <i>drawn</i> at that pose, so a restore against it lands exactly
     * where the carriage appears — but the catch-up window right after an unfreeze, where the pose
     * has not yet been teleported forward and mobs would briefly land behind the carriage. Any
     * carriage close enough to restore is tracked, so the freeze controller (which runs first each
     * tick) unfreezes it eagerly and the pose catches up within a tick or two.</p>
     *
     * @param force restore even if the carriage is still frozen. The caller sets this once a restore
     *              has been deferred for long enough to look stuck: a mob placed at the parked pose
     *              is far better than a mob that never comes back at all.
     */
    public static int restore(ServerLevel level, Trains.Carriage carriage, boolean force) {
        ManagedShip ship = carriage.ship();
        TrainTransformProvider provider = carriage.provider();
        if (!ship.isResident()) return -1;
        // Asked first, so a file still on disk starts loading (off this thread) while the carriage
        // may still be frozen.
        ContentsSnapshotReader.Result loaded = ContentsSnapshotStore.load(level, ship.subLevelId());
        if (!force && ship instanceof SableManagedShip sable && sable.subLevel() != null
            && PhysicsFreeze.isFrozen(sable.subLevel())) {
            return -1;
        }
        if (loaded.state() == ContentsSnapshotReader.State.LOADING) return RESTORE_LOADING;

        ContentsEntitySnapshot snapshot = loaded.snapshot();
        if (snapshot == null) {
            // Empty carriage, or a snapshot that could not be read (the store already dropped it).
            // Either way the group is live again.
            provider.setContentsSnapshotSize(0);
            return 0;
        }

        int restored = 0;
        for (CompoundTag stored : snapshot.entities()) {
            CompoundTag nbt = stored.copy();
            Vec3 world = readShipPos(nbt, ship);
            float yRot = nbt.getFloat(KEY_SHIP_YROT);
            nbt.remove(KEY_SHIP_POS);
            nbt.remove(KEY_SHIP_YROT);
            nbt.remove(KEY_REST_WORLD_POS);

            // Write Pos before loading so the entity is constructed in the destination chunk rather
            // than built somewhere else and moved.
            ListTag posTag = new ListTag();
            posTag.add(DoubleTag.valueOf(world.x));
            posTag.add(DoubleTag.valueOf(world.y));
            posTag.add(DoubleTag.valueOf(world.z));
            nbt.put("Pos", posTag);

            Entity entity = EntityType.loadEntityRecursive(
                games.brennan.dungeontrain.editor.FrozenMobs.prepareForSpawn(nbt, level,
                    net.minecraft.core.BlockPos.containing(world)),
                level, e -> e);
            if (entity == null) {
                LOGGER.warn("[DungeonTrain] Contents-despawn restore: could not load entity id={} for pIdx={}",
                    nbt.getString("id"), snapshot.anchorPIdx());
                continue;
            }
            entity.moveTo(world.x, world.y, world.z, yRot, 0.0f);
            entity.setDeltaMovement(Vec3.ZERO);
            SeatedRiders.seat(entity);

            if (!level.tryAddFreshEntityWithPassengers(entity)) {
                // Rejected because a UUID in the tree is already loaded. Snapshots keep their
                // original UUIDs (so leash / target / owner references survive), which is safe
                // because capture discards the originals — but a duplicate can still appear if the
                // same world was loaded twice or a chunk resurrected a copy. Re-identify and retry
                // once; a mob with a new UUID is far better than a dropped one.
                LOGGER.warn("[DungeonTrain] Contents-despawn restore: {} {} for pIdx={} is already loaded — restoring it under a new UUID",
                    nbt.getString("id"), entity.getUUID(), snapshot.anchorPIdx());
                entity.getSelfAndPassengers().forEach(e -> e.setUUID(UUID.randomUUID()));
                if (!level.tryAddFreshEntityWithPassengers(entity)) {
                    LOGGER.warn("[DungeonTrain] Contents-despawn restore: level rejected entity id={} for pIdx={} — dropped",
                        nbt.getString("id"), snapshot.anchorPIdx());
                    continue;
                }
            }
            // Belt and braces, matching the spawn path: never let a restored mob become eligible for
            // vanilla's own distance despawn.
            if (entity instanceof Mob mob) mob.setPersistenceRequired();
            restored++;
        }

        ContentsSnapshotStore.delete(level, ship.subLevelId());
        for (SharedCarriageRegistry.Instance inst : SharedCarriageRegistry.bySubLevel(ship.subLevelId())) {
            inst.releaseSwept();
        }
        provider.setContentsSnapshotSize(0);
        return restored;
    }

    /**
     * Contents mobs currently aboard {@code ship} that the gate is allowed to sweep.
     *
     * <p>The query AABB is the same inflated {@link ManagedShip#worldAABB} box
     * {@code PhysicsFreezeController.hasLiveEntityAboard} uses; each hit must then actually be
     * aboard ({@link ContentsDespawnController#isAboard}), so a tagged mob that walked off onto the
     * ground beside or under the carriage is left in the world rather than frozen into a snapshot
     * nobody restores. Note this is deliberately <b>not</b>
     * {@link CarriageContentsPlacer#discardEntitiesAt}, which queries a shipyard-coordinate box —
     * correct at placement time, before Sable has re-anchored the entities, and wrong for anything
     * live.</p>
     */
    private static List<Mob> sweepableMobsAboard(ServerLevel level, ManagedShip ship) {
        var b = ship.worldAABB();
        AABB box = new AABB(
            b.minX() - 1, b.minY() - 1, b.minZ() - 1,
            b.maxX() + 1, b.maxY() + 2, b.maxZ() + 1);
        UUID subLevelId = ship.subLevelId();
        // A sitting pet is swept with the carriage wherever it came from, so it stays in its seat
        // across an unload (CarriagePets). Standing pets were sent to their owner just before this.
        return level.getEntitiesOfClass(Mob.class, box, mob -> mob.isAlive()
            && (CarriagePets.isSittingPet(mob) || ContentsDespawnController.isSweepable(
                BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString(),
                mob.getTags(),
                mob.getPersistentData().getAllKeys()))
            && ContentsDespawnController.isAboard(isCarriedBy(mob, subLevelId),
                mob.getX(), mob.getY(), mob.getZ(),
                b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()));
    }

    /** Sable is carrying {@code mob} on the sub-level {@code subLevelId}. */
    private static boolean isCarriedBy(Mob mob, UUID subLevelId) {
        SubLevel carrier = SableEntityCarry.carrier(mob);
        return carrier != null && !carrier.isRemoved() && carrier.getUniqueId().equals(subLevelId);
    }

    private static Vec3 readShipPos(CompoundTag nbt, ManagedShip ship) {
        ListTag pos = nbt.getList(KEY_SHIP_POS, Tag.TAG_DOUBLE);
        Vector3d world = ship.shipToWorld(
            new Vector3d(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)));
        return new Vec3(world.x, world.y, world.z);
    }

    /** {@code minecraft:villager=3, minecraft:wolf=1}, for the debug capture line. */
    private static String typeCounts(List<CompoundTag> captured) {
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        for (CompoundTag tag : captured) counts.merge(tag.getString("id"), 1, Integer::sum);
        return counts.toString();
    }

    /** A copy whose entity tags are independent of this one's. */
    public ContentsEntitySnapshot deepCopy() {
        List<CompoundTag> copies = new ArrayList<>(entities.size());
        for (CompoundTag tag : entities) copies.add(tag.copy());
        return new ContentsEntitySnapshot(subLevelId, trainId, anchorPIdx, capturedGameTick, List.copyOf(copies));
    }

    /** How many of the captured entities have an owner (tamed pets): the only part a restart keeps. */
    public int petCount() {
        int pets = 0;
        for (CompoundTag tag : entities) {
            if (tag.hasUUID(CarriagePets.NBT_OWNER)) pets++;
        }
        return pets;
    }

    public CompoundTag toNbt() {
        CompoundTag tag = new CompoundTag();
        tag.putInt(NBT_VERSION, CURRENT_VERSION);
        tag.putUUID(NBT_SUB_LEVEL, subLevelId);
        if (trainId != null) tag.putUUID(NBT_TRAIN_ID, trainId);
        tag.putInt(NBT_ANCHOR_PIDX, anchorPIdx);
        tag.putLong(NBT_TICK, capturedGameTick);
        ListTag list = new ListTag();
        list.addAll(entities);
        tag.put(NBT_ENTITIES, list);
        return tag;
    }

    /**
     * Parse a snapshot file. Throws on a version we do not understand rather than guessing — the
     * store catches it, drops the file and treats the group as having nothing held, which is the
     * safe direction (an empty carriage, not duplicated or mangled mobs).
     */
    public static ContentsEntitySnapshot fromNbt(CompoundTag tag) {
        int version = tag.getInt(NBT_VERSION);
        if (version != CURRENT_VERSION) {
            throw new IllegalArgumentException("unsupported contents-despawn snapshot version " + version);
        }
        ListTag list = tag.getList(NBT_ENTITIES, Tag.TAG_COMPOUND);
        List<CompoundTag> entities = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            entities.add(list.getCompound(i));
        }
        return new ContentsEntitySnapshot(
            tag.getUUID(NBT_SUB_LEVEL),
            tag.hasUUID(NBT_TRAIN_ID) ? tag.getUUID(NBT_TRAIN_ID) : null,
            tag.getInt(NBT_ANCHOR_PIDX),
            tag.getLong(NBT_TICK),
            List.copyOf(entities));
    }
}
