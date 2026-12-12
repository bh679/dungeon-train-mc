package games.brennan.dungeontrain.client.render.archivebot;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModEntities;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Client wiring for the Archive Bot renderer. */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ArchiveBotClient {

    private ArchiveBotClient() {}

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.ARCHIVE_BOT.get(), ArchiveBotPlaceholderRenderer::new);
    }
}
