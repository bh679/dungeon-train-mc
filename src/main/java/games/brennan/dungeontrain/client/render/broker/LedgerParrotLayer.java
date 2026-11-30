package games.brennan.dungeontrain.client.render.broker;

import com.mojang.blaze3d.vertex.PoseStack;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import net.minecraft.client.model.ParrotModel;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ParrotRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.Parrot;

/**
 * The broker's parrot, drawn sitting on top of their hood in its rolled vanilla colour. Only a drawing:
 * there is no parrot entity, so nothing to feed, hit, leash or lose. It bobs while the broker has
 * just called a player over with news.
 */
public final class LedgerParrotLayer extends RenderLayer<BrokerEntity, VillagerModel<BrokerEntity>> {

    /** Parrot model units put its feet 1.5 blocks below its origin (as on a player's shoulder). */
    private static final float PARROT_FEET = 1.5f;
    /** Top of the hood in head space: the 10-pixel head plus the hat layer's 0.51 swell. */
    private static final float HOOD_TOP = 10.51f / 16f;

    private final ParrotModel model;

    public LedgerParrotLayer(RenderLayerParent<BrokerEntity, VillagerModel<BrokerEntity>> parent, EntityModelSet models) {
        super(parent);
        this.model = new ParrotModel(models.bakeLayer(ModelLayers.PARROT));
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int light, BrokerEntity broker,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        if (broker.isInvisible()) return;
        poseStack.pushPose();
        getParentModel().getHead().translateAndRotate(poseStack);
        float bob = broker.excitedTicks() > 0 ? -Math.abs(Mth.sin(ageInTicks * 0.6f)) * 0.08f : 0f;
        poseStack.translate(0.0f, -PARROT_FEET - HOOD_TOP + bob, 0.0f);
        var texture = ParrotRenderer.getVariantTexture(Parrot.Variant.byId(broker.parrotColour()));
        model.renderOnShoulder(poseStack, buffer.getBuffer(model.renderType(texture)), light,
            OverlayTexture.NO_OVERLAY, limbSwing, limbSwingAmount, 0.0f, 0.0f, broker.tickCount);
        poseStack.popPose();
    }
}
