package games.brennan.dungeontrain.client.constellation;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import games.brennan.dungeontrain.client.SkyDomeDraw;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The tear along hidden blocks: the sky tear's thin white line and its sparks ({@link ConstellationCrack})
 * wherever a block hidden in front of a star ({@link ConstellationOcclusion}) meets the visible world.
 *
 * <p>Every block edge that can be on the outline of the hidden blocks, seen from the eye, is drawn as a
 * strip {@link ConstellationCrack#LINE} wide on screen, with sparks packed close to it. The caller's
 * stencil keeps only the part outside the cut and over a block (never over night), and the depth test
 * drops what a nearer block covers, so the line lands exactly on the cut's edge.</p>
 *
 * <p>The edge lists and the outline test are pure maths, unit-tested; {@link #draw} is render thread only.</p>
 */
final class ConstellationBlockTear {

    /** Spark spots along one block edge. */
    static final int SPOTS = 8;
    /** Spark lanes outward from the edge. */
    static final int LANES = 5;
    /** Gap between lanes, in line widths. */
    static final float LANE = 0.75f;
    /** How fast the sparks thin out away from the line's middle, in line widths. */
    static final float FOCUS = 1.2f;
    /** The thinnest the band gets, at its outside: this share of spots lit. */
    static final float SPARSEST = 0.04f;
    /** In a flowing mode, how far one spark travels, in line widths. */
    static final float TRAVEL = 1.5f;
    /** The most sparks drawn in a frame, over every edge. */
    static final int MAX_SPARKS = 6000;
    /**
     * How far every vertex is pulled toward the eye, as a share of its distance: the same place on
     * screen, a hair nearer, so a line lying on the floor beside a hidden floor block does not flicker.
     */
    static final float NUDGE = 0.002f;

    private ConstellationBlockTear() {}

    /**
     * One block edge that may be on the hidden blocks' outline: from block corner {@code (x, y, z)} one
     * block along {@code axis} (0 x, 1 y, 2 z), in {@code subLevel}'s grid (null for the world).
     * {@code around} holds which of the four cells round it are hidden: bit {@code i + 2j}, where
     * {@code i} and {@code j} are 1 on the + side of the edge's first and second cross axes. {@code level}
     * is how hidden the most hidden of them is.
     */
    record Edge(UUID subLevel, int x, int y, int z, int axis, int around, float level) {}

    /** The cross axes of an edge along {@code axis}, in order. */
    static int[] crossAxes(int axis) {
        return switch (axis) {
            case 0 -> new int[] {1, 2};
            case 1 -> new int[] {0, 2};
            default -> new int[] {0, 1};
        };
    }

    /**
     * Every edge of the hidden blocks that has a cell round it not hidden: an edge with hidden cells on
     * all four sides is buried and never on the outline. Each edge once. Blocks on different carriages,
     * or on a carriage and in the world, never share an edge.
     */
    static List<Edge> edges(Map<ConstellationOcclusion.Hidden, Float> levels) {
        Map<UUID, Map<Long, Float>> bySub = new HashMap<>();
        for (Map.Entry<ConstellationOcclusion.Hidden, Float> e : levels.entrySet()) {
            if (e.getValue() <= 0f) continue;
            bySub.computeIfAbsent(e.getKey().subLevel(), k -> new HashMap<>()).put(e.getKey().pos(), e.getValue());
        }
        List<Edge> out = new ArrayList<>();
        int[] c = new int[3];
        int[] cell = new int[3];
        for (Map.Entry<UUID, Map<Long, Float>> sub : bySub.entrySet()) {
            Map<Long, Float> cells = sub.getValue();
            Set<Long> seen = new HashSet<>();
            for (long pos : cells.keySet()) {
                int bx = BlockPos.getX(pos), by = BlockPos.getY(pos), bz = BlockPos.getZ(pos);
                for (int axis = 0; axis < 3; axis++) {
                    int[] cross = crossAxes(axis);
                    for (int u = 0; u < 2; u++) {
                        for (int v = 0; v < 2; v++) {
                            c[0] = bx;
                            c[1] = by;
                            c[2] = bz;
                            c[cross[0]] += u;
                            c[cross[1]] += v;
                            // corners are packed 3 apart so the axis fits in the low bits
                            long key = BlockPos.asLong(c[0], c[1], c[2]) * 3 + axis;
                            if (!seen.add(key)) continue;
                            int around = 0;
                            float level = 0f;
                            for (int i = 0; i < 2; i++) {
                                for (int j = 0; j < 2; j++) {
                                    cell[0] = c[0];
                                    cell[1] = c[1];
                                    cell[2] = c[2];
                                    cell[cross[0]] += i - 1;
                                    cell[cross[1]] += j - 1;
                                    Float l = cells.get(BlockPos.asLong(cell[0], cell[1], cell[2]));
                                    if (l != null) {
                                        around |= 1 << (i + 2 * j);
                                        level = Math.max(level, l);
                                    }
                                }
                            }
                            if (around != 0b1111) out.add(new Edge(sub.getKey(), c[0], c[1], c[2], axis, around, level));
                        }
                    }
                }
            }
        }
        return out;
    }

    /**
     * Is {@code edge} on the hidden blocks' outline seen from {@code eye} (in the edge's own grid), and
     * which way is out? Looking along the edge, the eye's ray through it crosses the cell it comes from
     * and the cell it goes on into; if either is hidden the edge is inside the cut. Otherwise it is on the
     * outline when exactly one of the two side cells is hidden, and out is toward the other one.
     *
     * @return {@code {p, q}}, the outward side (+1 or -1) along the edge's two cross axes; null when the
     *     edge is not on the outline, or the eye is level with one of its faces
     */
    static int[] outline(Edge edge, double eyeX, double eyeY, double eyeZ) {
        int[] cross = crossAxes(edge.axis());
        double[] eye = {eyeX - edge.x(), eyeY - edge.y(), eyeZ - edge.z()};
        double cp = eye[cross[0]], cq = eye[cross[1]];
        if (Math.abs(cp) < 1.0e-4 || Math.abs(cq) < 1.0e-4) return null;
        int sp = cp > 0 ? 1 : 0, sq = cq > 0 ? 1 : 0;
        int around = edge.around();
        if (hidden(around, sp, sq) || hidden(around, 1 - sp, 1 - sq)) return null;
        boolean a = hidden(around, sp, 1 - sq), b = hidden(around, 1 - sp, sq);
        if (a == b) return null;
        int ei = a ? 1 - sp : sp, ej = a ? sq : 1 - sq;
        return new int[] {2 * ei - 1, 2 * ej - 1};
    }

    private static boolean hidden(int around, int i, int j) {
        return (around & (1 << (i + 2 * j))) != 0;
    }

    /**
     * The sparks on one edge at {@code time} seconds, as {@code {t, out, alpha}}: {@code t} along the edge
     * (0..1), {@code out} line widths outward from the edge. {@link #SPOTS} spots along it, {@link #LANES}
     * lanes out; nearly every spot on the line is lit, very few past a couple of line widths. Each spot
     * twinkles or flows as the sky tear's do ({@link ConstellationCrack#flow()}), on its own beat.
     *
     * @param seed this edge's own number, so every edge sparkles differently and the same each frame
     * @param out  where the sparks go, three floats each, from {@code at}
     * @return the new end of {@code out}'s used part, never past {@code limit}
     */
    static int sparks(int seed, double time, ConstellationCrack.Flow how, float[] out, int at, int limit) {
        for (int s = 0; s < SPOTS; s++) {
            for (int l = 0; l < LANES; l++) {
                if (at + 3 > limit) return at;
                float o = l * LANE;
                float f = (o - 0.5f) / FOCUS;
                float keep = Math.max(SPARSEST, (float) Math.exp(-f * f));
                float t = (s + 0.5f) / SPOTS;
                if (how != ConstellationCrack.Flow.STILL) {
                    double trip = time * ConstellationCrack.FLOW_RATE + hash(s, l, seed + 41);
                    int k = (int) Math.floor(trip);
                    float u = (float) (trip - k);
                    if (hash(s, l, seed + 151 * k) >= keep) continue;
                    float travel = (how == ConstellationCrack.Flow.OUTWARD ? 1f : -1f) * (u - 0.5f) * TRAVEL;
                    float jt = (hash(s, l, seed + 151 * k + 1) - 0.5f) / SPOTS;
                    out[at++] = clamp01(t + jt);
                    out[at++] = Math.max(0f, o + travel);
                    out[at++] = (float) Math.sin(Math.PI * u);
                    continue;
                }
                int beat = (int) Math.floor(time * ConstellationCrack.TWINKLE + hash(s, l, seed + 31) * 8.0);
                if (hash(s, l, seed + 131 * beat) >= keep) continue;
                float jt = (hash(s, l, seed + 131 * beat + 1) - 0.5f) / SPOTS;
                float jo = (hash(s, l, seed + 131 * beat + 2) - 0.5f) * LANE;
                out[at++] = clamp01(t + jt);
                out[at++] = Math.max(0f, o + jo);
                out[at++] = 1f;
            }
        }
        return at;
    }

    /** An edge's own number for {@link #sparks}. */
    static int seedOf(Edge e) {
        return Objects.hash(e.subLevel(), e.x(), e.y(), e.z(), e.axis());
    }

    // ---- the draw ---------------------------------------------------------------------------------

    /** The levels {@link #edgesOf} last listed, and the list: unchanged levels keep it. */
    private static Map<ConstellationOcclusion.Hidden, Float> listedLevels;
    private static List<Edge> listed = List.of();
    private static float[] sparkBuffer = new float[3 * 256];

    /** {@link #edges}, listed again only when the levels have changed. */
    static List<Edge> edgesOf(Map<ConstellationOcclusion.Hidden, Float> levels) {
        if (levels != listedLevels) {
            listed = edges(levels);
            listedLevels = levels;
        }
        return listed;
    }

    /**
     * The line and sparks along every outline edge, white at {@code alpha} times each edge's level, in
     * the caller's stencil and depth state. Carriage edges are placed with their carriage's render pose.
     *
     * @param lineAngle the line's width on screen, as an angle in radians
     */
    static void draw(Matrix4f view, List<Edge> edges, Map<UUID, dev.ryanhcode.sable.sublevel.ClientSubLevel> subs,
                     Vec3 cam, float partialTick, float alpha, float lineAngle, double time) {
        if (edges.isEmpty() || alpha <= 0f) return;
        ConstellationCrack.Flow how = ConstellationCrack.flow();
        Map<UUID, dev.ryanhcode.sable.companion.math.Pose3dc> poses = new HashMap<>();
        Map<UUID, Vector3d> eyes = new HashMap<>();
        Vector3d world = new Vector3d(cam.x, cam.y, cam.z);
        Vector3d local = new Vector3d();
        Vector3f a = new Vector3f(), b = new Vector3f(), out = new Vector3f();
        Vector3f side = new Vector3f(), dir = new Vector3f(), at = new Vector3f(), up = new Vector3f();
        int sparksUsed = 0;
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int quads = 0;
        for (Edge e : edges) {
            float edgeAlpha = alpha * Math.min(1f, e.level());
            if (edgeAlpha <= 0f) continue;
            dev.ryanhcode.sable.companion.math.Pose3dc pose = null;
            Vector3d eye = world;
            if (e.subLevel() != null) {
                if (!poses.containsKey(e.subLevel())) {
                    var sub = subs.get(e.subLevel());
                    var p = sub == null ? null : sub.renderPose(partialTick);
                    poses.put(e.subLevel(), p);
                    if (p != null) eyes.put(e.subLevel(), p.transformPositionInverse(new Vector3d(cam.x, cam.y, cam.z)));
                }
                pose = poses.get(e.subLevel());
                if (pose == null) continue;
                eye = eyes.get(e.subLevel());
            }
            int[] outward = outline(e, eye.x, eye.y, eye.z);
            if (outward == null) continue;
            int[] cross = crossAxes(e.axis());
            place(e, 0f, 0f, 0f, 0f, pose, cam, local, a);
            place(e, 1f, 0f, 0f, 0f, pose, cam, local, b);
            // the outward direction, placed as a point half a block out from the edge's middle
            int[] o = new int[3];
            o[cross[0]] = outward[0];
            o[cross[1]] = outward[1];
            place(e, 0.5f, 0.5f * o[0], 0.5f * o[1], 0.5f * o[2], pose, cam, local, out);
            Vector3f mid = new Vector3f(a).add(b).mul(0.5f);
            out.sub(mid);

            dir.set(b).sub(a);
            if (dir.lengthSquared() < 1.0e-8f) continue;
            dir.normalize();
            int argb = SkyDomeDraw.argb(edgeAlpha, ConstellationCrack.GLOW_RGB);
            // the line, LINE wide outside the edge, run on past both ends so corners close
            float wa = lineAngle * a.length(), wb = lineAngle * b.length();
            sideAt(dir, a, out, side);
            Vector3f a0 = new Vector3f(a).sub(new Vector3f(dir).mul(wa));
            Vector3f a1 = new Vector3f(a0).add(new Vector3f(side).mul(wa));
            sideAt(dir, b, out, side);
            Vector3f b0 = new Vector3f(b).add(new Vector3f(dir).mul(wb));
            Vector3f b1 = new Vector3f(b0).add(new Vector3f(side).mul(wb));
            // straddle the edge a little inward too, so no gap opens against the cut
            Vector3f a2 = new Vector3f(a0).sub(new Vector3f(side).mul(0.5f * wa));
            Vector3f b2 = new Vector3f(b0).sub(new Vector3f(side).mul(0.5f * wb));
            vertex(bb, view, a2, argb);
            vertex(bb, view, b2, argb);
            vertex(bb, view, b1, argb);
            vertex(bb, view, a1, argb);
            quads++;

            if (sparksUsed >= MAX_SPARKS) continue;
            int end = sparks(seedOf(e), time, how, sparkBuffer(), 0, Math.min(sparkBuffer.length,
                3 * (MAX_SPARKS - sparksUsed)));
            for (int k = 0; k < end; k += 3) {
                float t = sparkBuffer[k], off = sparkBuffer[k + 1], sa = sparkBuffer[k + 2];
                if (sa <= 0f) continue;
                at.set(a).lerp(b, t);
                float w = lineAngle * at.length();
                sideAt(dir, at, out, side);
                at.add(new Vector3f(side).mul((off + 0.5f) * w));
                float half = ConstellationCrack.SPARK / ConstellationCrack.LINE * w / 2f;
                up.set(side).cross(at).normalize().mul(half);
                Vector3f s = new Vector3f(side).mul(half);
                int col = sa >= 1f ? argb : SkyDomeDraw.argb(edgeAlpha * sa, ConstellationCrack.GLOW_RGB);
                vertex(bb, view, new Vector3f(at).sub(s).sub(up), col);
                vertex(bb, view, new Vector3f(at).add(s).sub(up), col);
                vertex(bb, view, new Vector3f(at).add(s).add(up), col);
                vertex(bb, view, new Vector3f(at).sub(s).add(up), col);
                quads++;
                sparksUsed++;
            }
        }
        MeshData mesh = bb.build();
        if (mesh == null) return;
        if (quads == 0) {
            mesh.close();
            return;
        }
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferUploader.drawWithShader(mesh);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static float[] sparkBuffer() {
        int need = 3 * SPOTS * LANES;
        if (sparkBuffer.length < need) sparkBuffer = new float[need];
        return sparkBuffer;
    }

    /**
     * The unit direction across the edge at {@code p} (camera-relative), square to the edge and to the
     * view ray there, turned to the outward side.
     */
    private static void sideAt(Vector3f dir, Vector3f p, Vector3f outward, Vector3f dest) {
        dest.set(dir).cross(p);
        if (dest.lengthSquared() < 1.0e-12f) {
            dest.set(outward);
        }
        dest.normalize();
        if (dest.dot(outward) < 0f) dest.negate();
    }

    /**
     * The point {@code t} along edge {@code e}, moved {@code (ox, oy, oz)} in its grid, camera-relative,
     * into {@code dest}.
     */
    private static void place(Edge e, float t, float ox, float oy, float oz,
                              dev.ryanhcode.sable.companion.math.Pose3dc pose, Vec3 cam, Vector3d scratch, Vector3f dest) {
        scratch.set(e.x() + ox, e.y() + oy, e.z() + oz);
        switch (e.axis()) {
            case 0 -> scratch.x += t;
            case 1 -> scratch.y += t;
            default -> scratch.z += t;
        }
        if (pose != null) pose.transformPosition(new Vector3d(scratch), scratch);
        dest.set((float) (scratch.x - cam.x), (float) (scratch.y - cam.y), (float) (scratch.z - cam.z));
    }

    /** One vertex, pulled toward the eye by {@link #NUDGE}: the same pixel, a hair nearer. */
    private static void vertex(BufferBuilder bb, Matrix4f view, Vector3f p, int argb) {
        float k = 1f - NUDGE;
        bb.addVertex(view, p.x * k, p.y * k, p.z * k).setColor(argb);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float hash(int i, int j, int s) {
        int h = (i * 73856093) ^ (j * 19349663) ^ (s * 83492791);
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }
}
