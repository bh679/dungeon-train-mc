package games.brennan.dungeontrain.client.menu;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
 * Draws a GUI sprite on a world-space panel, in the panel's own coordinates (x right, y up).
 *
 * <p>Uses the render types text is drawn with: they take any texture, blend, and light themselves, which is
 * all a flat picture on a panel needs.</p>
 */
public final class WorldSprites {

    private WorldSprites() {}

    /**
     * Draw {@code sprite} into the square centred on ({@code cx}, {@code cy}).
     *
     * @param size       the square's side, in panel units
     * @param z          how far in front of the panel it sits
     * @param argb       tint; white draws the sprite as it is
     * @param seeThrough drawn over blocks in the way rather than hidden by them
     */
    public static void draw(PoseStack ps, MultiBufferSource buffer, ResourceLocation sprite,
                            double cx, double cy, double size, double z, int argb, boolean seeThrough) {
        TextureAtlasSprite art = Minecraft.getInstance().getGuiSprites().getSprite(sprite);
        VertexConsumer vc = buffer.getBuffer(seeThrough
            ? RenderType.textSeeThrough(art.atlasLocation()) : RenderType.text(art.atlasLocation()));
        Matrix4f mat = ps.last().pose();
        float left = (float) (cx - size / 2);
        float right = (float) (cx + size / 2);
        float bottom = (float) (cy - size / 2);
        float top = (float) (cy + size / 2);
        // Text faces are culled from behind, so the corners run anticlockwise as the reader sees them.
        vertex(vc, mat, left, top, z, argb, art.getU0(), art.getV0());
        vertex(vc, mat, left, bottom, z, argb, art.getU0(), art.getV1());
        vertex(vc, mat, right, bottom, z, argb, art.getU1(), art.getV1());
        vertex(vc, mat, right, top, z, argb, art.getU1(), art.getV0());
    }

    private static void vertex(VertexConsumer vc, Matrix4f mat, float x, float y, double z, int argb, float u, float v) {
        vc.addVertex(mat, x, y, (float) z).setColor(argb).setUv(u, v).setLight(LightTexture.FULL_BRIGHT);
    }
}
