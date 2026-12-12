package games.brennan.dungeontrain.client.render.archivebot;

import com.mojang.blaze3d.vertex.PoseStack;
import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * Stand-in look until the real Archive Bot model lands: a villager shrunk to the bot's one-block
 * height. Replaced wholesale by the model branch; nothing else depends on it.
 */
public class ArchiveBotPlaceholderRenderer extends MobRenderer<ArchiveBotEntity, VillagerModel<ArchiveBotEntity>> {

    private static final ResourceLocation TEXTURE =
        ResourceLocation.withDefaultNamespace("textures/entity/villager/villager.png");
    private static final float SCALE = 0.52f;

    public ArchiveBotPlaceholderRenderer(EntityRendererProvider.Context context) {
        super(context, new VillagerModel<>(context.bakeLayer(ModelLayers.VILLAGER)), 0.3f);
    }

    @Override
    protected void scale(ArchiveBotEntity entity, PoseStack poseStack, float partialTick) {
        poseStack.scale(SCALE, SCALE, SCALE);
    }

    @Override
    public ResourceLocation getTextureLocation(ArchiveBotEntity entity) {
        return TEXTURE;
    }
}
