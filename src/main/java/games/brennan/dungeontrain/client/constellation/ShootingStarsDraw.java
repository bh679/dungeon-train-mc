package games.brennan.dungeontrain.client.constellation;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import games.brennan.dungeontrain.client.perks.draw.SkyDomeDraw;
import java.util.List;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/**
 * Draws {@link ShootingStars}: each a bright head and a tail fading to nothing behind it, white like the
 * tear's glow, at {@link ConstellationGeometry#DISTANCE} in the sky. Like the patch, every fragment sits
 * at the far plane ({@code glDepthRange(1, 1)}), so only open sky shows them. One buffer, one draw call
 * for all streaks; nothing at all when none fly. Render thread only.
 */
final class ShootingStarsDraw {

    /** Half the head's size, radians. */
    private static final float HEAD = (float) Math.toRadians(0.35);
    /** Half the tail's width where it meets the head, radians; it tapers to nothing. */
    private static final float TAIL_WIDTH = (float) Math.toRadians(0.18);

    /** Fainter than this is not drawn. */
    private static final float MIN_ALPHA = 0.004f;

    private static final Vector3f A = new Vector3f(), B = new Vector3f(), ACROSS = new Vector3f(),
        ALONG = new Vector3f(), P = new Vector3f();

    private ShootingStarsDraw() {}

    /**
     * Draw {@code streaks} heading for {@code target} (unit), whose edge is {@code edge} radians from it,
     * in the level's frame ({@code view}, {@code projection}).
     */
    static void draw(List<ShootingStars.Streak> streaks, Vector3f target, float edge, Matrix4f view,
                     Matrix4f projection) {
        boolean any = false;
        for (ShootingStars.Streak s : streaks) any |= ShootingStars.alpha(s, target, edge) > MIN_ALPHA;
        if (!any) return;
        org.joml.Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.identity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(projection, com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
        try {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            GL11.glDepthRange(1.0, 1.0);
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (ShootingStars.Streak s : streaks) {
                float a = ShootingStars.alpha(s, target, edge);
                if (a > MIN_ALPHA) streak(bb, view, s, target, a);
            }
            com.mojang.blaze3d.vertex.MeshData mesh = bb.build();
            if (mesh != null) {
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
                BufferUploader.drawWithShader(mesh);
            }
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            GL11.glDepthRange(0.0, 1.0);
            RenderSystem.depthMask(true);
            RenderSystem.restoreProjectionMatrix();
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** One streak's tail segments and head, at strength {@code a}. */
    private static void streak(BufferBuilder bb, Matrix4f view, ShootingStars.Streak s, Vector3f target, float a) {
        int n = ShootingStars.TAIL_SEGMENTS;
        float d = ConstellationGeometry.DISTANCE;
        ShootingStars.tailPoint(s, target, 0, A);
        // across the path, square to it and to the line of sight
        ShootingStars.along(s.start(), target, s.travelled() + 0.01f, ALONG).sub(A);
        if (ALONG.lengthSquared() < 1.0e-12f) return;
        ALONG.normalize();
        A.cross(ALONG, ACROSS).normalize();
        for (int k = 0; k < n; k++) {
            ShootingStars.tailPoint(s, target, k, A);
            ShootingStars.tailPoint(s, target, k + 1, B);
            if (A.distanceSquared(B) < 1.0e-12f) break;
            float w0 = TAIL_WIDTH * d * (1f - (float) k / n), w1 = TAIL_WIDTH * d * (1f - (float) (k + 1) / n);
            int c0 = SkyDomeDraw.argb(a * (1f - (float) k / n), ConstellationCrack.GLOW_RGB);
            int c1 = SkyDomeDraw.argb(a * (1f - (float) (k + 1) / n), ConstellationCrack.GLOW_RGB);
            vertex(bb, view, A, ACROSS, d, w0, c0);
            vertex(bb, view, A, ACROSS, d, -w0, c0);
            vertex(bb, view, B, ACROSS, d, -w1, c1);
            vertex(bb, view, B, ACROSS, d, w1, c1);
        }
        // the head: a small diamond, brightest
        ShootingStars.tailPoint(s, target, 0, A);
        int c = SkyDomeDraw.argb(a, ConstellationCrack.GLOW_RGB);
        float h = HEAD * d;
        head(bb, view, A, ALONG, h, c);
        head(bb, view, A, ACROSS, h, c);
        head(bb, view, A, ALONG, -h, c);
        head(bb, view, A, ACROSS, -h, c);
    }

    private static void vertex(BufferBuilder bb, Matrix4f view, Vector3f dir, Vector3f across, float d, float off, int argb) {
        P.set(dir).mul(d).add(across.x * off, across.y * off, across.z * off);
        bb.addVertex(view, P.x, P.y, P.z).setColor(argb);
    }

    private static void head(BufferBuilder bb, Matrix4f view, Vector3f dir, Vector3f axis, float off, int argb) {
        vertex(bb, view, dir, axis, ConstellationGeometry.DISTANCE, off, argb);
    }
}
