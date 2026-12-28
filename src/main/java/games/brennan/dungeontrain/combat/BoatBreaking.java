package games.brennan.dungeontrain.combat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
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
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.slf4j.Logger;

/**
 * How a hostile mob breaks a boat, shared by {@link MobBreakBoatGoal} (its own) and {@link MobFreeAllyGoal}
 * (a friend's): from which level, where, and how hard it hits.
 *
 * <p>It hits as a player would: about nine quick punches bare-handed, fewer with a weapon or tool. The boat
 * takes ordinary damage from the mob, so it rocks, drops itself (and a chest boat its contents) and refuses
 * the hit wherever something protects it (a live tribute room).</p>
 */
final class BoatBreaking {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The Diff-Level mobs start freeing each other at. Below it a boat holds any mob. */
    static final int ALLY_LEVEL = 3;
    /** The Diff-Level they start breaking their own boat at. */
    static final int OWN_LEVEL = 7;

    /** The first hit lands this long after looking at the boat. */
    static final int FIRST_HIT_TICKS = 10;
    /** Ticks between hits: one arm swing. */
    static final int HIT_EVERY_TICKS = 6;
    /** A player's fist. The mob's own strength is left out, so only what it holds sets the speed. */
    static final float FIST_DAMAGE = 1.0F;
    /** What any tool adds at least, so a hoe still beats a fist. */
    static final float MIN_TOOL_BONUS = 1.0F;
    private static final float LOOK_STEP_DEGREES = 90.0F;

    private BoatBreaking() {}

    static boolean freesAllies(int diffLevel) {
        return diffLevel >= ALLY_LEVEL;
    }

    static boolean freesItself(int diffLevel) {
        return diffLevel >= OWN_LEVEL;
    }

    /** The level on the players' HUD: the furthest one's. */
    static int diffLevel(ServerLevel level) {
        return DifficultyProgression.currentTier(level);
    }

    /**
     * Whether a target is worth breaking a boat for. A PlayerMob can be a player's friend, sharing their
     * boat and fighting beside them, so it only does so to go after a player.
     */
    static boolean worthBreakingOut(boolean targetAlive, boolean playerMob, boolean targetIsPlayer) {
        return targetAlive && (!playerMob || targetIsPlayer);
    }

    static boolean isAfterSomeone(Mob mob) {
        LivingEntity target = mob.getTarget();
        return target != null
                && worthBreakingOut(target.isAlive(), mob instanceof PlayerMobEntity, target instanceof Player);
    }

    /** Mob griefing is on, and the mob is on the train or in a dimensional room. */
    static boolean allowedHere(ServerLevel level, Mob mob) {
        return EventHooks.canEntityGrief(level, mob) && onTrainOrInRoom(level, mob);
    }

    /** Read from the mob: a boat on a carriage can report its place in the carriage's own far-off frame. */
    private static boolean onTrainOrInRoom(ServerLevel level, Mob mob) {
        double x = mob.getX();
        double y = mob.getY();
        double z = mob.getZ();
        if (NearbyCarriages.at(level, x, y, z, CarriageDeck.HORIZONTAL_PADDING) != null) return true;
        // Rooms stand in the overworld only; the same spot in another dimension is not one.
        return level.dimension().equals(Level.OVERWORLD)
                && PortalCarriageEvents.isInsidePortalStructure(DungeonTrainWorldData.get(level).dims(), x, y, z);
    }

    /** Whether the {@code tick}-th tick spent on the boat (counted from 1) lands a hit. */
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

    /** Swing at {@code boat} once. {@code boatAt} is where its passenger sits, in the world's frame. */
    static void hit(ServerLevel level, Mob mob, Boat boat, BlockPos boatAt) {
        mob.swing(InteractionHand.MAIN_HAND);
        boat.hurt(mob.damageSources().mobAttack(mob), hitDamage(mob.getMainHandItem()));
        if (!boat.isRemoved()) return;
        // Remembered like a player's change, or the room's next copy would bring the boat back.
        if (level.dimension().equals(Level.OVERWORLD)) PortalCarriageEvents.markTouchedAt(level, boatAt);
        LOGGER.debug("[DungeonTrain] {} broke a boat at {}", mob.getUUID(), boatAt);
    }

    static void lookAt(Mob mob, Vec3 point) {
        mob.getLookControl().setLookAt(point.x, point.y, point.z, mob.getHeadRotSpeed(), LOOK_STEP_DEGREES);
        // Piglins and other brain mobs aim their head from this memory after goals run, at the target and
        // no steeper than 40 degrees; without it this aim stands. No-op for the rest.
        mob.getBrain().eraseMemory(MemoryModuleType.LOOK_TARGET);
    }
}
