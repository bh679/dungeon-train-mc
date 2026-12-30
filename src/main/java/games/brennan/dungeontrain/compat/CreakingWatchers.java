package games.brennan.dungeontrain.compat;

import com.blackgear.vanillabackport.common.level.entities.mob.monster.creaking.Creaking;
import com.blackgear.vanillabackport.core.util.WorldUtilities;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * Whether a PlayerMob is looking at a Creaking. VanillaBackport asks this of real players only
 * ({@code Creaking.checkCanMove}); the rules here are the ones it uses for them, so a PlayerMob's stare
 * freezes a Creaking exactly as a player's does. It only freezes: waking a dormant Creaking stays with
 * the Creaking's own code.
 */
public final class CreakingWatchers {

    /** A dormant Creaking only reacts to a look from within 12 blocks. */
    static final double DORMANT_RANGE_SQR = 144.0;

    /** How far off the line to the Creaking a look may be, as VanillaBackport passes it for players. */
    private static final double LOOK_TOLERANCE = 0.5;

    private CreakingWatchers() {}

    /** Reads the living entities the Creaking already senses, so it adds no world scan. */
    public static boolean isWatchedByPlayerMob(Creaking creaking) {
        List<LivingEntity> nearby = creaking.getBrain()
            .getMemory(MemoryModuleType.NEAREST_LIVING_ENTITIES).orElse(List.of());
        for (LivingEntity entity : nearby) {
            if (entity instanceof PlayerMobEntity mob && isWatching(mob, creaking)) return true;
        }
        return false;
    }

    /** An active Creaking freezes at any range it senses; a dormant one only close up. */
    static boolean inFreezeRange(boolean active, double distanceSqr) {
        return active || distanceSqr < DORMANT_RANGE_SQR;
    }

    private static boolean isWatching(PlayerMobEntity mob, Creaking creaking) {
        return mob.isAlive()
            && inFreezeRange(creaking.isActive(), mob.distanceToSqr(creaking))
            && creaking.canAttack(mob)
            && !creaking.isAlliedTo(mob)
            && !mob.getItemBySlot(EquipmentSlot.HEAD).is(Items.CARVED_PUMPKIN)
            && isLookingAt(mob, creaking);
    }

    private static boolean isLookingAt(PlayerMobEntity mob, Creaking creaking) {
        double eyes = creaking.getEyeY();
        double feet = creaking.getY();
        // The watched mob goes first, the watcher second.
        return WorldUtilities.EntityUtils.isLookingAtMe(creaking, mob, LOOK_TOLERANCE, false, true,
            eyes, feet + 0.5 * creaking.getScale(), (eyes + feet) / 2.0);
    }
}
