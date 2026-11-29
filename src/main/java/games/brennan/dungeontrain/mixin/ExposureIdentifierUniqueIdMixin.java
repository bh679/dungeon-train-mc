package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.compat.photo.album.ExposureIdGuard;
import io.github.mortuusars.exposure.world.level.storage.ExposureIdentifier;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A new photo never takes an id its world already holds a picture under ({@link ExposureIdGuard}).
 * Exposure names a shot {@code <name>_<game time>}, and a world woken from a nap starts its clock
 * again, so a new shot could land on a carried photo's id and replace its picture.
 */
@Mixin(value = ExposureIdentifier.class, remap = false)
public abstract class ExposureIdentifierUniqueIdMixin {

    @Inject(method = "createId(Lnet/minecraft/world/entity/Entity;[Ljava/lang/String;)Ljava/lang/String;",
            at = @At("RETURN"), cancellable = true, require = 0)
    private static void dungeontrain$uniqueInWorld(Entity entity, String[] parts, CallbackInfoReturnable<String> cir) {
        String id = cir.getReturnValue();
        String unique = ExposureIdGuard.unique(entity, id);
        if (!unique.equals(id)) cir.setReturnValue(unique);
    }
}
