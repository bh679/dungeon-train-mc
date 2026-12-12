package games.brennan.dungeontrain.client.render.archivist;

import games.brennan.dungeontrain.archivist.ArchivistEntity;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.EyesLayer;

/** The reading lamp's shade and the chin LED, drawn full-bright so they glow in dark carriages. */
final class ArchivistGlowLayer extends EyesLayer<ArchivistEntity, ArchivistModel> {

    private static final RenderType GLOW = RenderType.eyes(ArchivistRenderer.GLOW_TEXTURE);

    ArchivistGlowLayer(RenderLayerParent<ArchivistEntity, ArchivistModel> parent) {
        super(parent);
    }

    @Override
    public RenderType renderType() {
        return GLOW;
    }
}
