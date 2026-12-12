package games.brennan.dungeontrain.client.render.archivist;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import games.brennan.dungeontrain.archivist.ArchivistEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * While the robot takes a book: a written book held out at chest height, lifted to the chin and
 * shrunk into the floppy slot, in step with {@link ArchivistAnimations#RECEIVE}. Cosmetic only; the
 * server has already taken the real book.
 */
final class ArchivistBookLayer extends RenderLayer<ArchivistEntity, ArchivistModel> {

    private static final ItemStack BOOK = new ItemStack(Items.WRITTEN_BOOK);
    private static final float PX = 1.0f / 16.0f;

    private final ItemRenderer items;

    ArchivistBookLayer(RenderLayerParent<ArchivistEntity, ArchivistModel> parent, ItemRenderer items) {
        super(parent);
        this.items = items;
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int light, ArchivistEntity robot,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        ArchivistClientState.Track track = ArchivistClientState.get(robot);
        if (track.state() != ArchivistFaces.STATE_RECEIVING) {
            return;
        }
        float t = track.msInState() / (ArchivistAnimations.RECEIVE_SECONDS * 1000.0f);
        if (t >= 0.85f) {
            return; // in the slot
        }
        float lift = Mth.clamp((t - 0.2f) / 0.45f, 0.0f, 1.0f);
        float sink = Mth.clamp((t - 0.6f) / 0.25f, 0.0f, 1.0f);
        float y = Mth.lerp(lift, 19.5f, 15.6f);
        float z = Mth.lerp(lift, -4.5f, -4.6f);
        float scale = Mth.lerp(sink, 0.38f, 0.05f);

        poseStack.pushPose();
        poseStack.translate(0.5f * PX, y * PX, z * PX);
        poseStack.mulPose(Axis.ZP.rotationDegrees(180.0f)); // undo the renderer's model flip
        poseStack.mulPose(Axis.XP.rotationDegrees(Mth.lerp(lift, 0.0f, 90.0f)));
        poseStack.scale(scale, scale, scale);
        items.renderStatic(BOOK, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, poseStack, buffers,
                robot.level(), robot.getId());
        poseStack.popPose();
    }
}
