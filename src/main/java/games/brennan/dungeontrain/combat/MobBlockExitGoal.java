package games.brennan.dungeontrain.combat;

import games.brennan.dungeontrain.difficulty.BlockPlacers;
import games.brennan.dungeontrain.difficulty.BuilderBlocks;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.NearbyCarriages;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.train.Trains;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * A builder that rolled it ({@link BlockPlacers#blocksExits}) shuts the doorways of the carriage it shares with
 * the player it is hunting: first the end they came from, then the other ({@link CarriageExits}). It uses the
 * blocks it also builds with.
 *
 * <p>It leaves an exit open while another mob hunting that player is on the far side, and takes back a half-filled
 * one when such a mob turns up. One mob works on an exit at a time; the rest keep attacking. Dimensional carriages
 * are left alone.</p>
 */
public final class MobBlockExitGoal extends Goal {

    static final int PRIORITY = MobDigGoal.PRIORITY;
    /** How far from an exit a mob will still go and shut it. */
    static final double MAX_WALK = 8.0;
    /** Blocks one exit takes. */
    static final int BLOCKS_PER_EXIT = 2;
    /** How near the doorway it places from. */
    private static final double REACH = 3.5;
    private static final double MATES_RANGE = 24.0;
    private static final int SEARCH_TICKS = 20;
    /** Longest attempt at one exit. */
    private static final int MAX_TICKS = 100;
    private static final int GIVE_UP_COOLDOWN_TICKS = 100;
    private static final int REPATH_TICKS = 10;
    private static final double SPEED = 1.0;

    private final Mob mob;
    private int nextSearchTick;

    private ServerPlayer prey;
    private BuildFrame frame;
    private BlockPos column;
    private int inward;
    private int ticks;
    private int placeCooldown;
    private List<BlockPos> placed = List.of();

    private MobBlockExitGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** Give {@code mob} the goal if it blocks exits, has the blocks for one and doesn't have it yet. */
    static void attach(Mob mob) {
        if (mob.level().isClientSide() || !BlockPlacers.blocksExits(mob) || BlockPlacers.blocksLeft(mob) < BLOCKS_PER_EXIT) return;
        MobTrickGoals.addOnce(mob, PRIORITY, MobBlockExitGoal.class, MobBlockExitGoal::new);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    // ---- deciding ----

    @Override
    public boolean canUse() {
        if (mob.tickCount < nextSearchTick || BlockPlacers.blocksLeft(mob) < BLOCKS_PER_EXIT) return false;
        ServerPlayer player = PlayerPrey.of(mob);
        if (player == null || !mob.onGround() || mob.isPassenger()) return false;
        nextSearchTick = mob.tickCount + SEARCH_TICKS;
        ServerLevel level = (ServerLevel) mob.level();
        return EventHooks.canEntityGrief(level, mob) && chooseExit(level, player);
    }

    private boolean chooseExit(ServerLevel level, ServerPlayer player) {
        Trains.Carriage group = NearbyCarriages.at(level, player.getX(), player.getY(), player.getZ(), 0.0);
        if (group == null || !(group.ship() instanceof SableManagedShip ship)) return false;
        BuildFrame found = new BuildFrame(level, ship);
        if (found.gone()) return false;
        TrainTransformProvider train = group.provider();
        CarriageDims dims = train.dims();
        int pad = train.getGroupSize() > 1 ? CarriagePlacer.halfPadLen(dims) : 0;
        Vec3 them = found.toFrame(player.position());
        int slot = CarriageExits.slotAt(them.x, train.getShipyardOrigin().getX(), pad, dims.length(), train.getGroupSize());
        if (slot < 0) return false;
        BlockPos origin = train.getShipyardOrigin().offset(pad + slot * dims.length(), 0, 0);
        Vec3 me = found.toFrame(mob.position());
        if (!CarriageExits.inside(them, origin, dims) || !CarriageExits.inside(me, origin, dims)) return false;
        if (PortalCarriageSelection.isPortalGroup(level, train.getPIdx() + slot)) return false;

        for (CarriageExits.Exit exit : CarriageExits.inOrder(origin, dims, travelDirection(player), them.x)) {
            BlockPos cells = CarriageExits.columnToFill(exit, found::solid, found::free, cell -> isDoor(found, cell));
            if (cells == null || CarriageExits.beyond(them.x, cells, exit.inward())
                    || CarriageExits.beyond(me.x, cells, exit.inward())
                    || distanceTo(me, cells) > MAX_WALK || shutsOutAMate(level, found, player, cells, exit.inward())
                    || hasOtherWorker(level, found, cells) || !canGetTo(found, me, cells, exit.inward())) continue;
            prey = player;
            frame = found;
            column = cells;
            inward = exit.inward();
            return true;
        }
        return false;
    }

    private static int travelDirection(ServerPlayer player) {
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        return Integer.signum(run.travelledCarriageIndex());
    }

    private static boolean isDoor(BuildFrame frame, BlockPos cell) {
        return frame.state(cell).getBlock() instanceof DoorBlock;
    }

    private static double distanceTo(Vec3 from, BlockPos cell) {
        double dx = cell.getX() + 0.5 - from.x, dz = cell.getZ() + 0.5 - from.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Another mob hunting {@code player} is past the exit: it stays open for that one. */
    private boolean shutsOutAMate(ServerLevel level, BuildFrame in, ServerPlayer player, BlockPos cells, int into) {
        return !level.getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(MATES_RANGE), other ->
                other != mob && other.isAlive() && other.getTarget() == player
                        && CarriageExits.beyond(in.toFrame(other.position()).x, cells, into)).isEmpty();
    }

    /** Read off the other mobs' own goals, so a worker that dies or unloads never keeps an exit to itself. */
    private boolean hasOtherWorker(ServerLevel level, BuildFrame in, BlockPos cells) {
        return !level.getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(MATES_RANGE), other ->
                other != mob && other.isAlive() && isShutting(other, in, cells)).isEmpty();
    }

    private static boolean isShutting(Mob other, BuildFrame in, BlockPos cells) {
        for (WrappedGoal wrapped : other.goalSelector.getAvailableGoals()) {
            if (wrapped.isRunning() && wrapped.getGoal() instanceof MobBlockExitGoal goal
                    && cells.equals(goal.column) && goal.frame.ship() == in.ship()) return true;
        }
        return false;
    }

    private boolean canGetTo(BuildFrame in, Vec3 me, BlockPos cells, int into) {
        if (distanceTo(me, cells) <= REACH || canWalkStraight(in, cells, into)) return true;
        Path path = mob.getNavigation().createPath(BlockPos.containing(standAt(in, cells, into)), 1);
        return path != null && path.canReach();
    }

    /**
     * Whether nothing stands between the mob and the exit. Asked before the path finder, which finds no way to a
     * bare spot on a moving carriage.
     */
    private boolean canWalkStraight(BuildFrame in, BlockPos cells, int into) {
        return CarriageExits.clearWalk(in.toFrame(mob.position()), standCell(cells, into), in::solid);
    }

    /** Two cells inside the exit: near enough to fill it, and out of its way. */
    private static BlockPos standCell(BlockPos cells, int into) {
        return cells.offset(2 * into, 0, 0);
    }

    private static Vec3 standAt(BuildFrame in, BlockPos cells, int into) {
        return in.toWorld(Vec3.atBottomCenterOf(standCell(cells, into)).add(0, BuildFrame.FEET_PROBE, 0));
    }

    @Override
    public boolean canContinueToUse() {
        return mob.level() instanceof ServerLevel level && ticks < MAX_TICKS && !frame.gone()
                && PlayerPrey.of(mob) == prey && !shut()
                && !CarriageExits.beyond(frame.toFrame(prey.position()).x, column, inward)
                && !shutsOutAMate(level, frame, prey, column, inward);
    }

    private boolean shut() {
        return CarriageExits.shut(column, frame::solid);
    }

    // ---- shutting it ----

    @Override
    public void start() {
        ticks = 0;
        placeCooldown = 0;
        placed = List.of();
        mob.getNavigation().stop();
        holdBlock();
    }

    /** In its hand from the moment it sets off. */
    private void holdBlock() {
        MobHand.show(mob, MobHand.Use.BLOCK_EXIT, new ItemStack(BuilderBlocks.of(frame.level(), mob).getBlock()), false);
    }

    @Override
    public void tick() {
        ticks++;
        if (placeCooldown > 0) placeCooldown--;
        holdBlock();
        Vec3 centre = frame.toWorld(Vec3.atCenterOf(column));
        mob.getLookControl().setLookAt(centre.x, centre.y, centre.z, 30.0F, 30.0F);
        Vec3 me = frame.toFrame(mob.position());
        boolean inTheWay = CarriageExits.beyond(me.x - inward * mob.getBbWidth() / 2.0, column, inward);
        if (distanceTo(me, column) > REACH || inTheWay) {
            Vec3 stand = standAt(frame, column, inward);
            if (inTheWay || canWalkStraight(frame, column, inward)) mob.getMoveControl().setWantedPosition(stand.x, stand.y, stand.z, SPEED);
            else if (ticks % REPATH_TICKS == 1) mob.getNavigation().moveTo(stand.x, stand.y, stand.z, SPEED);
            // Piglins and other brain mobs walk to this memory, which their fighting keeps pointing at the target.
            if (mob.getBrain().checkMemory(MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED)) {
                mob.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(stand, (float) SPEED, 1));
            }
            return;
        }
        mob.getNavigation().stop();
        mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        if (placeCooldown == 0 && MobHand.ready(mob, MobHand.Use.BLOCK_EXIT)) fillNext();
    }

    private void fillNext() {
        BlockPos next = frame.solid(column) ? column.above() : column;
        if (!MobBlockPlacing.place(mob, frame, next, BuilderBlocks.of(frame.level(), mob), InteractionHand.MAIN_HAND, true)) return;
        BlockPlacers.useBlock(mob);
        List<BlockPos> now = new ArrayList<>(placed);
        now.add(next);
        placed = List.copyOf(now);
        placeCooldown = MobBuildGoal.PLACE_INTERVAL;
    }

    @Override
    public void stop() {
        MobHand.hide(mob, MobHand.Use.BLOCK_EXIT);
        boolean done = !frame.gone() && shut();
        // Half an exit helps nobody: one block alone would still keep mobs out.
        if (!done) {
            for (BlockPos cell : placed) {
                if (MobBlockPlacing.takeBack(frame, cell, BuilderBlocks.of(frame.level(), mob))) BlockPlacers.returnBlock(mob);
            }
        }
        nextSearchTick = mob.tickCount + (done ? SEARCH_TICKS : GIVE_UP_COOLDOWN_TICKS);
        mob.getNavigation().stop();
        placed = List.of();
        column = null;
        prey = null;
    }
}
