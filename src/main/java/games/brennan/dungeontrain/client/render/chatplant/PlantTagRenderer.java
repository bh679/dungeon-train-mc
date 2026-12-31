package games.brennan.dungeontrain.client.render.chatplant;

import com.mojang.blaze3d.vertex.PoseStack;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModEntities;
import games.brennan.dungeontrain.train.chatplant.PlantTagEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** A plant's name: smaller than a player's, and hidden by walls, so a row of flowers stays readable. */
final class PlantTagRenderer extends NoopRenderer<PlantTagEntity> {

    private static final float SCALE = 0.016f;
    private static final int FAINT = 0x20FFFFFF;
    private static final float LETTERS_FORWARD = 0.5f;
    private static final float OVER_ANIMAL = 0.4f;
    private static final float BACKGROUND = 0.25f;

    private PlantTagRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected boolean shouldShowName(PlantTagEntity tag) {
        return tag.isCustomNameVisible() && Minecraft.renderNames();
    }

    @Override
    protected void renderNameTag(PlantTagEntity tag, Component name, PoseStack pose, MultiBufferSource buffers, int light, float partialTick) {
        pose.pushPose();
        if (tag.isPassenger()) pose.translate(0.0f, OVER_ANIMAL, 0.0f);
        pose.mulPose(entityRenderDispatcher.cameraOrientation());
        pose.scale(SCALE, -SCALE, SCALE);
        int background = (int) (Minecraft.getInstance().options.getBackgroundOpacity(BACKGROUND) * 255.0f) << 24;
        float x = -getFont().width(name) / 2.0f;
        // The font puts a name's backing a hair in front of its letters. Backing first, then the letters moved clear of it.
        getFont().drawInBatch(name, x, 0.0f, FAINT, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, background, LightTexture.FULL_BRIGHT);
        pose.translate(0.0f, 0.0f, LETTERS_FORWARD);
        getFont().drawInBatch(name, x, 0.0f, 0xFFFFFFFF, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }

    @EventBusSubscriber(modid = DungeonTrain.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    static final class Registration {

        private Registration() {}

        @SubscribeEvent
        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(ModEntities.PLANT_TAG.get(), PlantTagRenderer::new);
        }
    }
}
