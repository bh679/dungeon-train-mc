package games.brennan.dungeontrain.client.render.archivebot;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.util.Mth;

/**
 * While scanning: a faint green fan of light from the glass to where the head looks, its far edge
 * sweeping down and back up in time with the face's scan bar.
 */
final class ArchiveBotScanBeamLayer extends RenderLayer<ArchiveBotEntity, ArchiveBotModel> {

    private static final float PX = 1.0f / 16.0f;
    /** Beam reach, model px (one and a half blocks). */
    private static final float REACH = 24.0f;
    /** Half-height of the sweep at the far end, model px. */
    private static final float SWEEP = 10.0f;
    private static final int R = 0x7D, G = 0xFF, B = 0xA0;

    ArchiveBotScanBeamLayer(RenderLayerParent<ArchiveBotEntity, ArchiveBotModel> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int light, ArchiveBotEntity robot,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        ArchiveBotClientState.Track track = ArchiveBotClientState.get(robot);
        if (track.state() != ArchiveBotFaces.STATE_SCANNING || robot.isInvisible()) {
            return;
        }
        long cycle = ArchiveBotFaces.Face.SCAN.totalMs();
        float phase = (track.msInState() % cycle) / (float) cycle; // 0..1, down then up
        float sweep = Mth.cos(phase * Mth.TWO_PI); // 1 top, -1 bottom
        float farY = -4.0f - sweep * SWEEP;

        poseStack.pushPose();
        getParentModel().root().translateAndRotate(poseStack);
        getParentModel().head().translateAndRotate(poseStack);
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer out = buffers.getBuffer(RenderType.lightning());
        float nearZ = ArchiveBotModel.FACE_Z * PX;
        float farZ = (ArchiveBotModel.FACE_Z - REACH) * PX;
        float y = -4.0f * PX;
        float fy = farY * PX;
        float band = 0.6f * PX;
        // A thin horizontal ribbon, both windings so it shows from either side.
        quad(out, pose, -3.0f * PX, y, nearZ, 3.0f * PX, y, nearZ, 9.0f * PX, fy, farZ, -9.0f * PX, fy, farZ, band);
        poseStack.popPose();
    }

    private static void quad(VertexConsumer out, PoseStack.Pose pose,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz, float band) {
        point(out, pose, ax, ay - band, az, 70);
        point(out, pose, bx, by - band, bz, 70);
        point(out, pose, cx, cy + band, cz, 0);
        point(out, pose, dx, dy + band, dz, 0);
        point(out, pose, dx, dy + band, dz, 0);
        point(out, pose, cx, cy + band, cz, 0);
        point(out, pose, bx, by - band, bz, 70);
        point(out, pose, ax, ay - band, az, 70);
    }

    private static void point(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, int alpha) {
        out.addVertex(pose, x, y, z).setColor(R, G, B, alpha);
    }
}
