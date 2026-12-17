package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.ship.sable.ProjectileRayCut;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Arrows and tridents hit a mob that has a carriage wall or floor close behind it, instead of passing
 * through it into the block. See {@link ProjectileRayCut}.
 */
@Mixin(AbstractArrow.class)
public abstract class AbstractArrowPlotHitMixin {

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/phys/HitResult;getLocation()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 dungeontrain$rayCutInWorld(HitResult hit, Operation<Vec3> original) {
        return ProjectileRayCut.inWorld(((AbstractArrow) (Object) this).level(), original.call(hit));
    }
}
