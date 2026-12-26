package games.brennan.dungeontrain.combat;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import games.brennan.dungeontrain.difficulty.BlockPlacers;
import games.brennan.dungeontrain.train.MobBreakContext;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReachPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.SpellcasterIllager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import org.slf4j.Logger;

import java.util.EnumSet;
import java.util.function.Predicate;

/**
 * A mob that rolled the ability ({@link BlockPlacers}) placing blocks to reach a target it has seen and can't walk
 * to: the floor of a bridge over a gap, steps toward a ledge, or a tower under itself. Player Mobs' own planner
 * ({@link ReachPolicy}) picks each step; this carries it out. It never breaks a block, so a wall it can't climb
 * stops it (a mob with a tool digs through with {@link MobDigGoal}).
 *
 * <p>Like the digging goal it waits until the mob has stopped getting closer and has no walkable path, and waits
 * longer after each look that came to nothing ({@link DigRecheck}). Blocks go in the frame of whatever the mob
 * stands on ({@link BuildFrame}), so one placed on a carriage travels with the train.</p>
 */
public final class MobBuildGoal extends Goal {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How long after last seeing its target a mob still builds toward it. */
    private static final int SEEN_MEMORY_TICKS = 200;
    private static final double MAX_TARGET_RANGE = 24.0;
    /** Getting this much closer resets the stuck clock. */
    private static final double PROGRESS_EPS = 0.5;
    /** Ticks between blocks, so building reads as deliberate. */
    private static final int PLACE_INTERVAL = 6;
    /** Longest single attempt. */
    private static final int MAX_TICKS = 600;
    /** Gives up after this many ticks in a row with nothing it can do. */
    private static final int STUCK_GIVE_UP = 40;
    /** How often it looks for a walkable path again, once it has built or its target has moved. */
    private static final int PATH_RECHECK_TICKS = 40;
    /** Lifts the feet off the block line before finding their cell: a moving carriage jitters the height. */
    private static final double FEET_PROBE = 0.2;
    /** How far (squared) off the middle of its cell a mob may be and still stack straight up. */
    private static final double PILLAR_CENTRE_SQR = 0.2 * 0.2;
    /** Knocked this far (squared) off its column mid-jump, it gives the tower block up. */
    private static final double PILLAR_LOST_SQR = 0.6 * 0.6;
    /** Longest drop it will step down. */
    static final int MAX_DROP = 3;

    /** Ticks a mob may still be on the ground after asking to jump: the jump happens later in its tick. */
    private static final int JUMP_DELAY_TICKS = 3;

    private static final BlockState BLOCK = Blocks.COBBLESTONE.defaultBlockState();

    private final Mob mob;

    private LivingEntity trackedTarget;
    private int lastSeenTick = -SEEN_MEMORY_TICKS * 2;
    private double bestDistance = Double.MAX_VALUE;
    private int windowStartTick;
    private int calmStreak;

    private BuildFrame frame;
    private int runTicks;
    private int stuckTicks;
    private int placeCooldown;
    private int placedThisRun;
    /** Placed a block since the last path check. */
    private boolean builtSinceCheck;
    private BlockPos targetAtCheck = BlockPos.ZERO;
    /** The cell it jumped out of and will fill, or null. */
    private BlockPos pillarCell;
    private int pillarWait = JUMP_DELAY_TICKS;

    private MobBuildGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    /** Give {@code mob} the goal if it has blocks to place and no such goal yet: at the spawn roll and on load. */
    public static void attach(Mob mob) {
        if (mob.level().isClientSide() || mob instanceof PlayerMobEntity || BlockPlacers.blocksLeft(mob) <= 0) return;
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof MobBuildGoal) return;
        }
        mob.goalSelector.addGoal(MobDigGoal.PRIORITY, new MobBuildGoal(mob));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    // ---- deciding ----

    @Override
    public boolean canUse() {
        if (!(mob.level() instanceof ServerLevel level) || BlockPlacers.blocksLeft(mob) <= 0) return false;
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive()) {
            trackedTarget = null;
            return false;
        }
        int now = mob.tickCount;
        if (target != trackedTarget) {
            trackedTarget = target;
            restartClock(now);
        }
        boolean seen = mob.getSensing().hasLineOfSight(target);
        if (seen) lastSeenTick = now;
        double distance = mob.distanceTo(target);
        if (now - lastSeenTick > SEEN_MEMORY_TICKS || distance > MAX_TARGET_RANGE) return false;
        if (canFightFromHere(target, seen)) {
            restartClock(now);
            return false;
        }
        if (distance < bestDistance - PROGRESS_EPS) {
            restartClock(now);
            bestDistance = distance;
        }
        if (now - windowStartTick < DigRecheck.waitTicks(calmStreak) || !mob.onGround()) return false;
        if (!EventHooks.canEntityGrief(level, mob) || MobDigGoal.hasWalkablePath(mob, target)) return giveUp(now);
        frame = BuildFrame.under(level, mob);
        if (frame.onCarriage() != onTrain(target)) return giveUp(now);
        ReachPolicy.Kind first = plan(target).kind();
        if (first == ReachPolicy.Kind.STUCK || first == ReachPolicy.Kind.IN_REACH) return giveUp(now);
        return true;
    }

    /** Nothing to build now: look again after a longer wait. */
    private boolean giveUp(int now) {
        calmStreak = DigRecheck.grow(calmStreak);
        windowStartTick = now;
        return false;
    }

    private void restartClock(int now) {
        bestDistance = Double.MAX_VALUE;
        windowStartTick = now;
        calmStreak = 0;
    }

    /** One of them on the train and the other off it: they drift apart faster than a mob can build. */
    private static boolean onTrain(LivingEntity target) {
        return Sable.HELPER.getTrackingSubLevel(target) != null;
    }

    /** In sight, and either in reach or shot at from where the mob stands. */
    private boolean canFightFromHere(LivingEntity target, boolean seen) {
        if (!seen) return false;
        return fightsFromRange() || ReachPolicy.inReach(target.getX() - mob.getX(), target.getY() - mob.getY(),
                target.getZ() - mob.getZ());
    }

    private boolean fightsFromRange() {
        ItemStack held = mob.getMainHandItem();
        return held.getItem() instanceof ProjectileWeaponItem || held.getItem() instanceof TridentItem
                || mob instanceof SpellcasterIllager;
    }

    @Override
    public boolean canContinueToUse() {
        if (!(mob.level() instanceof ServerLevel) || frame.gone()) return false;
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive() || target != trackedTarget) return false;
        if (pillarCell != null) return true;
        if (runTicks >= MAX_TICKS || stuckTicks >= STUCK_GIVE_UP || mob.distanceTo(target) > MAX_TARGET_RANGE) return false;
        if (canFightFromHere(target, mob.getSensing().hasLineOfSight(target))) return false;
        return !pathOpenedUp(target);
    }

    private boolean pathOpenedUp(LivingEntity target) {
        if (runTicks == 0 || runTicks % PATH_RECHECK_TICKS != 0 || !mob.onGround()) return false;
        BlockPos at = BlockPos.containing(frame.toFrame(target.position()));
        if (!builtSinceCheck && DigRecheck.blocksApart(at, targetAtCheck) < DigRecheck.MOVED_BLOCKS) return false;
        builtSinceCheck = false;
        targetAtCheck = at;
        return MobDigGoal.hasWalkablePath(mob, target);
    }

    @Override
    public void start() {
        runTicks = 0;
        stuckTicks = 0;
        placeCooldown = 0;
        placedThisRun = 0;
        builtSinceCheck = false;
        targetAtCheck = BlockPos.containing(frame.toFrame(trackedTarget.position()));
        pillarCell = null;
        mob.getNavigation().stop();
        LOGGER.debug("[DungeonTrain] MobBuildGoal start: mob={} blocks={} carriage={}",
                mob.getUUID(), BlockPlacers.blocksLeft(mob), frame.onCarriage());
    }

    @Override
    public void stop() {
        pillarCell = null;
        if (placedThisRun > 0) restartClock(mob.tickCount);
        else giveUp(mob.tickCount);
        LOGGER.debug("[DungeonTrain] MobBuildGoal stop: mob={} placed={} ticks={}", mob.getUUID(), placedThisRun, runTicks);
    }

    // ---- building ----

    @Override
    public void tick() {
        LivingEntity target = mob.getTarget();
        if (target == null || frame.gone() || !(mob.level() instanceof ServerLevel level)) return;
        runTicks++;
        if (placeCooldown > 0) placeCooldown--;
        mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
        if (pillarCell != null) {
            tickPillar();
            return;
        }
        // Mid-air (a drop, or the jump onto a step): land before planning again.
        if (!mob.onGround() && !mob.isInWater()) return;
        frame = BuildFrame.under(level, mob);
        ReachPolicy.Step step = plan(target);
        carryOut(step);
        stuckTicks = step.kind() == ReachPolicy.Kind.STUCK ? stuckTicks + 1 : 0;
    }

    private void carryOut(ReachPolicy.Step step) {
        switch (step.kind()) {
            case PILLAR -> startPillar(feetCell());
            case PLACE -> {
                holdStill();
                if (placeCooldown > 0) return;
                // Leaning over the cell it wants to fill: step back to the middle of its own first.
                if (mob.getBoundingBox().intersects(frame.worldBox(step.cell()).deflate(0.01))) moveToward(feetCell());
                else place(step.cell());
            }
            case STEP_UP -> {
                moveToward(step.cell().above());
                mob.getJumpControl().jump();
            }
            case WALK -> moveToward(step.cell());
            default -> holdStill();
        }
    }

    /** The planner's next step, with a step off a long drop turned into "stuck". */
    private ReachPolicy.Step plan(LivingEntity target) {
        Vec3 me = frame.toFrame(mob.position());
        Vec3 them = frame.toFrame(target.position());
        return nextStep(feetCell(), me, them, frame::solid, BlockPlacers.blocksLeft(mob) > 0);
    }

    /**
     * {@link ReachPolicy#next} for a mob that breaks nothing, stacks up beside a ledge it can't dig through, and
     * never steps off a drop over {@link #MAX_DROP}.
     */
    static ReachPolicy.Step nextStep(BlockPos feet, Vec3 me, Vec3 them, Predicate<BlockPos> solid,
                                     boolean hasBlocks) {
        ReachPolicy.Step step = ReachPolicy.next(feet, me.x, me.y, me.z, them.x, them.y, them.z, new ReachPolicy.Cells() {
            @Override
            public boolean solid(BlockPos pos) {
                return solid.test(pos);
            }

            @Override
            public boolean mineable(BlockPos pos) {
                return false;
            }
        }, hasBlocks, false);
        boolean longDrop = step.kind() == ReachPolicy.Kind.WALK && !hasFloorWithin(step.cell(), solid);
        if (longDrop) return new ReachPolicy.Step(ReachPolicy.Kind.STUCK, null);
        boolean atALedge = step.kind() == ReachPolicy.Kind.STUCK && hasBlocks && canTowerPast(feet, me, them, solid);
        return atALedge ? new ReachPolicy.Step(ReachPolicy.Kind.PILLAR, null) : step;
    }

    /**
     * The planner would dig through a ledge between the mob and a higher target. Whether stacking up beside it
     * instead gets the mob over: its own column is open up to a height, no higher than the target, where the
     * way forward is open too.
     */
    private static boolean canTowerPast(BlockPos feet, Vec3 me, Vec3 them, Predicate<BlockPos> solid) {
        if (them.y - me.y < ReachPolicy.MELEE_RISE || me.y + ReachPolicy.JUMP_HEIGHT < feet.getY() + 1) return false;
        double dx = them.x - me.x, dz = them.z - me.z;
        Direction ahead = Direction.getNearest(Math.abs(dx) >= Math.abs(dz) ? dx : 0, 0,
                Math.abs(dx) >= Math.abs(dz) ? 0 : dz);
        for (BlockPos at = feet.above(); at.getY() <= them.y + FEET_PROBE; at = at.above()) {
            if (solid.test(at.above())) return false;
            BlockPos front = at.relative(ahead);
            if (!solid.test(front) && !solid.test(front.above())) return true;
        }
        return false;
    }

    private static boolean hasFloorWithin(BlockPos cell, Predicate<BlockPos> solid) {
        for (int down = 1; down <= MAX_DROP + 1; down++) {
            if (solid.test(cell.below(down))) return true;
        }
        return false;
    }

    /** The cell its legs are in: above the feet's own cell when that holds part of the floor (a slab). */
    private BlockPos feetCell() {
        Vec3 me = frame.toFrame(mob.position());
        BlockPos feet = BlockPos.containing(me.x, me.y + FEET_PROBE, me.z);
        return frame.solid(feet) ? feet.above() : feet;
    }

    private void startPillar(BlockPos feet) {
        if (offCentreSqr(feet) > PILLAR_CENTRE_SQR) {
            moveToward(feet);
            return;
        }
        holdStill();
        if (placeCooldown > 0) return;
        pillarCell = feet;
        mob.getJumpControl().jump();
    }

    /** Near the top of the jump, fill the cell it left, so it lands one higher. */
    private void tickPillar() {
        holdStill();
        double height = frame.toFrame(mob.position()).y - pillarCell.getY();
        boolean landed = mob.onGround() && height < 0.5 && mob.getDeltaMovement().y <= 0.0 && --pillarWait < 0;
        if (offCentreSqr(pillarCell) > PILLAR_LOST_SQR || landed) {
            endPillar();
        } else if (height >= 1.0 && mob.getDeltaMovement().y <= 0.0) {
            place(pillarCell);
            endPillar();
        }
    }

    private void endPillar() {
        pillarCell = null;
        pillarWait = JUMP_DELAY_TICKS;
    }

    private double offCentreSqr(BlockPos cell) {
        Vec3 me = frame.toFrame(mob.position());
        double dx = me.x - (cell.getX() + 0.5), dz = me.z - (cell.getZ() + 0.5);
        return dx * dx + dz * dz;
    }

    /** Put a block in {@code cell} if it is free, nobody stands in it, and nothing protects it. */
    private boolean place(BlockPos cell) {
        ServerLevel level = frame.level();
        if (!EventHooks.canEntityGrief(level, mob) || !frame.free(cell)) return false;
        if (!frame.onCarriage() && !level.getBlockState(cell).isAir() && SharedRoomRegistry.byWorldPos(level, cell) != null) return false;
        if (!level.getEntities(mob, frame.worldBox(cell), MobBuildGoal::blocksPlacing).isEmpty()) return false;
        boolean placed = MobBreakContext.runPlacing(() -> {
            BlockSnapshot before = BlockSnapshot.create(level.dimension(), level, cell);
            if (!frame.set(cell, BLOCK)) return false;
            if (!EventHooks.onBlockPlace(mob, before, Direction.UP)) return true;
            frame.set(cell, before.getState());   // something protects this place
            return false;
        });
        if (!placed) return false;
        frame.markPlaced(cell);
        BlockPlacers.useBlock(mob);
        placedThisRun++;
        builtSinceCheck = true;
        placeCooldown = PLACE_INTERVAL;
        mob.swing(InteractionHand.MAIN_HAND);
        // At the mob: a carriage block's own position is in its far-off plot, where nobody hears it.
        level.playSound(null, mob.blockPosition(), BLOCK.getSoundType().getPlaceSound(), SoundSource.BLOCKS,
                1.0F, 0.9F + mob.getRandom().nextFloat() * 0.1F);
        LOGGER.debug("[DungeonTrain] MobBuildGoal place: mob={} cell={} carriage={} left={}",
                mob.getUUID(), cell, frame.onCarriage(), BlockPlacers.blocksLeft(mob));
        return true;
    }

    private static boolean blocksPlacing(Entity e) {
        return !(e instanceof ItemEntity) && !(e instanceof ExperienceOrb) && !e.isSpectator();
    }

    private void moveToward(BlockPos cell) {
        Vec3 at = frame.toWorld(Vec3.atBottomCenterOf(cell));
        mob.getNavigation().stop();
        mob.getMoveControl().setWantedPosition(at.x, at.y, at.z, 1.0);
    }

    /** Stop walking. On a carriage its motion is left alone: that is the train carrying it. */
    private void holdStill() {
        mob.getNavigation().stop();
        mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0.0);
        if (!frame.onCarriage()) mob.setDeltaMovement(0.0, mob.getDeltaMovement().y, 0.0);
    }
}
