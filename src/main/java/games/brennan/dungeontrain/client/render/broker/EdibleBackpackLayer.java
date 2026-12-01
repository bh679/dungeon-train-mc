package games.brennan.dungeontrain.client.render.broker;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import games.brennan.dungeontrain.trader.broker.PackSwing;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * The Riding Trader's Edible Backpack: worn on their back, swung round their right side to the front
 * while someone trades with them ({@link PackSwing}). A small box model with DT's own texture; the
 * Edible Backpacks mod is not called.
 */
public final class EdibleBackpackLayer extends RenderLayer<BrokerEntity, VillagerModel<BrokerEntity>> {

    public static final ModelLayerLocation LAYER = new ModelLayerLocation(
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "riding_trader_backpack"), "main");
    private static final ResourceLocation TEXTURE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/entity/broker/edible_backpack.png");

    /** Model pixels per block. */
    private static final float PX = 1.0f / 16.0f;
    /** Height in model pixels of the hop when the trader calls someone over. */
    private static final float HOP = 0.8f;

    private final ModelPart pack;

    public EdibleBackpackLayer(RenderLayerParent<BrokerEntity, VillagerModel<BrokerEntity>> parent, EntityModelSet models) {
        super(parent);
        this.pack = models.bakeLayer(LAYER).getChild("pack");
    }

    /**
     * Body, flap, pouch and stem, centred on the pack; {@code +z} is the side away from the wearer.
     * The flap's top row is one pixel in at each end and the body has a shorter, centred layer on
     * each side, so the pack reads round like the Edible Backpack icon. No two boxes share a face.
     */
    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        root.addOrReplaceChild("pack", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-3.5f, -4.5f, -1.5f, 7, 9, 3)
                .texOffs(40, 0).addBox(-4.5f, -2.5f, -1.5f, 1, 5, 3)
                .texOffs(48, 0).addBox(3.5f, -2.5f, -1.5f, 1, 5, 3)
                .texOffs(0, 40).addBox(-4.0f, -6.5f, 0.0f, 8, 2, 3)
                .texOffs(32, 16).addBox(-3.0f, -7.5f, 0.0f, 6, 1, 3)
                .texOffs(0, 24).addBox(-2.0f, -0.5f, 1.5f, 4, 3, 2)
                .texOffs(32, 0).addBox(-0.5f, -10.5f, 1.0f, 1, 3, 1),
            PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int light, BrokerEntity trader,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        if (trader.isInvisible()) return;
        PackSwing.Pose p = PackSwing.pose(trader.packSwing(partialTick));
        float hop = trader.excitedTicks() > 0 && p.yaw() < 0.01f
            ? -Math.abs(Mth.sin(ageInTicks * 0.6f)) * HOP : 0f;
        poseStack.pushPose();
        poseStack.translate(p.x() * PX, (p.y() + hop) * PX, p.z() * PX);
        poseStack.mulPose(Axis.YN.rotation(p.yaw()));
        poseStack.scale(p.scale(), p.scale(), p.scale());
        pack.render(poseStack, buffer.getBuffer(RenderType.entityCutoutNoCull(TEXTURE)), light,
            LivingEntityRenderer.getOverlayCoords(trader, 0.0f));
        poseStack.popPose();
    }
}
