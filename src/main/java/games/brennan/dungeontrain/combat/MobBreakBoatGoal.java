package games.brennan.dungeontrain.combat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.train.NearbyCarriages;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.slf4j.Logger;

import java.util.EnumSet;

/**
 * A hostile mob stuck in a boat, with somebody to go after, looks down and punches the boat apart.
 * Only on the train or in a dimensional room: anywhere else a boat holds a mob as it always has.
 *
 * <p>The boat takes ordinary damage from the mob, so it rocks, drops itself (and a chest boat its
 * contents) and refuses the hit wherever something protects it (a live tribute room). Respects mob
 * griefing. A mob with no target sits still, so one seated as decoration stays put until it notices
 * somebody.</p>
 */
public final class MobBreakBoatGoal extends Goal {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Above every attack goal: a skeleton stops shooting to free itself. */
    static final int PRIORITY = 0;
    /** The first hit lands this long after looking down, and each further one this long after the last. */
    static final int HIT_EVERY_TICKS = 10;
    /** A boat breaks past 40 damage at 10 a point and heals 1 a tick, so this takes four hits. */
    static final float HIT_DAMAGE = 2.0F;
    private static final float LOOK_STEP_DEGREES = 90.0F;

    private final Mob mob;
    private int ticks;

    private MobBreakBoatGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** Give a hostile {@code mob} the goal if it doesn't have it yet. */
    public static void attach(Mob mob) {
        if (mob.level().isClientSide() || !(mob instanceof Enemy)) return;
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof MobBreakBoatGoal) return;
        }
        mob.goalSelector.addGoal(PRIORITY, new MobBreakBoatGoal(mob));
    }

    /**
     * Whether a target is worth breaking out for. A PlayerMob can be a player's friend, sharing their
     * boat and fighting beside them, so it only breaks out to go after a player.
     */
    static boolean worthBreakingOut(boolean targetAlive, boolean playerMob, boolean targetIsPlayer) {
        return targetAlive && (!playerMob || targetIsPlayer);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        // The root, so a jockey's rider breaks out too. Cheapest test first: nearly every mob stops here.
        if (!mob.isPassenger() || !(mob.getRootVehicle() instanceof Boat)) return false;
        if (!(mob.level() instanceof ServerLevel level)) return false;
        LivingEntity target = mob.getTarget();
        if (target == null
                || !worthBreakingOut(target.isAlive(), mob instanceof PlayerMobEntity, target instanceof Player)) {
            return false;
        }
        return EventHooks.canEntityGrief(level, mob) && onTrainOrInRoom(level);
    }

    /** Read from the mob: a boat on a carriage can report its place in the carriage's own far-off frame. */
    private boolean onTrainOrInRoom(ServerLevel level) {
        double x = mob.getX();
        double y = mob.getY();
        double z = mob.getZ();
        if (NearbyCarriages.at(level, x, y, z, CarriageDeck.HORIZONTAL_PADDING) != null) return true;
        // Rooms stand in the overworld only; the same spot in another dimension is not one.
        return level.dimension().equals(Level.OVERWORLD)
                && PortalCarriageEvents.isInsidePortalStructure(DungeonTrainWorldData.get(level).dims(), x, y, z);
    }

    @Override
    public void start() {
        ticks = 0;
        mob.getNavigation().stop();
    }

    @Override
    public void tick() {
        lookDown();
        if (++ticks % HIT_EVERY_TICKS != 0) return;
        if (!(mob.level() instanceof ServerLevel level) || !(mob.getRootVehicle() instanceof Boat boat)) return;
        BlockPos at = mob.blockPosition();
        mob.swing(InteractionHand.MAIN_HAND);
        boat.hurt(mob.damageSources().mobAttack(mob), HIT_DAMAGE);
        if (!boat.isRemoved()) return;
        // Remembered like a player's change, or the room's next copy would bring the boat back.
        if (level.dimension().equals(Level.OVERWORLD)) PortalCarriageEvents.markTouchedAt(level, at);
        LOGGER.debug("[DungeonTrain] MobBreakBoatGoal broke boat: mob={} at={} ticks={}", mob.getUUID(), at, ticks);
    }

    private void lookDown() {
        Vec3 below = mob.position().subtract(0.0, 1.0, 0.0);
        mob.getLookControl().setLookAt(below.x, below.y, below.z, mob.getHeadRotSpeed(), LOOK_STEP_DEGREES);
        // Piglins and other brain mobs aim their head from this memory after goals run. No-op for the rest.
        mob.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new BlockPosTracker(below));
    }
}
