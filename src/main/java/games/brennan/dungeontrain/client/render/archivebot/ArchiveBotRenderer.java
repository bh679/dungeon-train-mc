package games.brennan.dungeontrain.client.render.archivebot;

import com.mojang.blaze3d.vertex.PoseStack;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

/** Draws the ArchiveBot: its skin, the glowing lamp and LED, the animated face, its hat, the book it takes, its scan beam. */
public final class ArchiveBotRenderer extends MobRenderer<ArchiveBotEntity, ArchiveBotModel> {

    static final ResourceLocation TEXTURE = texture("archive_bot");
    static final ResourceLocation GLOW_TEXTURE = texture("archive_bot_glow");
    public static final ResourceLocation FACE_TEXTURE = texture("archive_bot_face");
    static final ResourceLocation HAT_TEXTURE = texture("archive_bot_hats");

    public ArchiveBotRenderer(EntityRendererProvider.Context context) {
        super(context, new ArchiveBotModel(context.bakeLayer(ArchiveBotClient.LAYER)), 0.3f);
        addLayer(new ArchiveBotGlowLayer(this));
        addLayer(new ArchiveBotFaceLayer(this));
        addLayer(new ArchiveBotHatLayer(this, context.getModelSet()));
        addLayer(new ArchiveBotBookLayer(this, context.getItemRenderer()));
        addLayer(new ArchiveBotScanBeamLayer(this));
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/entity/archive_bot/" + name + ".png");
    }

    @Override
    public void render(ArchiveBotEntity robot, float yaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light) {
        ArchiveBotClientState.update(robot);
        super.render(robot, yaw, partialTick, poseStack, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(ArchiveBotEntity robot) {
        return TEXTURE;
    }
}
