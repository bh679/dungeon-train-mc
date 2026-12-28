package games.brennan.dungeontrain.combat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.train.NearbyCarriages;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.slf4j.Logger;

import java.util.EnumSet;

/**
 * A hostile mob stuck in a boat, with somebody to go after, looks down at it and hits it until it
 * breaks, as a player would: about nine quick punches bare-handed, fewer with a weapon or tool.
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
    /** The first hit lands this long after looking down. */
    static final int FIRST_HIT_TICKS = 10;
    /** Ticks between hits: one arm swing. */
    static final int HIT_EVERY_TICKS = 6;
    /** A player's fist. The mob's own strength is left out, so only what it holds sets the speed. */
    static final float FIST_DAMAGE = 1.0F;
    /** What any tool adds at least, so a hoe still beats a fist. */
    static final float MIN_TOOL_BONUS = 1.0F;
    private static final float LOOK_STEP_DEGREES = 90.0F;
    /** How far ahead of its feet the mob looks: the boat's floor just in front of it. */
    private static final double LOOK_AHEAD = 0.6;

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

    /** Whether the goal's {@code tick}-th tick (counted from 1) lands a hit. */
    static boolean hitsOn(int tick) {
        return tick >= FIRST_HIT_TICKS && (tick - FIRST_HIT_TICKS) % HIT_EVERY_TICKS == 0;
    }

    /** One hit's damage, what a player would do with the same item: a fist plus the item's own damage. */
    static float hitDamage(double heldDamage, boolean tool) {
        double bonus = tool ? Math.max(heldDamage, MIN_TOOL_BONUS) : Math.max(heldDamage, 0.0);
        return (float) (FIST_DAMAGE + bonus);
    }

    private static float hitDamage(ItemStack held) {
        double[] added = {0.0};
        held.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.is(Attributes.ATTACK_DAMAGE) && modifier.operation() == AttributeModifier.Operation.ADD_VALUE) {
                added[0] += modifier.amount();
            }
        });
        return hitDamage(added[0], held.has(DataComponents.TOOL));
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
        if (!(mob.level() instanceof ServerLevel level) || !(mob.getRootVehicle() instanceof Boat boat)) return;
        lookAtBoat(boat);
        if (!hitsOn(++ticks)) return;
        BlockPos at = mob.blockPosition();
        mob.swing(InteractionHand.MAIN_HAND);
        boat.hurt(mob.damageSources().mobAttack(mob), hitDamage(mob.getMainHandItem()));
        if (!boat.isRemoved()) return;
        // Remembered like a player's change, or the room's next copy would bring the boat back.
        if (level.dimension().equals(Level.OVERWORLD)) PortalCarriageEvents.markTouchedAt(level, at);
        LOGGER.debug("[DungeonTrain] MobBreakBoatGoal broke boat: mob={} at={} ticks={}", mob.getUUID(), at, ticks);
    }

    /** Aimed from the mob's own feet, for the same reason as {@link #onTrainOrInRoom}. */
    private void lookAtBoat(Boat boat) {
        Vec3 floor = mob.position().add(Vec3.directionFromRotation(0.0F, boat.getYRot()).scale(LOOK_AHEAD));
        // A boat turns its rider's head back to the rider's own facing every tick, so turn that too.
        mob.setYRot(boat.getYRot());
        mob.getLookControl().setLookAt(floor.x, floor.y, floor.z, mob.getHeadRotSpeed(), LOOK_STEP_DEGREES);
        // Piglins and other brain mobs aim their head from this memory after goals run, at the target and
        // no steeper than 40 degrees; without it this goal's aim stands. No-op for the rest.
        mob.getBrain().eraseMemory(MemoryModuleType.LOOK_TARGET);
    }
}
