package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.combat.GearWearCurve;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.ArmorHurtEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;

/**
 * A mob's big hits wear a player's armour and shield along {@link GearWearCurve} instead of
 * one-for-one. Only durability changes: the damage dealt and blocked is untouched, and wear from
 * other players, fire and the like stays vanilla. Runs late so it softens what other handlers set.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MobGearWearEvents {

    private MobGearWearEvents() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onArmorHurt(ArmorHurtEvent event) {
        if (!isMobHittingPlayer(event.getEntity(), event.getDamageSource())) return;
        for (EquipmentSlot slot : event.getArmorMap().keySet()) {
            event.setNewDamage(slot, GearWearCurve.armorWear(event.getNewDamage(slot)));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onShieldBlock(LivingShieldBlockEvent event) {
        if (!event.getBlocked() || !isMobHittingPlayer(event.getEntity(), event.getDamageSource())) return;
        event.setShieldDamage(GearWearCurve.shieldWear(event.shieldDamage()));
    }

    /** Counts a mob's arrows and explosions too: the source's entity is whoever caused the damage. */
    private static boolean isMobHittingPlayer(LivingEntity wearer, DamageSource source) {
        return wearer instanceof Player
                && source.getEntity() instanceof LivingEntity attacker
                && !(attacker instanceof Player);
    }
}
