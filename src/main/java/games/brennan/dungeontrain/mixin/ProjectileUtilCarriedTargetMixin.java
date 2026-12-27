package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import games.brennan.dungeontrain.ship.sable.CarriedTargetSweep;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

/**
 * Shots toward the back of a moving train hit mobs the train carried onto them between ticks. See
 * {@link CarriedTargetSweep}. Both arrows and thrown items find their target through this overload.
 *
 * <p>Sable {@code @Redirect}s the same call to handle plot coordinates; wrapping it keeps that redirect.
 * Server side only, as the server decides what was hit.</p>
 */
@Mixin(ProjectileUtil.class)
public abstract class ProjectileUtilCarriedTargetMixin {

    @WrapOperation(
        method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;clip(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Ljava/util/Optional;"))
    private static Optional<Vec3> dungeontrain$hitCarriedTarget(AABB box, Vec3 from, Vec3 to,
                                                                Operation<Optional<Vec3>> original,
                                                                @Local(argsOnly = true) Level level,
                                                                @Local(argsOnly = true) Entity projectile,
                                                                @Local(ordinal = 2) Entity target) {
        Optional<Vec3> hit = original.call(box, from, to);
        if (hit.isPresent() || level.isClientSide) return hit;
        return CarriedTargetSweep.clip(projectile, target, box, from, to);
    }
}
