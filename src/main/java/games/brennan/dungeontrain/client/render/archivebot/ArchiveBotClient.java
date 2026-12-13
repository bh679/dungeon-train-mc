package games.brennan.dungeontrain.client.render.archivebot;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModEntities;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Client wiring for the ArchiveBot: its renderer and model layers (body, hats). */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ArchiveBotClient {

    static final ModelLayerLocation LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_bot"), "main");
    static final ModelLayerLocation HATS_LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_bot"), "hats");

    private ArchiveBotClient() {}

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.ARCHIVE_BOT.get(), ArchiveBotRenderer::new);
    }

    @SubscribeEvent
    public static void onRegisterLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(LAYER, ArchiveBotModel::createBodyLayer);
        event.registerLayerDefinition(HATS_LAYER, ArchiveBotHatModel::createLayer);
    }
}
