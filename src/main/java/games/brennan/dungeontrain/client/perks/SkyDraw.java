package games.brennan.dungeontrain.client.perks;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Matrix4f;

/**
 * Resolution-independent 2D primitives for the constellation: filled discs, ring strokes, arcs and
 * thick lines, all as position-colour triangles so a star stays round at any zoom. Same render-state
 * discipline as {@code SkyDomeDraw}: blend on while drawing, shader colour white, state restored.
 * Colours are ARGB ints; alpha is honoured.
 */
@OnlyIn(Dist.CLIENT)
final class SkyDraw {

    private static final int SEGMENTS = 28;
    /** Pieces a solid curve is drawn in: chords bend so little that this is smooth at any zoom. */
    private static final int CURVE_STEPS = 24;
    /** First size of the batch buffer; it grows as needed and is kept for the next frame. */
    private static final int BATCH_BYTES = 1 << 18;

    private static ByteBufferBuilder bytes;
    private static BufferBuilder batch;
    private static int depth;

    private SkyDraw() {}

    private static void begin() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull(); // fans and quads wind either way as the maths falls out
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
    }

    private static void end() {
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
    }

    /**
     * One draw for many shapes. While a batch is open every primitive here adds its triangles to one
     * buffer instead of drawing on its own; {@link #endBatch()} draws them all in the order they came, so
     * blending composites exactly as separate draws would. Only wrap spans that draw nothing but
     * {@code SkyDraw} shapes: a GuiGraphics fill or text inside one would land under them. Nests.
     */
    static void beginBatch() {
        if (depth++ > 0) return;
        begin();
        if (bytes == null) bytes = new ByteBufferBuilder(BATCH_BYTES);
        batch = new BufferBuilder(bytes, VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
    }

    static void endBatch() {
        if (depth <= 0) throw new IllegalStateException("SkyDraw.endBatch without beginBatch");
        if (--depth > 0) return;
        BufferBuilder bb = batch;
        batch = null;
        try {
            MeshData mesh = bb.build(); // null when nothing was added
            if (mesh != null) BufferUploader.drawWithShader(mesh);
        } finally {
            end();
        }
    }

    /** Opens a batch for one shape when none is open; true when the caller must {@link #close} it. */
    private static boolean open() {
        if (batch != null) return false;
        beginBatch();
        return true;
    }

    private static void close(boolean own) {
        if (own) endBatch();
    }

    private static void tri(Matrix4f m, float x0, float y0, int c0, float x1, float y1, int c1, float x2, float y2, int c2) {
        batch.addVertex(m, x0, y0, 0).setColor(c0);
        batch.addVertex(m, x1, y1, 0).setColor(c1);
        batch.addVertex(m, x2, y2, 0).setColor(c2);
    }

    /** A triangle fan written as the triangles GL makes of it: (centre, previous rim point, this one). */
    private static final class Fan {
        private final Matrix4f m;
        private final float cx, cy;
        private final int centre;
        private float px, py;
        private int pc;
        private boolean started;

        Fan(Matrix4f m, float cx, float cy, int centre) {
            this.m = m;
            this.cx = cx;
            this.cy = cy;
            this.centre = centre;
        }

        void rim(float x, float y, int colour) {
            if (started) tri(m, cx, cy, centre, px, py, pc, x, y, colour);
            px = x;
            py = y;
            pc = colour;
            started = true;
        }
    }

    static int withAlpha(int argb, double alpha) {
        int a = (int) Math.round(Math.max(0, Math.min(1, alpha)) * 255);
        return (a << 24) | (argb & 0xFFFFFF);
    }

    static int mix(int a, int b, double t) {
        int aa = (a >>> 24), ab = (b >>> 24);
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * t);
        int al = (int) (aa + (ab - aa) * t);
        return (al << 24) | (r << 16) | (g << 8) | bl;
    }

    /** Greyscale of a colour, keeping alpha. */
    static int grey(int argb) {
        int r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
        int l = (int) (0.3 * r + 0.59 * g + 0.11 * b);
        return (argb & 0xFF000000) | (l << 16) | (l << 8) | l;
    }

    /** The web page's {@code strong()}: more saturated, a little darker. */
    static int strong(int argb) {
        float[] hsl = toHsl(argb);
        float s = Math.min(1F, hsl[1] * 1.35F + 0.1F), l = Math.max(0F, hsl[2] - 0.12F);
        return (argb & 0xFF000000) | fromHsl(hsl[0], s, l);
    }

    /** {hue 0..1, saturation 0..1, lightness 0..1} of a colour. */
    static float[] toHsl(int argb) {
        float r = ((argb >> 16) & 255) / 255F, g = ((argb >> 8) & 255) / 255F, b = (argb & 255) / 255F;
        float mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
        float h = 0, s = 0, l = (mx + mn) / 2;
        if (mx != mn) {
            float d = mx - mn;
            s = l > 0.5F ? d / (2 - mx - mn) : d / (mx + mn);
            if (mx == r) h = (g - b) / d + (g < b ? 6 : 0);
            else if (mx == g) h = (b - r) / d + 2;
            else h = (r - g) / d + 4;
            h /= 6;
        }
        return new float[] {h, s, l};
    }

    private static int fromHsl(float h, float s, float l) {
        float q = l < 0.5F ? l * (1 + s) : l + s - l * s, p = 2 * l - q;
        int r = Math.round(hue(p, q, h + 1F / 3) * 255), g = Math.round(hue(p, q, h) * 255), b = Math.round(hue(p, q, h - 1F / 3) * 255);
        return (r << 16) | (g << 8) | b;
    }

    private static float hue(float p, float q, float t) {
        t = (t + 1) % 1;
        if (t < 1F / 6) return p + (q - p) * 6 * t;
        if (t < 0.5F) return q;
        if (t < 2F / 3) return p + (q - p) * (2F / 3 - t) * 6;
        return p;
    }

    static void disc(GuiGraphics g, double cx, double cy, double r, int colour) {
        if (r <= 0 || (colour >>> 24) == 0) return;
        Matrix4f m = g.pose().last().pose();
        boolean own = open();
        Fan fan = new Fan(m, (float) cx, (float) cy, colour);
        for (int i = 0; i <= SEGMENTS; i++) {
            double a = i * Math.PI * 2 / SEGMENTS;
            fan.rim((float) (cx + Math.cos(a) * r), (float) (cy + Math.sin(a) * r), colour);
        }
        close(own);
    }

    /** The bottom {@code part} (0 to 1) of a disc, filled with thin horizontal chords: a moon part full. */
    static void discFromBottom(GuiGraphics g, double cx, double cy, double r, double part, int colour) {
        boolean own = open();
        double top = cy + r - 2 * r * Math.min(1.0, part), step = 0.5;
        for (double yy = cy + r - step / 2; yy >= top; yy -= step) {
            double dy = yy - cy, hw = Math.sqrt(Math.max(0, r * r - dy * dy));
            if (hw > 0.05) line(g, cx - hw, yy, cx + hw, yy, step, colour, colour);
        }
        close(own);
    }

    /** A solid five-pointed star ({@link StarShape}), point up, outer radius {@code r}. */
    static void star(GuiGraphics g, double cx, double cy, double r, int colour) {
        if (r <= 0 || (colour >>> 24) == 0) return;
        double[] v = StarShape.vertices(r);
        Matrix4f m = g.pose().last().pose();
        boolean own = open();
        Fan fan = new Fan(m, (float) cx, (float) cy, colour);
        for (int i = 0; i <= v.length / 2; i++) {
            int k = i % (v.length / 2);
            fan.rim((float) (cx + v[k * 2]), (float) (cy - v[k * 2 + 1]), colour);
        }
        close(own);
    }

    /** A star's edge, {@code w} wide. */
    static void starOutline(GuiGraphics g, double cx, double cy, double r, double w, int colour) {
        double[] v = StarShape.vertices(r);
        int n = v.length / 2;
        boolean own = open();
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            line(g, cx + v[i * 2], cy - v[i * 2 + 1], cx + v[j * 2], cy - v[j * 2 + 1], w, colour, colour);
        }
        close(own);
    }

    /** The bottom {@code part} (0 to 1) of a star filled, as thin horizontal chords. */
    static void starFromBottom(GuiGraphics g, double cx, double cy, double r, double part, int colour) {
        double[] v = StarShape.vertices(r);
        double low = StarShape.bottom(r), top = low + (r - low) * Math.min(1.0, part), step = 0.5;
        boolean own = open();
        for (double y = low + step / 2; y <= top; y += step) {
            double[] s = StarShape.spans(v, y);
            for (int i = 0; i + 1 < s.length; i += 2) {
                if (s[i + 1] - s[i] > 0.05) line(g, cx + s[i], cy - y, cx + s[i + 1], cy - y, step, colour, colour);
            }
        }
        close(own);
    }

    /** A soft radial glow: {@code colour} at the centre fading to nothing at radius {@code r}. */
    static void glow(GuiGraphics g, double cx, double cy, double r, int colour) {
        if (r <= 0 || (colour >>> 24) == 0) return;
        Matrix4f m = g.pose().last().pose();
        int rim = colour & 0x00FFFFFF;
        int n = 72;
        boolean own = open();
        Fan fan = new Fan(m, (float) cx, (float) cy, colour);
        for (int i = 0; i <= n; i++) {
            double a = i * Math.PI * 2 / n;
            fan.rim((float) (cx + Math.cos(a) * r), (float) (cy + Math.sin(a) * r), rim);
        }
        close(own);
    }

    /** A filled pie slice from angle {@code a0} to {@code a1} (radians, clockwise from 3 o'clock, y down). */
    static void pie(GuiGraphics g, double cx, double cy, double r, double a0, double a1, int colour) {
        if (r <= 0 || (colour >>> 24) == 0 || a1 <= a0) return;
        Matrix4f m = g.pose().last().pose();
        int n = Math.max(2, (int) Math.ceil(SEGMENTS * (a1 - a0) / (Math.PI * 2)));
        boolean own = open();
        Fan fan = new Fan(m, (float) cx, (float) cy, colour);
        for (int i = 0; i <= n; i++) {
            double a = a0 + (a1 - a0) * i / n;
            fan.rim((float) (cx + Math.cos(a) * r), (float) (cy + Math.sin(a) * r), colour);
        }
        close(own);
    }

    /** A ring stroke from radius {@code r - w/2} to {@code r + w/2}. */
    static void ring(GuiGraphics g, double cx, double cy, double r, double w, int colour) {
        arc(g, cx, cy, r, w, 0, Math.PI * 2, colour);
    }

    /** An arc stroke between two angles (radians, clockwise from 3 o'clock, y down). */
    static void arc(GuiGraphics g, double cx, double cy, double r, double w, double a0, double a1, int colour) {
        if (r <= 0 || w <= 0 || (colour >>> 24) == 0 || a1 <= a0) return;
        Matrix4f m = g.pose().last().pose();
        int n = Math.max(2, (int) Math.ceil(SEGMENTS * (a1 - a0) / (Math.PI * 2)));
        double ri = Math.max(0, r - w / 2), ro = r + w / 2;
        boolean own = open();
        float px0 = 0, py0 = 0, px1 = 0, py1 = 0; // the previous outer and inner points
        for (int i = 0; i <= n; i++) {
            double a = a0 + (a1 - a0) * i / n;
            float c = (float) Math.cos(a), s = (float) Math.sin(a);
            float ox = (float) (cx + c * ro), oy = (float) (cy + s * ro);
            float ix = (float) (cx + c * ri), iy = (float) (cy + s * ri);
            if (i > 0) {
                // the strip's two triangles for this step, as GL split them: (o0, i0, o1) and (i0, o1, i1)
                tri(m, px0, py0, colour, px1, py1, colour, ox, oy, colour);
                tri(m, px1, py1, colour, ox, oy, colour, ix, iy, colour);
            }
            px0 = ox; py0 = oy; px1 = ix; py1 = iy;
        }
        close(own);
    }

    /** A line of width {@code w} with a colour gradient from end A to end B. */
    static void line(GuiGraphics g, double x1, double y1, double x2, double y2, double w, int colourA, int colourB) {
        if (w <= 0 || ((colourA >>> 24) == 0 && (colourB >>> 24) == 0)) return;
        double dx = x2 - x1, dy = y2 - y1, len = Math.hypot(dx, dy);
        if (len < 0.01) return;
        double nx = -dy / len * w / 2, ny = dx / len * w / 2;
        Matrix4f m = g.pose().last().pose();
        boolean own = open();
        float ax = (float) (x1 + nx), ay = (float) (y1 + ny), bx = (float) (x1 - nx), by = (float) (y1 - ny);
        float cx = (float) (x2 - nx), cy = (float) (y2 - ny), dx2 = (float) (x2 + nx), dy2 = (float) (y2 + ny);
        // the quad as Minecraft's quad index buffer splits it: (0, 1, 2) and (2, 3, 0)
        tri(m, ax, ay, colourA, bx, by, colourA, cx, cy, colourB);
        tri(m, cx, cy, colourB, dx2, dy2, colourB, ax, ay, colourA);
        close(own);
    }

    /** A solid quadratic curve of width {@code w} (an active chord): one strip, so its joints neither gap nor overlap. */
    static void curve(GuiGraphics g, double x1, double y1, double cx, double cy, double x2, double y2, double w, int colour) {
        if (w <= 0 || (colour >>> 24) == 0) return;
        Matrix4f m = g.pose().last().pose();
        boolean own = open();
        float pax = 0, pay = 0, pbx = 0, pby = 0; // the previous point's two edges
        boolean started = false;
        for (int i = 0; i <= CURVE_STEPS; i++) {
            double t = (double) i / CURVE_STEPS, u = 1 - t;
            double x = u * u * x1 + 2 * u * t * cx + t * t * x2, y = u * u * y1 + 2 * u * t * cy + t * t * y2;
            double dx = u * (cx - x1) + t * (x2 - cx), dy = u * (cy - y1) + t * (y2 - cy), len = Math.hypot(dx, dy);
            if (len < 1e-6) continue;
            double nx = -dy / len * w / 2, ny = dx / len * w / 2;
            float ax = (float) (x + nx), ay = (float) (y + ny), bx = (float) (x - nx), by = (float) (y - ny);
            if (started) {
                tri(m, pax, pay, colour, pbx, pby, colour, ax, ay, colour);
                tri(m, pbx, pby, colour, ax, ay, colour, bx, by, colour);
            }
            pax = ax; pay = ay; pbx = bx; pby = by;
            started = true;
        }
        close(own);
    }

    /**
     * A dashed quadratic curve (the chords): sampled into segments, dash and gap in screen px.
     */
    static void dashedCurve(GuiGraphics g, double x1, double y1, double cx, double cy, double x2, double y2,
                            double w, double dash, double gap, int colour) {
        if ((colour >>> 24) == 0) return;
        boolean own = open();
        int n = 48;
        double px = x1, py = y1, carried = 0;
        boolean on = true;
        for (int i = 1; i <= n; i++) {
            double t = (double) i / n, u = 1 - t;
            double x = u * u * x1 + 2 * u * t * cx + t * t * x2, y = u * u * y1 + 2 * u * t * cy + t * t * y2;
            double segLen = Math.hypot(x - px, y - py), pos = 0;
            while (pos < segLen) {
                double want = (on ? dash : gap) - carried;
                double step = Math.min(want, segLen - pos);
                double sx = px + (x - px) * pos / segLen, sy = py + (y - py) * pos / segLen;
                double ex = px + (x - px) * (pos + step) / segLen, ey = py + (y - py) * (pos + step) / segLen;
                if (on) line(g, sx, sy, ex, ey, w, colour, colour);
                pos += step;
                carried += step;
                if (carried >= (on ? dash : gap) - 1e-6) {
                    on = !on;
                    carried = 0;
                }
            }
            px = x;
            py = y;
        }
        close(own);
    }
}
