package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.portal.ClientPortalRoomHide;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Leaves out whatever stands in a hidden dimensional room, or it would float in the land drawn there. */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherRoomHideMixin {

    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$skipInHiddenRoom(Entity entity, Frustum frustum, double camX, double camY, double camZ,
                                               CallbackInfoReturnable<Boolean> cir) {
        if (ClientPortalRoomHide.hides(entity.getBlockX(), entity.getBlockY(), entity.getBlockZ())) {
            cir.setReturnValue(false);
        }
    }
}
