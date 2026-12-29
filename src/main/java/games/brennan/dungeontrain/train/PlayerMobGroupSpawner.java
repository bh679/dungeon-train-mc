package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.compat.vista.PlayerMobTvHat;
import games.brennan.dungeontrain.difficulty.DifficultyApplier;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.train.CarriagePlacer.CarriageType;
import games.brennan.dungeontrain.trainperks.PlayerMobPerks;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.playermob.compat.TrainConfinement;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Spawns a PlayerMob (bundled sibling mod "playermob", entity
 * {@code playermob:player_mob}) on a freshly-settled carriage group.
 *
 * <p>Invoked once per group from
 * {@link TrainCarriageAppender#firePendingContentsEntitySpawns}, gated by a
 * 1-in-N roll. The rate is this world's override
 * ({@link games.brennan.dungeontrain.world.DungeonTrainWorldData#getEffectivePlayerMobSpawnOneIn})
 * if set in-game, else the global default
 * ({@link games.brennan.dungeontrain.config.DungeonTrainCommonConfig}, default 10 — about one
 * in ten; set to 1 for a PlayerMob on every group). The mob is placed
 * at the interior floor-centre of a random enclosed carriage in the group, in
 * shipyard coordinates — Sable binds it to the moving carriage at
 * {@code addFreshEntity} time, exactly like editor-placed carriage contents.</p>
 *
 * <p>Two deliberate departures from
 * {@link CarriageContentsPlacer#spawnVariantMob} (which preserves an editor
 * template's exact NBT):</p>
 * <ul>
 *   <li>We call {@code Mob#finalizeSpawn} — {@code PlayerMobEntity} rolls its
 *       personality, skin, and door behaviour there. Without it every mob would
 *       share the default look and a neutral disposition.</li>
 *   <li>We stamp the {@link CarriageContentsPlacer#contentsTagFor} tag so the
 *       train's kill-ahead sweep in {@code TrainTickEvents} spares the mob —
 *       untagged entities near the train are {@code discard()}ed within a tick.
 *       The tag also opts the mob into the existing carriage-entity handlers
 *       (difficulty gear, diagnostics), consistent with other on-train mobs.</li>
 * </ul>
 *
 * <p><b>Portal groups are skipped outright</b>
 * ({@link games.brennan.dungeontrain.portal.PortalCarriageSelection#isPortalGroup}). A group that won
 * a portal is entry corridor, sealed cart, exit corridor — the cart between the corridors is
 * unreachable by design, so a mob placed there would tick forever where nobody can ever meet it, and
 * the corridors are twinned copies that must match block-for-block rather than rooms to stand in.
 * Nothing filters this out on its own: {@code TrainAssembler.spawnGroup} stashes a pending record for
 * every non-relay slot, portal carriages included — only the <em>contents</em> pass early-returns on
 * a portal — so without this gate {@link #pickHostCarriage} would draw from a pool that is, at the
 * default group size, entirely portal.</p>
 *
 * <p>The gate is the <em>group</em>, not the individual carriage, because a PlayerMob does not stay
 * where it is put: it marches the length of the train ({@code TrainConfinement}), so one spawned in an
 * ordinary slot of a portal group walks into the corridor and through the swap under its own steam.</p>
 */
public final class PlayerMobGroupSpawner {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Entity id of the bundled PlayerMob (Interactive Player Mobs). */
    private static final ResourceLocation PLAYER_MOB_ID =
        ResourceLocation.fromNamespaceAndPath("playermob", "player_mob");

    /**
     * Carriage pIdx of the PlayerMob whose {@code finalizeSpawn} {@link #spawnPlayerMob} is running on
     * this (server) thread, or null outside that call — read by {@link #onCompanionSpawned}.
     */
    private static final ThreadLocal<Integer> SPAWNING_CARRIAGE_PIDX = new ThreadLocal<>();

    private PlayerMobGroupSpawner() {}

    /**
     * Roll the per-group gate and, on success, spawn one PlayerMob in this group.
     *
     * @param level    server level the group lives in
     * @param provider the group's kinematic driver (anchor pIdx + diagnostics)
     * @param pending  per-carriage spawn records for this group — one non-null
     *                 entry per carriage, each carrying the carriage's
     *                 {@code shipyardOrigin} and {@code dims}
     */
    public static void maybeSpawnForGroup(ServerLevel level,
                                          TrainTransformProvider provider,
                                          PendingContentsEntitySpawn[] pending) {
        // Portal groups get no PlayerMob at all — checked before the roll so one never quietly
        // consumes a draw. See the class javadoc for why the whole group is off limits, not just
        // its corridors.
        if (PortalCarriageSelection.isPortalGroup(level, provider.getPIdx())) return;

        // None until a player online has reached Diff-Level 1 at least once (in any run). Before the
        // roll, so a locked group never consumes a draw.
        if (!games.brennan.dungeontrain.difficulty.ProgressionUnlocks.isUnlocked(level.getServer(),
                games.brennan.dungeontrain.difficulty.ProgressionUnlocks.Unlock.PLAYER_MOBS)) return;

        int oneIn = DungeonTrainWorldData.get(level.getServer().overworld()).getEffectivePlayerMobSpawnOneIn();
        if (oneIn <= 0) return;                       // disabled
        if (pending == null || pending.length == 0) return;

        RandomSource rng = level.getRandom();
        if (rng.nextInt(oneIn) != 0) return;          // 1-in-N gate (oneIn == 1 → always)

        Optional<EntityType<?>> type = playerMobType();
        if (type.isEmpty()) return;                   // warned inside

        // Host carriages in random order; the first with a clear floor cell takes the mob. A
        // contents template can fill the centre (or the whole floor), and a mob dropped into a
        // block suffocates — see CarriageSpawnSpot.
        PendingContentsEntitySpawn host = null;
        BlockPos spawnPos = null;
        for (PendingContentsEntitySpawn candidate : hostCarriagesInOrder(pending, rng)) {
            Optional<BlockPos> spot = CarriageSpawnSpot.clearFloorIn(
                level, type.get(), candidate.shipyardOrigin(), candidate.dims());
            if (spot.isPresent()) {
                host = candidate;
                spawnPos = spot.get();
                break;
            }
        }
        if (host == null) {
            LOGGER.info("[DungeonTrain] PlayerMob group-spawn (1-in-{}) anchorPIdx={} -> no room (every carriage floor is blocked)",
                oneIn, provider.getPIdx());
            return;
        }

        // marchDir 0: the forward spawn leaves the mob's normal boarding latch to choose.
        boolean ok = spawnPlayerMob(level, spawnPos, host.carriageIndex(), rng, 0);
        LOGGER.info("[DungeonTrain] PlayerMob group-spawn (1-in-{}) anchorPIdx={} carriagePIdx={} pos={} -> {}",
            oneIn, provider.getPIdx(), host.carriageIndex(), spawnPos, ok ? "spawned" : "FAILED");

        // Per mob spawn: a configurable percent chance to ALSO spawn a PlayerMob one full carriage
        // group behind a riding player, marching their travel direction so it closes in from the rear.
        if (ok) {
            PlayerMobBehindSpawner.maybeSpawnBehind(level, provider.getTrainId(), rng);
        }
    }

    /**
     * The group's enclosed (non-FLATBED) carriages in random order, so the mob stands inside a
     * walled interior; every non-null slot if the group is somehow all flatbeds. The first entry is
     * the uniform pick the spawn used before it checked for room; the rest are its fallbacks.
     */
    private static List<PendingContentsEntitySpawn> hostCarriagesInOrder(PendingContentsEntitySpawn[] pending,
                                                                         RandomSource rng) {
        List<PendingContentsEntitySpawn> enclosed = new ArrayList<>();
        List<PendingContentsEntitySpawn> any = new ArrayList<>();
        for (PendingContentsEntitySpawn p : pending) {
            if (p == null) continue;
            any.add(p);
            if (!isFlatbed(p.variant())) enclosed.add(p);
        }
        List<PendingContentsEntitySpawn> pool = new ArrayList<>(!enclosed.isEmpty() ? enclosed : any);
        Util.shuffle(pool, rng);
        return pool;
    }

    /** The PlayerMob entity type, or empty (with a warning) when the bundled mod is missing. */
    static Optional<EntityType<?>> playerMobType() {
        Optional<EntityType<?>> typeOpt = EntityType.byString(PLAYER_MOB_ID.toString());
        if (typeOpt.isEmpty()) {
            LOGGER.warn("[DungeonTrain] PlayerMob spawn: entity '{}' not registered — is the bundled mod present?",
                PLAYER_MOB_ID);
        }
        return typeOpt;
    }

    private static boolean isFlatbed(CarriageVariant variant) {
        return variant instanceof CarriageVariant.Builtin b && b.type() == CarriageType.FLATBED;
    }

    /**
     * Resolve, create, initialise, tag, and add a PlayerMob at {@code floorPos}
     * (shipyard coords). Callers pick {@code floorPos} with {@link CarriageSpawnSpot}, so it is
     * clear of blocks; this does not check again. Mirrors the positioning/persistence of
     * {@link CarriageContentsPlacer#spawnVariantMob} but additionally calls
     * {@code finalizeSpawn} (rolls personality + skin).
     *
     * @param marchDir if non-zero, the spawned mob's fixed train march direction is set to this
     *                 sign (via {@link TrainConfinement#setMarchDirection}) before it is added,
     *                 overriding the normal boarding latch — used by the behind-the-player spawn
     *                 ({@link PlayerMobBehindSpawner}) to march the player's travel direction.
     *                 0 leaves the boarding latch to choose normally.
     * @return {@code true} if the mob was added to the level
     */
    static boolean spawnPlayerMob(ServerLevel level, BlockPos floorPos,
                                  int carriagePIdx, RandomSource rng, int marchDir) {
        Optional<EntityType<?>> typeOpt = playerMobType();
        if (typeOpt.isEmpty()) return false;

        Entity entity;
        try {
            entity = typeOpt.get().create(level);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] PlayerMob spawn: create threw at {} pIdx={}: {}",
                floorPos, carriagePIdx, t.toString());
            return false;
        }
        if (!(entity instanceof Mob mob)) {
            LOGGER.warn("[DungeonTrain] PlayerMob spawn: '{}' did not create a Mob (got {}).",
                PLAYER_MOB_ID, entity == null ? "null" : entity.getClass().getSimpleName());
            if (entity != null) entity.discard();
            return false;
        }

        // Fresh UUID so repeated group spawns never collide on the UUID index.
        mob.setUUID(UUID.randomUUID());
        // Bottom-centre of the cell, random facing.
        Vec3 pos = Vec3.atBottomCenterOf(floorPos);
        mob.moveTo(pos.x, pos.y, pos.z, rng.nextFloat() * 360.0f, 0.0f);

        // PlayerMobEntity rolls its personality/skin/door behaviour in finalizeSpawn.
        // Tolerate a throw (mob still functions with defaults) but log it. The pIdx context lets a
        // friend-pair companion rolled inside finalizeSpawn find its carriage (see onCompanionSpawned).
        SPAWNING_CARRIAGE_PIDX.set(carriagePIdx);
        try {
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(floorPos), MobSpawnType.EVENT, null);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] PlayerMob spawn: finalizeSpawn threw at {} pIdx={}: {}",
                floorPos, carriagePIdx, t.toString());
        } finally {
            SPAWNING_CARRIAGE_PIDX.remove();
        }

        applyTrainSpawnSetup(level, mob, carriagePIdx, rng);

        // Optional explicit march heading (behind-spawn → the player's travel direction). Set
        // before addFreshEntity so it's latched ahead of the mob's first AI tick; 0 = no override
        // (the boarding latch picks). No-op on a non-PlayerMob, which this always is.
        if (marchDir != 0) {
            TrainConfinement.setMarchDirection(mob, marchDir);
        }

        if (!level.addFreshEntity(mob)) {
            LOGGER.warn("[DungeonTrain] PlayerMob spawn: addFreshEntity rejected at {} pIdx={}",
                floorPos, carriagePIdx);
            return false;
        }
        return true;
    }

    /**
     * The on-train setup every DT-spawned PlayerMob gets after {@code finalizeSpawn}: difficulty gear,
     * perks, the carriage-contents tag, persistence and the spawn-position diagnostics. Shared by
     * {@link #spawnPlayerMob} and {@link #onCompanionSpawned} so a friend-pair companion is set up
     * exactly like its leader.
     */
    private static void applyTrainSpawnSetup(ServerLevel level, Mob mob, int carriagePIdx, RandomSource rng) {
        // Difficulty-scaled equipment (armor + weapon, AIN-named / AIS-statted),
        // NO potion effects — same progression scale as carriage mobs. We apply
        // it directly (effects off) rather than via MobDifficultyEvents; combined
        // with never writing NBT_SPAWN_CARRIAGE_PIDX, the event can never add
        // effects to a PlayerMob. Honours the same difficulty toggles as mobs.
        // StatScaling.FULL: PlayerMob gear additionally gets the per-tier primary-stat
        // bonus scaled off the full tier (strong from tier 1) — regular carriage mobs
        // use PAST_MATERIAL_CAP, which only kicks in past the netherite plateau.
        if (DungeonTrainConfig.getDifficultyEnabled()
                && DifficultyApplier.isEligible(mob, DungeonTrainConfig.getDifficultyAffectsBabyMobs())) {
            int progression = DifficultyProgression.maxTravelledCarriageIndex(level);
            DifficultyApplier.apply(mob, progression, rng, false, DifficultyApplier.StatScaling.FULL);
        }

        // After the gear, so a TV hat replaces any rolled helmet. Isolated so a fault can't skip the tag.
        try {
            PlayerMobTvHat.maybeWear(mob, rng);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] PlayerMob spawn: TV hat failed", t);
        }

        // Perks a player this deep might have. Must run before the mob joins the world, which switches them on.
        PlayerMobPerks.rollFor(level, mob);

        // REQUIRED: marks the mob as carriage contents so the train kill-ahead
        // sweep (TrainTickEvents) spares it; also opts it into the existing
        // on-train entity handlers, matching other carriage mobs.
        mob.addTag(CarriageContentsPlacer.contentsTagFor(carriagePIdx));
        mob.setPersistenceRequired();

        // Diagnostic parity with editor-placed contents entities
        // (read by ContentsEntityDiagnostics).
        Vec3 pos = mob.position();
        CompoundTag persistent = mob.getPersistentData();
        persistent.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_X, pos.x);
        persistent.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Y, pos.y);
        persistent.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Z, pos.z);
    }

    /**
     * Give a PlayerMob friend-pair companion its leader's on-train setup. PlayerMob rolls the
     * companion inside the leader's {@code finalizeSpawn} and adds it with {@code addFreshEntity},
     * so it never passes through {@link #spawnPlayerMob}; PlayerMob announces it (before it is added)
     * via {@code PlayerMobSpawnHooks#onCompanionSpawned}, which {@code PlayerMobSpawnBridge} routes here.
     *
     * <p>The leader is not tagged yet at that point (the tag is stamped after {@code finalizeSpawn}),
     * so the carriage comes from the spawn context {@link #spawnPlayerMob} holds around the call,
     * falling back to an already-tagged leader. Neither → not a DT train spawn, left untouched.</p>
     */
    public static void onCompanionSpawned(Mob companion, Mob leader) {
        if (!(companion.level() instanceof ServerLevel level)) return;
        OptionalInt pIdx = resolveCompanionCarriagePIdx(SPAWNING_CARRIAGE_PIDX.get(), leader.getTags());
        if (pIdx.isEmpty()) return;
        applyTrainSpawnSetup(level, companion, pIdx.getAsInt(), companion.getRandom());
        LOGGER.info("[DungeonTrain] PlayerMob companion set up beside {} carriagePIdx={} pos={}",
            leader.getUUID(), pIdx.getAsInt(), companion.blockPosition());
    }

    /**
     * Carriage pIdx for a companion: the in-flight {@link #spawnPlayerMob} context wins, else the
     * leader's contents tag; empty when neither is known.
     */
    static OptionalInt resolveCompanionCarriagePIdx(Integer spawnContextPIdx, Collection<String> leaderTags) {
        if (spawnContextPIdx != null) return OptionalInt.of(spawnContextPIdx);
        return TrainMembership.carriageIndexOf(leaderTags);
    }
}
