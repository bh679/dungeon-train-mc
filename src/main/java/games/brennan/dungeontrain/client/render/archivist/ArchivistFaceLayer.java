package games.brennan.dungeontrain.client.render.archivist;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import games.brennan.dungeontrain.archivist.ArchivistEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;

/**
 * The face on the glass: one full-bright quad whose UVs point at the current frame of the face
 * atlas. The frame comes from the robot's state and the clock ({@link ArchivistFaces}), so faces
 * animate with nothing sent over the network.
 */
final class ArchivistFaceLayer extends RenderLayer<ArchivistEntity, ArchivistModel> {

    private static final RenderType FACE = RenderType.eyes(ArchivistRenderer.FACE_TEXTURE);
    private static final float PX = 1.0f / 16.0f;

    ArchivistFaceLayer(RenderLayerParent<ArchivistEntity, ArchivistModel> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int light, ArchivistEntity robot,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        if (robot.isInvisible()) {
            return;
        }
        ArchivistClientState.Track track = ArchivistClientState.get(robot);
        ArchivistFaces.Frame frame = ArchivistFaces.frameFor(track.state(), track.msInState(), robot.getId());

        float u0 = frame.u() / (float) ArchivistFaces.ATLAS_W;
        float v0 = frame.v() / (float) ArchivistFaces.ATLAS_H;
        float u1 = (frame.u() + ArchivistFaces.FRAME_W) / (float) ArchivistFaces.ATLAS_W;
        float v1 = (frame.v() + ArchivistFaces.FRAME_H) / (float) ArchivistFaces.ATLAS_H;

        poseStack.pushPose();
        getParentModel().root().translateAndRotate(poseStack);
        getParentModel().head().translateAndRotate(poseStack);
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer out = buffers.getBuffer(FACE);
        float x0 = ArchivistModel.FACE_X0 * PX;
        float x1 = ArchivistModel.FACE_X1 * PX;
        float y0 = ArchivistModel.FACE_Y0 * PX;
        float y1 = ArchivistModel.FACE_Y1 * PX;
        float z = ArchivistModel.FACE_Z * PX;
        // The renderer mirrors x, so the atlas' left edge goes on +x to read left-to-right from the front.
        vertex(out, pose, x1, y0, z, u0, v0);
        vertex(out, pose, x1, y1, z, u0, v1);
        vertex(out, pose, x0, y1, z, u1, v1);
        vertex(out, pose, x0, y0, z, u1, v0);
        // Same quad wound the other way: whichever winding the mirrored pose leaves front-facing draws.
        vertex(out, pose, x0, y0, z, u1, v0);
        vertex(out, pose, x0, y1, z, u1, v1);
        vertex(out, pose, x1, y1, z, u0, v1);
        vertex(out, pose, x1, y0, z, u0, v0);
        poseStack.popPose();
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float u, float v) {
        out.addVertex(pose, x, y, z)
                .setColor(0xFFFFFFFF)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0.0f, 0.0f, -1.0f);
    }
}
