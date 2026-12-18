package games.brennan.dungeontrain.client.constellation;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import games.brennan.dungeontrain.client.perks.draw.SkyDomeDraw;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.List;

/**
 * The patch's meshes that rarely change, kept on the GPU ({@link ConstellationPatchMesh}): the picture
 * over each star and label where clouds give way, the soft halo round each, and the tear (its line and
 * sparks), built once a frame and drawn by every pass. Each frame's draw is then a single call at the
 * pass's own strength, instead of every vertex worked out again.
 *
 * <p>Render thread only.</p>
 */
final class ConstellationSkyMeshes {

    private static final int DISC_SEGMENTS = 24, HALO_SEGMENTS = 32, HALO_RINGS = 6;
    private static final float[] DISC_COS = cos(DISC_SEGMENTS), DISC_SIN = sin(DISC_SEGMENTS);
    private static final float[] HALO_COS = cos(HALO_SEGMENTS), HALO_SIN = sin(HALO_SEGMENTS);
    /** Each halo ring's share of the strength: smoothstep down to nothing at the outside. */
    private static final int[] HALO_RING_ARGB = ringArgb();
    private static final int WHITE = SkyDomeDraw.argb(1f, 0xFFFFFF);
    /** Past a shrunk tear's reach, how far a halo may still be stamped: a jittered cell each way, and the tear's glow. */
    private static final float SHOWN_MARGIN = 2f * ConstellationCrumble.CELL + 0.1f;

    private static final ConstellationPatchMesh DISCS = new ConstellationPatchMesh(VertexBuffer.Usage.STATIC);
    private static final ConstellationPatchMesh HALOS = new ConstellationPatchMesh(VertexBuffer.Usage.STATIC);
    private static final ConstellationPatchMesh TEAR = new ConstellationPatchMesh(VertexBuffer.Usage.DYNAMIC);
    private static float[] key = new float[64];

    private ConstellationSkyMeshes() {}

    /**
     * {@code discs} less any whose halo ({@code reach} wide) lies wholly past a shrunk tear's reach
     * ({@code shown}, radii; {@code Float.MAX_VALUE} while fully open): nothing of it could be stamped there.
     */
    static List<float[]> withinShown(List<float[]> discs, float reach, float shown) {
        if (shown == Float.MAX_VALUE) return discs;
        float limit = shown + SHOWN_MARGIN;
        List<float[]> out = new java.util.ArrayList<>(discs.size());
        for (float[] d : discs) {
            if ((float) Math.hypot(d[0], d[1]) - d[2] - reach <= limit) out.add(d);
        }
        return out;
    }

    /** The picture over each of {@code discs} ({@code {x, y, radius}} in patch radii), solid, at {@code alpha}. */
    static void drawStarDiscs(Matrix4f view, float alpha, List<float[]> discs, float[] sq, float gw, float gh,
                              ResourceLocation picture) {
        if (alpha <= 0f) return;
        int length = keyOf(discs, 0f, sq, gw, gh);
        if (!DISCS.matches(key, length)) {
            BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (float[] d : discs) {
                for (int s = 0; s < DISC_SEGMENTS; s++) {
                    vertex(bb, d[0], d[1], sq, gw, gh, WHITE);
                    vertex(bb, d[0] + d[2] * DISC_COS[s], d[1] + d[2] * DISC_SIN[s], sq, gw, gh, WHITE);
                    vertex(bb, d[0] + d[2] * DISC_COS[s + 1], d[1] + d[2] * DISC_SIN[s + 1], sq, gw, gh, WHITE);
                }
            }
            DISCS.upload(bb, key, length);
        }
        drawPicture(DISCS, view, alpha, picture);
    }

    /**
     * Round each of {@code discs}, a ring {@code reach} wide of the picture, solid at the disc and gone at
     * the ring's outside: clouds come back gradually away from a star. Each pixel once (the caller's
     * stencil), so where rings overlap the first one drawn wins.
     */
    static void drawStarHalos(Matrix4f view, float alpha, List<float[]> discs, float reach, float[] sq, float gw,
                              float gh, ResourceLocation picture) {
        if (alpha <= 0f) return;
        int length = keyOf(discs, reach, sq, gw, gh);
        if (!HALOS.matches(key, length)) {
            BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (float[] d : discs) {
                for (int r = 0; r < HALO_RINGS; r++) {
                    float r0 = d[2] + reach * (r / (float) HALO_RINGS), r1 = d[2] + reach * ((r + 1) / (float) HALO_RINGS);
                    int a0 = HALO_RING_ARGB[r], a1 = HALO_RING_ARGB[r + 1];
                    for (int s = 0; s < HALO_SEGMENTS; s++) {
                        float c0 = HALO_COS[s], s0 = HALO_SIN[s], c1 = HALO_COS[s + 1], s1 = HALO_SIN[s + 1];
                        vertex(bb, d[0] + r0 * c0, d[1] + r0 * s0, sq, gw, gh, a0);
                        vertex(bb, d[0] + r1 * c0, d[1] + r1 * s0, sq, gw, gh, a1);
                        vertex(bb, d[0] + r1 * c1, d[1] + r1 * s1, sq, gw, gh, a1);
                        vertex(bb, d[0] + r0 * c0, d[1] + r0 * s0, sq, gw, gh, a0);
                        vertex(bb, d[0] + r1 * c1, d[1] + r1 * s1, sq, gw, gh, a1);
                        vertex(bb, d[0] + r0 * c1, d[1] + r0 * s1, sq, gw, gh, a0);
                    }
                }
            }
            HALOS.upload(bb, key, length);
        }
        drawPicture(HALOS, view, alpha, picture);
    }

    /** The tear at {@code alpha}: its thin white line round the night, and the sparks just outside. */
    static void drawTear(Matrix4f view, float alpha, ConstellationCrumbleCells c) {
        if (alpha <= 0f || c.tear() == null) return;
        if (!TEAR.builtFor(c)) {
            BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            float[] line = c.tear().line();
            for (int k = 0; k + 3 < c.tear().lineLength(); k += 4) quad(bb, line[k], line[k + 1], line[k + 2], line[k + 3], WHITE);
            float half = ConstellationCrack.SPARK / 2f;
            c.tear().roll(c.tearTime(), c.tearFlow(), (x, y, s) -> {
                if (s <= 0f) return;
                int col = s >= 1f ? WHITE : SkyDomeDraw.argb(s, ConstellationCrack.GLOW_RGB);
                quad(bb, x - half, y - half, x + half, y + half, col);
            });
            TEAR.upload(bb, c);
        }
        TEAR.draw(view, GameRenderer.getPositionColorShader(), alpha);
    }

    /** Free the GPU buffers: the patch has let its picture go. */
    static void close() {
        DISCS.close();
        HALOS.close();
        TEAR.close();
    }

    private static void drawPicture(ConstellationPatchMesh mesh, Matrix4f view, float alpha, ResourceLocation picture) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShaderTexture(0, picture);
        mesh.draw(view, GameRenderer.getPositionTexColorShader(), alpha);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /** Fill {@link #key} with what a disc mesh is built from; returns its length. */
    private static int keyOf(List<float[]> discs, float reach, float[] sq, float gw, float gh) {
        int length = 6 + 3 * discs.size();
        if (key.length < length) key = new float[Math.max(length, key.length * 2)];
        key[0] = reach;
        key[1] = sq[0];
        key[2] = sq[1];
        key[3] = sq[2];
        key[4] = gw;
        key[5] = gh;
        int k = 6;
        for (float[] d : discs) {
            key[k++] = d[0];
            key[k++] = d[1];
            key[k++] = d[2];
        }
        return length;
    }

    /** A point on the patch at {@code (x, y)} radii, sampling the picture there. */
    private static void vertex(BufferBuilder bb, float x, float y, float[] sq, float gw, float gh, int argb) {
        bb.addVertex(x, y, 0f).setUv((sq[0] + x * sq[2]) / gw, (sq[1] - y * sq[2]) / gh).setColor(argb);
    }

    private static void quad(BufferBuilder bb, float x0, float y0, float x1, float y1, int argb) {
        bb.addVertex(x0, y0, 0f).setColor(argb);
        bb.addVertex(x1, y0, 0f).setColor(argb);
        bb.addVertex(x1, y1, 0f).setColor(argb);
        bb.addVertex(x0, y1, 0f).setColor(argb);
    }

    private static float[] cos(int segments) {
        float[] out = new float[segments + 1];
        for (int s = 0; s <= segments; s++) out[s] = (float) Math.cos(2 * Math.PI * s / segments);
        return out;
    }

    private static float[] sin(int segments) {
        float[] out = new float[segments + 1];
        for (int s = 0; s <= segments; s++) out[s] = (float) Math.sin(2 * Math.PI * s / segments);
        return out;
    }

    private static int[] ringArgb() {
        int[] out = new int[HALO_RINGS + 1];
        for (int r = 0; r <= HALO_RINGS; r++) {
            float f = r / (float) HALO_RINGS;
            out[r] = SkyDomeDraw.argb(1f - f * f * (3f - 2f * f), 0xFFFFFF);
        }
        return out;
    }
}
