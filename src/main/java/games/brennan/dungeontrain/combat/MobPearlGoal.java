package games.brennan.dungeontrain.combat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.difficulty.PearlThrowers;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.train.DeckLandingCell;
import games.brennan.dungeontrain.train.NearbyCarriages;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.slf4j.Logger;

import java.util.Optional;

/**
 * A mob that rolled ender pearls ({@link PearlThrowers}) throws one at a player it can see but is too far from to
 * hit. The pearl is vanilla's own, which already moves its thrower to where it lands, unhurt. Works from beside
 * the train too, so a mob that fell off can come back.
 *
 * <p>It claims neither movement nor aim: the mob keeps coming while the pearl flies. Once it has landed, a mob
 * left inside a block is moved to the nearest clear spot. Only for mobs that fight hand to hand, never into a
 * tribute room, and never into or out of a dimensional carriage.</p>
 */
public final class MobPearlGoal extends Goal {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int PRIORITY = 0;
    static final double MIN_RANGE = 8.0;
    static final double MAX_RANGE = 32.0;
    /** How long a player must stay in range and in sight before the first throw. */
    static final int AIM_TICKS = 40;
    static final int COOLDOWN_TICKS = 200;
    /** How far short of the player it aims: beside them, not on top of them. */
    private static final double SHORT_OF_TARGET = 1.5;
    /** A player's own throwing strength. */
    static final float THROW_SPEED = 1.5F;
    private static final float INACCURACY = 1.0F;
    /** Vanilla's pull and drag on a thrown pearl, each tick. */
    static final double GRAVITY = 0.03;
    static final double DRAG = 0.99;
    /** Longest a pearl is followed. */
    private static final int MAX_FLIGHT_TICKS = 100;
    private static final int LOOK_EVERY_TICKS = 10;
    private static final double STEEPEST = Math.toRadians(45);
    private static final double PITCH_STEP = Math.toRadians(0.5);

    private final Mob mob;
    private int nextLookTick;
    private int nextThrowTick;
    private int inSightSince = -1;
    private ThrownEnderpearl pearl;
    private int flightTicks;

    private MobPearlGoal(Mob mob) {
        this.mob = mob;
    }

    /** Give {@code mob} the goal if it has pearls to throw and doesn't have it yet. */
    static void attach(Mob mob) {
        if (mob.level().isClientSide() || PearlThrowers.pearlsLeft(mob) <= 0) return;
        MobTrickGoals.addOnce(mob, PRIORITY, MobPearlGoal.class, MobPearlGoal::new);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    // ---- throwing ----

    @Override
    public boolean canUse() {
        if (mob.tickCount < nextLookTick || PearlThrowers.pearlsLeft(mob) <= 0) return false;
        nextLookTick = mob.tickCount + LOOK_EVERY_TICKS;
        ServerPlayer player = PlayerPrey.of(mob);
        if (player == null || !worthAThrow(mob.distanceTo(player)) || MobBuildGoal.fightsFromRange(mob)
                || mob.isPassenger() || !mob.getSensing().hasLineOfSight(player)) {
            inSightSince = -1;
            return false;
        }
        if (inSightSince < 0) inSightSince = mob.tickCount;
        return mob.tickCount - inSightSince >= AIM_TICKS && mob.tickCount >= nextThrowTick
                && sameSide((ServerLevel) mob.level(), player);
    }

    static boolean worthAThrow(double distance) {
        return distance >= MIN_RANGE && distance <= MAX_RANGE;
    }

    /** Neither is in a tribute room or a hallway carriage, and both or neither are in a dimensional carriage. */
    private boolean sameSide(ServerLevel level, ServerPlayer player) {
        if (keepsPearlsOut(level, mob) || keepsPearlsOut(level, player)) return false;
        return inRoom(level, mob) == inRoom(level, player);
    }

    private static boolean keepsPearlsOut(ServerLevel level, Entity at) {
        if (TributeRoomRegistry.at(level.dimension(), at.blockPosition()) != null) return true;
        Trains.Carriage group = NearbyCarriages.at(level, at.getX(), at.getY(), at.getZ(), 0.0);
        return group != null && PortalCarriageSelection.isPortalGroup(level, group.provider().getPIdx());
    }

    private static boolean inRoom(ServerLevel level, Entity at) {
        // Rooms stand in the overworld only; the same spot in another dimension is not one.
        return level.dimension().equals(Level.OVERWORLD)
                && PortalCarriageEvents.isInsidePortalStructure(DungeonTrainWorldData.get(level).dims(),
                        at.getX(), at.getY(), at.getZ());
    }

    @Override
    public void start() {
        flightTicks = 0;
        ServerPlayer player = PlayerPrey.of(mob);
        if (player == null) return;
        ServerLevel level = (ServerLevel) mob.level();
        nextThrowTick = mob.tickCount + COOLDOWN_TICKS;
        ThrownEnderpearl thrown = new ThrownEnderpearl(level, mob);
        Vec3 toward = player.position().subtract(thrown.position());
        double flat = Math.max(toward.horizontalDistance(), 1.0e-3);
        double pitch = pitchFor(flat - SHORT_OF_TARGET, toward.y);
        thrown.shoot(toward.x / flat * Math.cos(pitch), Math.sin(pitch), toward.z / flat * Math.cos(pitch),
                THROW_SPEED, INACCURACY);
        if (!level.addFreshEntity(thrown)) return;
        pearl = thrown;
        PearlThrowers.usePearl(mob);
        mob.getLookControl().setLookAt(player, 30.0F, 30.0F);
        mob.swing(InteractionHand.MAIN_HAND);
        level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.ENDER_PEARL_THROW, SoundSource.HOSTILE,
                0.5F, 0.4F / (mob.getRandom().nextFloat() * 0.4F + 0.8F));
        LOGGER.debug("[DungeonTrain] {} threw an ender pearl at {} from {}, {} left", mob.getUUID(),
                player.getGameProfile().getName(), mob.position(), PearlThrowers.pearlsLeft(mob));
    }

    /**
     * The angle (radians, up is positive) that brings a pearl nearest to {@code rise} above its start after
     * {@code flat} blocks: the lowest such throw, to stay under a carriage roof.
     */
    static double pitchFor(double flat, double rise) {
        double best = 0.0;
        double bestMiss = Double.MAX_VALUE;
        for (double pitch = -STEEPEST; pitch <= STEEPEST; pitch += PITCH_STEP) {
            double miss = Math.abs(riseAfter(flat, pitch) - rise);
            if (miss < bestMiss - 1.0e-9) {
                best = pitch;
                bestMiss = miss;
            }
        }
        return best;
    }

    /** How far above its start a pearl thrown at {@code pitch} is once it has covered {@code flat} blocks. */
    static double riseAfter(double flat, double pitch) {
        double along = Math.cos(pitch) * THROW_SPEED, up = Math.sin(pitch) * THROW_SPEED;
        double x = 0.0, y = 0.0;
        for (int tick = 0; tick < MAX_FLIGHT_TICKS; tick++) {
            if (x + along >= flat) return y + up * Math.max(0.0, flat - x) / along;
            x += along;
            y += up;
            along *= DRAG;
            up = up * DRAG - GRAVITY;
        }
        return y;
    }

    // ---- landing ----

    @Override
    public boolean canContinueToUse() {
        return pearl != null && !pearl.isRemoved() && ++flightTicks < MAX_FLIGHT_TICKS;
    }

    @Override
    public void stop() {
        boolean landed = pearl != null && pearl.isRemoved();
        pearl = null;
        if (landed && mob.isAlive() && mob.level() instanceof ServerLevel level) settle(level);
    }

    /** Out of any block the landing left it in: a pearl fits where a mob does not. */
    private void settle(ServerLevel level) {
        mob.getNavigation().stop();
        Trains.Carriage group = NearbyCarriages.at(level, mob.getX(), mob.getY(), mob.getZ(), CarriageDeck.HORIZONTAL_PADDING);
        if (group != null && group.ship() instanceof SableManagedShip ship) {
            BuildFrame frame = new BuildFrame(level, ship);
            if (!frame.gone() && wedged(frame)) {
                clearCell(frame).ifPresent(cell -> moveTo(frame.toWorld(Vec3.atBottomCenterOf(cell))));
            }
            return;
        }
        if (level.noCollision(mob)) return;
        level.findFreePosition(mob, Shapes.create(mob.getBoundingBox().inflate(1.0)),
                mob.getBoundingBox().getCenter(), mob.getBbWidth(), mob.getBbHeight(), mob.getBbWidth())
                .ifPresent(centre -> moveTo(centre.subtract(0.0, mob.getBbHeight() / 2.0, 0.0)));
    }

    private void moveTo(Vec3 to) {
        mob.teleportTo(to.x, to.y, to.z);
        mob.resetFallDistance();
    }

    private boolean wedged(BuildFrame frame) {
        AABB world = mob.getBoundingBox().deflate(1.0e-3);
        AABB box = new AABB(frame.toFrame(world.getMinPosition()), frame.toFrame(world.getMaxPosition()));
        return BlockPos.betweenClosedStream(box).anyMatch(cell -> frame.state(cell)
                .getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs().stream()
                .anyMatch(part -> part.move(cell).intersects(box)));
    }

    private Optional<BlockPos> clearCell(BuildFrame frame) {
        BlockPos at = frame.feetCell(mob);
        int tall = (int) Math.ceil(mob.getBbHeight());
        return DeckLandingCell.find(at, at.getY() - 3, at.getY() + 3, at.getY(), cell -> {
            if (!frame.solid(cell.below())) return false;
            for (int up = 0; up < tall; up++) {
                if (frame.solid(cell.above(up)) || !frame.state(cell.above(up)).getFluidState().isEmpty()) return false;
            }
            return true;
        });
    }
}
