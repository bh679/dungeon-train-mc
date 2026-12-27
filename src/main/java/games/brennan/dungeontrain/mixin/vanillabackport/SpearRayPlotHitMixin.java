package games.brennan.dungeontrain.mixin.vanillabackport;

import com.blackgear.vanillabackport.core.util.ProjectileUtils;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.Sable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Lets spear stabs land on the train.
 *
 * <p>A VanillaBackport spear (jab and charge alike) finds its targets with its own ray in
 * {@link ProjectileUtils}: it clips blocks from the eye to full reach, cuts the ray at the block hit's
 * location, then looks for mobs along what is left. On a Sable carriage that clip returns the block's
 * location in plot coordinates (x near 20.48M), so a stab with any carriage block behind the mob (the
 * floor under its legs, the wall behind it) swept a ray bent off toward the plot and hit nothing.</p>
 *
 * <p>Both places that cut a ray at a block hit read the location through Sable's projection, which
 * gives a carriage block's current world position and leaves a world hit as it is. The block hit that
 * VanillaBackport hands back (crosshair, block use) is untouched, and carriage walls still stop a stab,
 * now at the right place. See {@code reference_sable_clip_plot_coordinates} (#2922).</p>
 */
@Mixin(value = ProjectileUtils.class, remap = false)
public abstract class SpearRayPlotHitMixin {

    private static final String GET_LOCATION =
        "Lnet/minecraft/world/phys/BlockHitResult;getLocation()Lnet/minecraft/world/phys/Vec3;";

    @WrapOperation(
        method = "getHitEntitiesAlong(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;"
            + "Lnet/minecraft/world/phys/Vec3;Ljava/util/function/Predicate;Lnet/minecraft/world/phys/Vec3;"
            + "FLnet/minecraft/world/level/ClipContext$Block;)Lcom/mojang/datafixers/util/Either;",
        at = @At(value = "INVOKE", target = GET_LOCATION)
    )
    private static Vec3 dungeontrain$rayCutInWorld(BlockHitResult hit, Operation<Vec3> original,
                                                   @Local(argsOnly = true) Entity source) {
        return dungeontrain$toWorld(source.level(), original.call(hit));
    }

    @WrapOperation(method = "getManyEntityHitResult",
        at = @At(value = "INVOKE", target = GET_LOCATION))
    private static Vec3 dungeontrain$marginCutInWorld(BlockHitResult hit, Operation<Vec3> original,
                                                      @Local(argsOnly = true) Level level) {
        return dungeontrain$toWorld(level, original.call(hit));
    }

    private static Vec3 dungeontrain$toWorld(Level level, Vec3 location) {
        return Sable.HELPER.projectOutOfSubLevel(level, location);
    }
}
