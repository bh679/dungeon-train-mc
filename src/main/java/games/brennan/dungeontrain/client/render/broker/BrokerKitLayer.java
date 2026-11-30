package games.brennan.dungeontrain.client.render.broker;

import com.mojang.blaze3d.vertex.PoseStack;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;

/**
 * The broker's kit drawn over his recoloured robe: brass spectacles, the quill in his hood, the ledger
 * satchel and ink-stained fingers. DT's own pixels, on the villager layout, like a profession overlay.
 */
public final class BrokerKitLayer extends RenderLayer<BrokerEntity, VillagerModel<BrokerEntity>> {

    private static final ResourceLocation KIT =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/entity/broker/kit.png");

    public BrokerKitLayer(RenderLayerParent<BrokerEntity, VillagerModel<BrokerEntity>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int light, BrokerEntity broker,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        if (broker.isInvisible()) return;
        renderColoredCutoutModel(getParentModel(), KIT, poseStack, buffer, light, broker, -1);
    }
}
