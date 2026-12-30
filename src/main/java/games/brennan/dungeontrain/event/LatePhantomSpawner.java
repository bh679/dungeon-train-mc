package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.difficulty.DifficultyApplier;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.portal.PortalTwinSpace;
import games.brennan.dungeontrain.spawn.LatePhantomRate;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageSpace;
import games.brennan.dungeontrain.wind.TrainExposure;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.BandSky;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import games.brennan.dungeontrain.worldgen.legacy.LegacyBandKind;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.slf4j.Logger;

/**
 * Phantoms for the deep part of a run: once a player reaches the second world-gen cycle (the whole first
 * cycle, Far Lands included, behind them) they come without insomnia, at a rate that climbs with the distance
 * into it ({@link LatePhantomRate}). Vanilla's own insomnia phantoms are untouched and still arrive on top.
 *
 * <p>Otherwise vanilla's {@code PhantomSpawner} rules: a survival player at or above sea level who can see
 * the sky, the group appearing 20–34 blocks overhead. Night (vanilla's {@code skyDarken >= 5}) runs at the
 * full chance; by day the chance is a quarter and the group wears Fire Resistance so it doesn't burn.</p>
 *
 * <p><b>Vexes start sooner</b>, where the first cycle's Far Lands end ({@link #vexStartX}): one at a time and
 * rare at first ({@link LatePhantomRate#earlyVexChance}). Once the phantoms start, vexes take more and more of
 * their places: each member of a group rolls phantom or vex on its own ({@link LatePhantomRate#vexShare}). The
 * cap and every rule here are shared. Vexes begin with no potion effects and gain them with the distance from
 * their own start ({@link LatePhantomRate#vexEffectLevel}), but wear the armor of the player's level from the
 * first one on ({@link DifficultyApplier#applyArmorAtLevel}).</p>
 *
 * <p>Once the spawn rate tops out ({@link LatePhantomRate#STEPS_TO_MAX}) each phantom also rolls potion
 * effects off the same curve as every other mob, its level counting from that point
 * ({@link LatePhantomRate#effectLevel}, {@link DifficultyApplier#applyEffectsAtLevel}).</p>
 *
 * <p><b>Only under the overworld sky.</b> Vanilla never spawns phantoms in the End or the Nether, so a
 * player under the End/void sky box or the Nether sky box ({@link BandSky}, the same intensities the client
 * sky renders) gets none. <b>Never in a dimensional carriage</b>: the player and the spawn point are both
 * tested against the twin space and every portal structure.</p>
 *
 * <p><b>Never on a player inside a carriage.</b> A carriage is a Sable sub-level, so the world's sky check
 * can't see its roof; {@link TrainExposure#classifyCover} can. Out on a roof, a flatbed or a coupling pad they
 * still come.</p>
 *
 * <p>{@link PhantomSkiesEffectEvents} shows the "Phantom Skies" marker by the same rule ({@link #canSpawnOn}).</p>
 *
 * <p>Built with {@link MobSpawnType#EVENT} and {@code finalizeSpawn} called here, as
 * {@link NetherMobSpawner} does, so the {@code FinalizeSpawnEvent} guards never see these mobs; hence the
 * portal and carriage tests are made here.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LatePhantomSpawner {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Ticks between checks for each player (30 s). */
    private static final int CHECK_PERIOD_TICKS = 600;
    /** Max late phantoms and vexes near a player before the spawner backs off. */
    private static final int NEARBY_CAP = 6;
    /** Radius the cap counts within. */
    private static final int NEARBY_RADIUS = 48;
    /** Vanilla's spawn height above the player: 20 plus 0–14. */
    private static final int SPAWN_HEIGHT_MIN = 20;
    private static final int SPAWN_HEIGHT_SPREAD = 15;
    /** Vanilla's horizontal jitter, ±10. */
    private static final int SPAWN_JITTER = 10;
    /** Vanilla's sky-darkness threshold for night (or a thunderstorm). */
    private static final int NIGHT_SKY_DARKEN = 5;
    /**
     * How far a late vex notices players: a phantom's 64. Vanilla's 16 falls short of the spawn height, so
     * the vex would never see the player it came for.
     */
    private static final double VEX_SIGHT_RANGE = 64.0;
    /** Vanilla's priority for a vex's own player-targeting goal. */
    private static final int VEX_TARGET_PRIORITY = 3;
    /** Tags every phantom and vex this class spawns, for the cap. */
    public static final String LATE_PHANTOM_TAG = "dungeontrain_late_phantom";

    /** Cycle the cached start was read from; a config reload builds a new one, which drops the cache. */
    private static WorldGenCycle cachedCycle;
    private static long cachedStartX = Long.MAX_VALUE;
    private static long cachedVexStartX = Long.MAX_VALUE;

    private LatePhantomSpawner() {}

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        if (level.getGameTime() % CHECK_PERIOD_TICKS != 0) return;
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        if (!data.startsWithTrain()) return;

        WorldGenCycle cycle = WorldGenCycle.fromConfig();
        long startX = secondCycleStartX(cycle);
        if (startX == Long.MAX_VALUE) return;
        long vexStartX = vexStartX(cycle);

        boolean night = level.getSkyDarken() >= NIGHT_SKY_DARKEN;
        RandomSource rng = level.getRandom();
        CarriageDims dims = data.dims();
        for (ServerPlayer player : level.players()) {
            long vexSteps = LatePhantomRate.steps(player.getX(), vexStartX);
            if (vexSteps < 0L) continue;
            String refused = refusal(level, player, cycle, dims);
            if (refused != null) {
                LOGGER.debug("[DungeonTrain] late phantoms: {} at x={} refused ({})", player.getScoreboardName(),
                    player.getBlockX(), refused);
                continue;
            }
            long steps = LatePhantomRate.steps(player.getX(), startX);
            boolean vexesOnly = steps < 0L;
            double chance = vexesOnly
                    ? LatePhantomRate.earlyVexChance(player.getX(), vexStartX, startX, night)
                    : LatePhantomRate.chance(steps, night);
            LOGGER.debug("[DungeonTrain] late phantoms: {} at x={} steps={} vexSteps={} chance={} night={}",
                player.getScoreboardName(), player.getBlockX(), steps, vexSteps, chance, night);
            if (rng.nextDouble() >= chance) continue;
            AABB around = player.getBoundingBox().inflate(NEARBY_RADIUS);
            int nearby = level.getEntitiesOfClass(Mob.class, around,
                    m -> m.getTags().contains(LATE_PHANTOM_TAG)).size();
            int group = Math.min(vexesOnly ? 1 : LatePhantomRate.groupSize(steps), NEARBY_CAP - nearby);
            if (group <= 0) continue;
            Mix mix = new Mix(vexesOnly ? 1.0 : LatePhantomRate.vexShare(steps),
                    LatePhantomRate.effectLevel(steps), LatePhantomRate.vexEffectLevel(vexSteps));
            spawnGroup(level, player, rng, dims, group, night, mix);
        }
    }

    /** Whether late phantoms can spawn on {@code player} where they are now, the chance aside. */
    static boolean canSpawnOn(ServerLevel level, ServerPlayer player) {
        if (!level.dimension().equals(Level.OVERWORLD)) return false;
        WorldGenCycle cycle = WorldGenCycle.fromConfig();
        // Distance first: it rules out nearly everyone, for the price of a comparison.
        if (LatePhantomRate.steps(player.getX(), secondCycleStartX(cycle)) < 0L) return false;
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        return data.startsWithTrain() && refusal(level, player, cycle, data.dims()) == null;
    }

    /**
     * Vanilla's player tests minus insomnia, plus Peaceful, carriage roofs, the sky box and the dimensional carriages: {@code null} when
     * the player qualifies, else the rule that refused them (for the debug log).
     */
    private static String refusal(ServerLevel level, ServerPlayer player, WorldGenCycle cycle, CarriageDims dims) {
        if (player.isSpectator() || player.isCreative() || !player.isAlive()) return "game mode";
        if (level.getDifficulty() == Difficulty.PEACEFUL) return "peaceful";
        BlockPos pos = player.blockPosition();
        if (pos.getY() < level.getSeaLevel()) return "below sea level";
        if (!level.canSeeSky(pos)) return "no sky";
        int x = pos.getX();
        double end = BandSky.endSkyIntensityAt(cycle, x);
        double nether = BandSky.netherSkyIntensityAt(cycle, x);
        if (!LatePhantomRate.overworldSky(end, nether)) return "End/Nether sky end=" + end + " nether=" + nether;
        if (PortalTwinSpace.isInside(level, x, player.getY())) return "twin space";
        if (PortalCarriageEvents.isInsidePortalStructure(dims, player.getX(), player.getY(), player.getZ())) {
            return "portal structure";
        }
        if (TrainExposure.classifyCover(TrainExposure.subLevelUnder(level, player), player)
                == TrainExposure.Result.UNDER_COVER) {
            return "inside a carriage";
        }
        return null;
    }

    /** What a group is made of: the chance each member is a vex, and the potion-effect level of either mob. */
    private record Mix(double vexShare, int phantomEffectLevel, int vexEffectLevel) {}

    private static void spawnGroup(ServerLevel level, ServerPlayer player, RandomSource rng, CarriageDims dims,
                                   int group, boolean night, Mix mix) {
        BlockPos pos = player.blockPosition()
                .above(SPAWN_HEIGHT_MIN + rng.nextInt(SPAWN_HEIGHT_SPREAD))
                .east(-SPAWN_JITTER + rng.nextInt(2 * SPAWN_JITTER + 1))
                .south(-SPAWN_JITTER + rng.nextInt(2 * SPAWN_JITTER + 1));
        if (!level.isLoaded(pos)) return;
        if (PortalTwinSpace.isInside(level, pos.getX(), pos.getY())) return;
        if (PortalCarriageEvents.isInsidePortalStructure(dims, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5)) return;
        AABB box = EntityType.PHANTOM.getDimensions().makeBoundingBox(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        if (!level.noCollision(box) || !level.getFluidState(pos).isEmpty()) return;
        if (CarriageSpace.overlapsAnyCarriage(level, box)) return;
        for (int i = 0; i < group; i++) {
            Mob mob = rng.nextDouble() < mix.vexShare() ? createVex(level) : EntityType.PHANTOM.create(level);
            if (mob == null) return;
            mob.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, rng.nextFloat() * 360.0f, 0.0f);
            try {
                mob.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), MobSpawnType.EVENT, null);
            } catch (Throwable ignored) {
                // finalizeSpawn is best-effort; the mob still functions with defaults.
            }
            // A daytime phantom would burn within seconds of arriving.
            if (!night && mob instanceof Phantom) {
                mob.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, MobEffectInstance.INFINITE_DURATION,
                        0, false, false));
            }
            if (mob instanceof Vex) applyVexArmor(mob, player, rng);
            // Past the top of the spawn curve the swarm stops growing, so the phantoms themselves do. Vexes grow
            // from their own start.
            int effectLevel = mob instanceof Vex ? mix.vexEffectLevel() : mix.phantomEffectLevel();
            DifficultyApplier.applyEffectsAtLevel(mob, effectLevel, rng);
            mob.addTag(LATE_PHANTOM_TAG);
            level.addFreshEntity(mob);
        }
    }

    /** Armor off the level of the player the vex came for, scaled as on any carriage hostile. */
    private static void applyVexArmor(Mob vex, ServerPlayer player, RandomSource rng) {
        if (!DungeonTrainConfig.getDifficultyEnabled()) return;
        DifficultyApplier.StatScaling scaling = DungeonTrainConfig.getDifficultyScaleHostileGearPastCap()
                ? DifficultyApplier.StatScaling.PAST_MATERIAL_CAP
                : DifficultyApplier.StatScaling.NONE;
        DifficultyApplier.applyArmorAtLevel(vex, DifficultyProgression.playerTier(player), scaling, rng);
    }

    /**
     * A vex that notices the player from its spawn height. The extra goal is vanilla's own with the longer
     * range, which the goal reads once, when built. It must see the player, so a vex gives up on one who has
     * been out of sight for 3 seconds; a target set directly would never be dropped, walls or not.
     */
    private static Vex createVex(ServerLevel level) {
        Vex vex = EntityType.VEX.create(level);
        if (vex == null) return null;
        AttributeInstance sight = vex.getAttribute(Attributes.FOLLOW_RANGE);
        if (sight != null) sight.setBaseValue(VEX_SIGHT_RANGE);
        vex.targetSelector.addGoal(VEX_TARGET_PRIORITY, new NearestAttackableTargetGoal<>(vex, Player.class, true));
        return vex;
    }

    /**
     * World-X where the second cycle starts (doubling run 1, base 0), or {@link Long#MAX_VALUE} when the
     * world has no band layout. Every later cycle sits further out still, so everything beyond this counts.
     */
    static long secondCycleStartX(WorldGenCycle cycle) {
        refreshStarts(cycle);
        return cachedStartX;
    }

    /**
     * World-X where the vexes start: the end of the first cycle's Far Lands, or the phantoms' own start when
     * the world has no Far Lands. {@link Long#MAX_VALUE} with no band layout.
     */
    static long vexStartX(WorldGenCycle cycle) {
        refreshStarts(cycle);
        return cachedVexStartX;
    }

    private static void refreshStarts(WorldGenCycle cycle) {
        if (cycle == cachedCycle) return;
        boolean bands = cycle.hasLayout() && cycle.period() > 0L;
        cachedStartX = bands ? cycle.worldXOfBase(1, 0L) : Long.MAX_VALUE;
        cachedVexStartX = bands ? Math.min(cachedStartX, firstFarLandsEndX(cycle)) : Long.MAX_VALUE;
        cachedCycle = cycle;
        if (bands) {
            LOGGER.info("[DungeonTrain] late vexes start after the Far Lands at x={}, late phantoms with the second cycle at x={}",
                cachedVexStartX, cachedStartX);
        } else {
            LOGGER.info("[DungeonTrain] late vexes and phantoms: none, the world has no band layout");
        }
    }

    /** World-X where the Far Lands core of the first cycle ends, or {@link Long#MAX_VALUE} without one. */
    private static long firstFarLandsEndX(WorldGenCycle cycle) {
        WorldGenCycle.LegacyRun run = cycle.legacyRunOf(LegacyBandKind.FAR_LANDS, (int) cycle.worldXOfBase(0, 0L));
        if (run == null) return Long.MAX_VALUE;
        return run.eras().stream()
                .filter(era -> era.kind() == LegacyBandKind.FAR_LANDS)
                .mapToLong(WorldGenCycle.LegacyRunEra::coreEndX)
                .findFirst().orElse(Long.MAX_VALUE);
    }
}
