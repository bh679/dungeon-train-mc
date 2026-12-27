package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import games.brennan.dungeontrain.ship.sable.ProjectileRayCut;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The same fix as {@link AbstractArrowPlotHitMixin} for everything that finds its target through
 * {@link ProjectileUtil}: snowballs, potions, fireballs, shulker bullets, fireworks, fishing hooks.
 * See {@link ProjectileRayCut}.
 */
@Mixin(ProjectileUtil.class)
public abstract class ProjectileUtilPlotHitMixin {

    @WrapOperation(method = "getHitResult", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/phys/HitResult;getLocation()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 dungeontrain$rayCutInWorld(HitResult hit, Operation<Vec3> original,
                                                   @Local(argsOnly = true) Level level) {
        return ProjectileRayCut.inWorld(level, original.call(hit));
    }
}
