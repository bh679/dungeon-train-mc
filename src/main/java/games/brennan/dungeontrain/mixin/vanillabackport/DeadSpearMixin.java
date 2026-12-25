package games.brennan.dungeontrain.mixin.vanillabackport;

import com.blackgear.vanillabackport.common.level.components.KineticWeapon;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A dead mob's lowered spear hurts nobody.
 *
 * <p>A mob killed in the middle of a spear charge stays in the world for 20 ticks while it falls over.
 * Its AI stops, so nothing ends the item use, and VanillaBackport's {@code damageEntities} never asks
 * whether the attacker is alive: a player who walked at the body was speared by it (WGGXGFZ3).</p>
 */
@Mixin(value = KineticWeapon.class, remap = false)
public abstract class DeadSpearMixin {

    @Inject(method = "damageEntities", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$deadHoldNoSpear(ItemStack stack, int ticksRemaining, LivingEntity attacker,
                                              EquipmentSlot slot, CallbackInfo ci) {
        if (attacker.isDeadOrDying()) ci.cancel();
    }
}
