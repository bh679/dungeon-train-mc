package games.brennan.dungeontrain.client.render.archivebot;

import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.EyesLayer;

/** The reading lamp's shade and the chin LED, drawn full-bright so they glow in dark carriages. */
final class ArchiveBotGlowLayer extends EyesLayer<ArchiveBotEntity, ArchiveBotModel> {

    private static final RenderType GLOW = RenderType.eyes(ArchiveBotRenderer.GLOW_TEXTURE);

    ArchiveBotGlowLayer(RenderLayerParent<ArchiveBotEntity, ArchiveBotModel> parent) {
        super(parent);
    }

    @Override
    public RenderType renderType() {
        return GLOW;
    }
}
