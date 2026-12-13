package games.brennan.dungeontrain.client.render.archivebot;

import com.mojang.blaze3d.vertex.PoseStack;
import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import games.brennan.dungeontrain.archivebot.ArchiveBotHat;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;

/** The hat a bot rolled, if any, drawn in the head's pose so it follows every tilt, bob and nod. */
final class ArchiveBotHatLayer extends RenderLayer<ArchiveBotEntity, ArchiveBotModel> {

    private static final RenderType HATS = RenderType.entityCutoutNoCull(ArchiveBotRenderer.HAT_TEXTURE);

    private final ArchiveBotHatModel model;

    ArchiveBotHatLayer(RenderLayerParent<ArchiveBotEntity, ArchiveBotModel> parent, EntityModelSet models) {
        super(parent);
        this.model = new ArchiveBotHatModel(models.bakeLayer(ArchiveBotClient.HATS_LAYER));
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int light, ArchiveBotEntity robot,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        ArchiveBotHat hat = robot.hat();
        if (hat == ArchiveBotHat.NONE || robot.isInvisible()) {
            return;
        }
        model.prepare(hat, ageInTicks, limbSwing);
        poseStack.pushPose();
        getParentModel().root().translateAndRotate(poseStack);
        getParentModel().head().translateAndRotate(poseStack);
        model.renderToBuffer(poseStack, buffers.getBuffer(HATS), light,
                LivingEntityRenderer.getOverlayCoords(robot, 0.0f), -1);
        poseStack.popPose();
    }
}
