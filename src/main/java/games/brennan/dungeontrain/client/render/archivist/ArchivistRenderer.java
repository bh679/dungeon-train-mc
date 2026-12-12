package games.brennan.dungeontrain.client.render.archivist;

import com.mojang.blaze3d.vertex.PoseStack;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.archivist.ArchivistEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

/** Draws the Archivist: its skin, the glowing lamp and LED, the animated face, the book it takes, its scan beam. */
public final class ArchivistRenderer extends MobRenderer<ArchivistEntity, ArchivistModel> {

    static final ResourceLocation TEXTURE = texture("archivist");
    static final ResourceLocation GLOW_TEXTURE = texture("archivist_glow");
    static final ResourceLocation FACE_TEXTURE = texture("archivist_face");

    public ArchivistRenderer(EntityRendererProvider.Context context) {
        super(context, new ArchivistModel(context.bakeLayer(ArchivistClient.LAYER)), 0.3f);
        addLayer(new ArchivistGlowLayer(this));
        addLayer(new ArchivistFaceLayer(this));
        addLayer(new ArchivistBookLayer(this, context.getItemRenderer()));
        addLayer(new ArchivistScanBeamLayer(this));
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/entity/archivist/" + name + ".png");
    }

    @Override
    public void render(ArchivistEntity robot, float yaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light) {
        ArchivistClientState.update(robot);
        super.render(robot, yaw, partialTick, poseStack, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(ArchivistEntity robot) {
        return TEXTURE;
    }
}
