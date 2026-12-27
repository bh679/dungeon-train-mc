package games.brennan.dungeontrain.mixin.vista;

import com.mojang.blaze3d.vertex.PoseStack;
import games.brennan.dungeontrain.client.live.OfflinePrompt;
import net.mehvahdjukaar.moonlight.api.util.math.Vec2i;
import net.mehvahdjukaar.vista.client.renderer.TvBlockEntityRenderer;
import net.mehvahdjukaar.vista.common.tv.TVBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A placed TV looping a finished stream's footage gets {@link OfflinePrompt} over it. Right after Vista
 * draws the screen its pose is still at the screen's centre, joined TVs included.
 */
@Mixin(value = TvBlockEntityRenderer.class, remap = false)
public abstract class TvBlockEntityRendererMixin {

    /** Vista's screen pixels per block, the scale its own quad uses. */
    @Unique private static final float DUNGEONTRAIN$PIXELS_PER_BLOCK = 16f;

    @Inject(
        method = "render(Lnet/mehvahdjukaar/vista/common/tv/TVBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
        at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/mehvahdjukaar/vista/client/renderer/TvBlockEntityRenderer;addQuad(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFFFFFFI)V"))
    private void dungeontrain$offlinePrompt(TVBlockEntity tv, float partialTick, PoseStack poseStack,
                                            MultiBufferSource buffer, int light, int overlay, CallbackInfo ci) {
        if (!OfflinePrompt.take()) return;
        Vec2i size = tv.getScreenPixelSize();
        OfflinePrompt.drawInWorld(poseStack, buffer,
            size.x() / DUNGEONTRAIN$PIXELS_PER_BLOCK, size.y() / DUNGEONTRAIN$PIXELS_PER_BLOCK);
    }
}
