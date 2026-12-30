package games.brennan.dungeontrain.client.menu;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

/**
 * The quad and text drawing every world-space editor panel shares. Each renderer keeps its own
 * render type (see {@link MenuRenderStates#translucentQuad}) and its own text scale, and passes
 * both in, so panels stay separate batches and keep their own font size.
 *
 * <p>All coordinates are panel-local: the caller has already moved the pose stack onto the
 * panel's plane, with +y up.</p>
 */
public final class PanelDraw {

    /** How far text sits in front of the panel plane on every panel but the Creaking Heart's. */
    public static final float TEXT_Z_LIFT = 0.001f;

    /** A flat-colour rectangle on the panel plane. {@code argb} carries its own alpha. */
    public static void quad(PoseStack ps, MultiBufferSource buffer, RenderType type,
                            double x1, double y1, double x2, double y2, int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        VertexConsumer vc = buffer.getBuffer(type);
        Matrix4f mat = ps.last().pose();
        vc.addVertex(mat, (float) x1, (float) y1, 0f).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x2, (float) y1, 0f).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x2, (float) y2, 0f).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x1, (float) y2, 0f).setColor(r, g, b, a);
    }

    /** One line of text, vertically centred on {@code y}, its middle at {@code x}. */
    public static void centeredText(PoseStack ps, MultiBufferSource buffer, Font font, String text,
                                    double x, double y, double scale, int colour) {
        text(ps, buffer, font, text, x, y, TEXT_Z_LIFT, scale, colour, true);
    }

    /** One line of text, vertically centred on {@code y}, starting at {@code x}. */
    public static void leftText(PoseStack ps, MultiBufferSource buffer, Font font, String text,
                                double x, double y, double scale, int colour) {
        text(ps, buffer, font, text, x, y, TEXT_Z_LIFT, scale, colour, false);
    }

    /**
     * One line of full-bright text, vertically centred on {@code y}. See-through, except while
     * {@link WorldPanelLayer} is drawing a far menu that blocks should hide.
     *
     * @param zLift how far in front of the panel plane the text sits
     * @param scale world units per font pixel
     * @param centered true to centre the line on {@code x}, false to start it there
     */
    public static void text(PoseStack ps, MultiBufferSource buffer, Font font, String text,
                            double x, double y, float zLift, double scale, int colour, boolean centered) {
        ps.pushPose();
        ps.translate(x, y, zLift);
        float s = (float) scale;
        ps.scale(s, -s, s);
        float dx = centered ? -font.width(text) / 2f : 0f;
        float dy = -font.lineHeight / 2f;
        Matrix4f mat = ps.last().pose();
        font.drawInBatch(text, dx, dy, colour, false, mat, buffer,
            WorldPanelLayer.textMode(), 0, LightTexture.FULL_BRIGHT);
        ps.popPose();
    }

    private PanelDraw() {}
}
