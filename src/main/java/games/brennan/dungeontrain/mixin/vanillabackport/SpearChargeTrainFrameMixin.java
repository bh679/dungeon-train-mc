package games.brennan.dungeontrain.mixin.vanillabackport;

import com.blackgear.vanillabackport.common.level.components.KineticWeapon;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import games.brennan.dungeontrain.compat.SpearChargeFrame;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Lets a spear charge on a moving train hurt what it hits whichever way the train is going. Both
 * speed readings in the charge (the attacker's and each target's) go through
 * {@link SpearChargeFrame}, so they compare in the frame of the attacker's carriage.
 */
@Mixin(value = KineticWeapon.class, remap = false)
public abstract class SpearChargeTrainFrameMixin {

    @WrapOperation(method = "damageEntities", at = @At(value = "INVOKE",
        target = "Lcom/blackgear/vanillabackport/common/level/components/KineticWeapon;"
            + "getMotion(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 dungeontrain$motionInTrainFrame(Entity measured, Operation<Vec3> original,
                                                @Local(argsOnly = true) LivingEntity attacker) {
        return SpearChargeFrame.motion(measured, original.call(measured), attacker);
    }
}
