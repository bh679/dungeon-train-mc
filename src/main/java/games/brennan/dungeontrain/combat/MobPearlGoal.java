package games.brennan.dungeontrain.combat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.difficulty.PearlThrowers;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.train.NearbyCarriages;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3dc;
import org.joml.primitives.AABBdc;
import org.slf4j.Logger;

/**
 * A mob that rolled ender pearls ({@link PearlThrowers}) throws them ({@link MobPearl}) for two things:
 * <ul>
 *   <li><b>To close in:</b> a mob that fights hand to hand and has no Speed, at a player it can see but is too far
 *       from to hit. With Speed it gets there on foot.</li>
 *   <li><b>To get back on:</b> any mob knocked off the train, up onto the nearest carriage.</li>
 * </ul>
 *
 * <p>It claims neither movement nor aim: the mob keeps coming while the pearl flies. Never into a tribute room, and
 * never into or out of a dimensional carriage. Where it aims is {@link PearlAim}.</p>
 */
public final class MobPearlGoal extends Goal {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int PRIORITY = 0;
    static final double MIN_RANGE = 8.0;
    static final double MAX_RANGE = 32.0;
    /** How long a player must stay in range and in sight before the first throw. */
    static final int AIM_TICKS = 40;
    static final int COOLDOWN_TICKS = 200;
    /** Sooner after a throw back to the train: it is driving away. */
    static final int RETURN_COOLDOWN_TICKS = 60;
    /** How far from the train a mob still throws itself back. */
    static final double RETURN_RANGE = 24.0;
    /** Looks in a row off the train before it counts as knocked off, not jumping. */
    private static final int LOOKS_OFF = 2;
    private static final double ABOARD_MARGIN = 0.5;
    /** Keeps the landing clear of a carriage group's ends. */
    private static final double END_MARGIN = 3.0;
    /** How far below a carriage group's top to look for somewhere to stand. */
    private static final int LANDING_SCAN = 12;
    /** How far short of the player it aims: beside them, not on top of them. */
    private static final double SHORT_OF_TARGET = 1.5;
    private static final float INACCURACY = 1.0F;
    private static final int LOOK_EVERY_TICKS = 10;
    private static final double TICKS_PER_SECOND = 20.0;

    private final Mob mob;
    private int nextLookTick;
    private int nextThrowTick;
    private int inSightSince = -1;
    private boolean wasAboard;
    private int looksOff;

    private MobPearlGoal(Mob mob) {
        this.mob = mob;
    }

    /** Give {@code mob} the goal if it has pearls to throw and doesn't have it yet. */
    static void attach(Mob mob) {
        if (mob.level().isClientSide() || PearlThrowers.pearlsLeft(mob) <= 0) return;
        MobTrickGoals.addOnce(mob, PRIORITY, MobPearlGoal.class, MobPearlGoal::new);
    }

    @Override
    public boolean canUse() {
        if (mob.tickCount < nextLookTick || PearlThrowers.pearlsLeft(mob) <= 0) return false;
        nextLookTick = mob.tickCount + LOOK_EVERY_TICKS;
        ServerLevel level = (ServerLevel) mob.level();
        noteWhetherAboard(level);
        if (mob.isPassenger()) return false;
        return knockedOff() ? throwBackAboard(level) : closeIn(level);
    }

    /** All of it happens in {@link #canUse}: the pearl does the rest by itself. */
    @Override
    public boolean canContinueToUse() {
        return false;
    }

    // ---- closing in ----

    private boolean closeIn(ServerLevel level) {
        ServerPlayer player = PlayerPrey.of(mob);
        if (player == null || !worthAThrow(mob.distanceTo(player)) || mob.hasEffect(MobEffects.MOVEMENT_SPEED)
                || MobBuildGoal.fightsFromRange(mob) || !mob.getSensing().hasLineOfSight(player)) {
            inSightSince = -1;
            return false;
        }
        if (inSightSince < 0) inSightSince = mob.tickCount;
        if (mob.tickCount - inSightSince < AIM_TICKS || mob.tickCount < nextThrowTick || !sameSide(level, player)) return false;
        Vec3 drift = trainStep(NearbyCarriages.at(level, player.getX(), player.getY(), player.getZ(), ABOARD_MARGIN));
        Vec3 beside = player.position().subtract(mob.position()).multiply(1, 0, 1).normalize().scale(SHORT_OF_TARGET);
        return throwAt(level, PearlAim.direct(MobPearl.startOf(mob), player.position().subtract(beside), drift), COOLDOWN_TICKS);
    }

    static boolean worthAThrow(double distance) {
        return distance >= MIN_RANGE && distance <= MAX_RANGE;
    }

    // ---- getting back on ----

    private void noteWhetherAboard(ServerLevel level) {
        boolean aboard = NearbyCarriages.at(level, mob.getX(), mob.getY(), mob.getZ(), ABOARD_MARGIN) != null;
        if (aboard) wasAboard = true;
        looksOff = aboard ? 0 : looksOff + 1;
    }

    private boolean knockedOff() {
        return wasAboard && looksOff >= LOOKS_OFF;
    }

    private boolean throwBackAboard(ServerLevel level) {
        if (mob.tickCount < nextThrowTick || keepsPearlsOut(level, mob) || inRoom(level, mob)) return false;
        LivingEntity target = mob.getTarget();
        // Its target is off the train too: the fight is down here.
        if (target != null && NearbyCarriages.at(level, target.getX(), target.getY(), target.getZ(), ABOARD_MARGIN) == null) return false;
        for (ManagedShip near : NearbyCarriages.nearestTwo(level, mob.getX(), mob.getY(), mob.getZ(), RETURN_RANGE)) {
            Vec3 landing = near instanceof SableManagedShip ship ? landingOn(new BuildFrame(level, ship)) : null;
            if (landing == null) continue;
            Trains.Carriage group = NearbyCarriages.at(level, landing.x, landing.y, landing.z, ABOARD_MARGIN);
            if (group == null || PortalCarriageSelection.isPortalGroup(level, group.provider().getPIdx())) continue;
            if (throwAt(level, PearlAim.lob(MobPearl.startOf(mob), landing, trainStep(group)), RETURN_COOLDOWN_TICKS)) return true;
        }
        return false;
    }

    /** The highest spot to stand on, on the middle line of the carriages, level with the mob; null if there is none. */
    private Vec3 landingOn(BuildFrame frame) {
        if (frame.gone()) return null;
        AABBdc box = frame.ship().worldAABB();
        if (box.maxX() - box.minX() < 2 * END_MARGIN) return null;
        double x = Mth.clamp(mob.getX(), box.minX() + END_MARGIN, box.maxX() - END_MARGIN);
        BlockPos top = BlockPos.containing(frame.toFrame(new Vec3(x, box.maxY() + 1.0, (box.minZ() + box.maxZ()) / 2.0)));
        for (int down = 0; down <= LANDING_SCAN; down++) {
            BlockPos floor = top.below(down);
            if (frame.solid(floor)) return frame.toWorld(Vec3.atBottomCenterOf(floor.above()));
        }
        return null;
    }

    // ---- throwing ----

    /** How far {@code group} moves each tick; nothing for no train. */
    private static Vec3 trainStep(Trains.Carriage group) {
        if (group == null) return Vec3.ZERO;
        Vector3dc speed = group.provider().getTargetVelocity();
        return new Vec3(speed.x(), speed.y(), speed.z()).scale(1.0 / TICKS_PER_SECOND);
    }

    private boolean throwAt(ServerLevel level, PearlAim.Throw aim, int cooldown) {
        if (aim == null) return false;
        Vec3 direction = aim.direction();
        nextThrowTick = mob.tickCount + cooldown;
        MobPearl thrown = new MobPearl(level, mob);
        thrown.shoot(direction.x, direction.y, direction.z, (float) aim.speed(), INACCURACY);
        if (!level.addFreshEntity(thrown)) return false;
        PearlThrowers.usePearl(mob);
        mob.getLookControl().setLookAt(mob.getEyePosition().add(direction));
        mob.swing(InteractionHand.MAIN_HAND);
        level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.ENDER_PEARL_THROW, SoundSource.HOSTILE,
                0.5F, 0.4F / (mob.getRandom().nextFloat() * 0.4F + 0.8F));
        LOGGER.debug("[DungeonTrain] {} threw an ender pearl from {}, back aboard={}, {} left", mob.getUUID(),
                mob.position(), knockedOff(), PearlThrowers.pearlsLeft(mob));
        return true;
    }

    // ---- where pearls may go ----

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
}
