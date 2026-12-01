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
     * One block edge of the hidden blocks: from block corner {@code (x, y, z)} one block along
     * {@code axis} (0 x, 1 y, 2 z), in {@code subLevel}'s grid (null for the world). Of the four cells
     * round it, {@code around} holds which are hidden and {@code solid} which of the rest are opaque:
     * bit {@code i + 2j}, where {@code i} and {@code j} are 1 on the + side of the edge's first and second
     * cross axes.
     */
    record Edge(UUID subLevel, int x, int y, int z, int axis, int around, int solid) {}

    /** The cross axes of an edge along {@code axis}, in order. */
    static int[] crossAxes(int axis) {
        return switch (axis) {
            case 0 -> CROSS_X;
            case 1 -> CROSS_Y;
            default -> CROSS_Z;
        };
    }

    private static final int[] CROSS_X = {1, 2}, CROSS_Y = {0, 2}, CROSS_Z = {0, 1};

    /** Which cells of a grid are opaque: {@code subLevel} null for the world, else that carriage's plot. */
    @FunctionalInterface
    interface Solids {
        ConstellationOcclusion.Cells of(UUID subLevel);
    }

    /**
     * Every edge of the {@code hidden} blocks that has a cell round it not hidden: an edge with hidden
     * cells on all four sides is buried and never on the outline. Each edge once. Blocks on different
     * carriages, or on a carriage and in the world, never share an edge.
     */
    static List<Edge> edges(Set<ConstellationOcclusion.Hidden> hidden, Solids solids) {
        Map<UUID, Set<Long>> bySub = new HashMap<>();
        for (ConstellationOcclusion.Hidden h : hidden) {
            bySub.computeIfAbsent(h.subLevel(), k -> new HashSet<>()).add(h.pos());
        }
        List<Edge> out = new ArrayList<>();
        int[] c = new int[3];
        int[] cell = new int[3];
        for (Map.Entry<UUID, Set<Long>> sub : bySub.entrySet()) {
            Set<Long> cells = sub.getValue();
            ConstellationOcclusion.Cells opaque = solids.of(sub.getKey());
            Set<Long> seen = new HashSet<>();
            for (long pos : cells) {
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
                            int around = 0, solid = 0;
                            for (int i = 0; i < 2; i++) {
                                for (int j = 0; j < 2; j++) {
                                    cell[0] = c[0];
                                    cell[1] = c[1];
                                    cell[2] = c[2];
                                    cell[cross[0]] += i - 1;
                                    cell[cross[1]] += j - 1;
                                    int bit = 1 << (i + 2 * j);
                                    if (cells.contains(BlockPos.asLong(cell[0], cell[1], cell[2]))) around |= bit;
                                    else if (opaque != null && opaque.opaqueAt(cell[0], cell[1], cell[2])) solid |= bit;
                                }
                            }
                            if (around != 0b1111) out.add(new Edge(sub.getKey(), c[0], c[1], c[2], axis, around, solid));
                        }
                    }
                }
            }
        }
        return out;
    }

    /** What the eye's ray meets first on one side of an edge. */
    private static final int OPEN = 0, HIDDEN = 1, SHOWN = 2;

    /**
     * Is {@code edge} on the hidden blocks' outline seen from {@code eye} (in the edge's own grid), and
     * which way is out? Looking along the edge, a ray just to either side of it passes the cell toward
     * the eye, then that side's cell, then the cell beyond. The edge is on the outline when one side's
     * ray meets a hidden block first and the other's does not (a shown block, or open air past the four
     * cells: the stencil at draw time keeps the line off the night).
     *
     * @return {@code {p, q}}, the outward side (+1 or -1) along the edge's two cross axes; null when the
     *     edge is not on the outline, or the eye is level with one of its faces
     */
    static int[] outline(Edge edge, double eyeX, double eyeY, double eyeZ) {
        int[] cross = crossAxes(edge.axis());
        double ex = eyeX - edge.x(), ey = eyeY - edge.y(), ez = eyeZ - edge.z();
        double cp = cross[0] == 0 ? ex : ey;
        double cq = cross[1] == 1 ? ey : ez;
        if (Math.abs(cp) < 1.0e-4 || Math.abs(cq) < 1.0e-4) return null;
        int sp = cp > 0 ? 1 : 0, sq = cq > 0 ? 1 : 0;
        int a = first(edge, sp, sq, sp, 1 - sq), b = first(edge, sp, sq, 1 - sp, sq);
        if ((a == HIDDEN) == (b == HIDDEN)) return null;
        int ei = a == HIDDEN ? 1 - sp : sp, ej = a == HIDDEN ? sq : 1 - sq;
        return new int[] {2 * ei - 1, 2 * ej - 1};
    }

    /** {@link #HIDDEN}, {@link #SHOWN} or {@link #OPEN}: the first of the cell toward the eye, the side cell and the one beyond. */
    private static int first(Edge e, int ni, int nj, int si, int sj) {
        int k = kind(e, ni, nj);
        if (k != OPEN) return k;
        k = kind(e, si, sj);
        return k != OPEN ? k : kind(e, 1 - ni, 1 - nj);
    }

    private static int kind(Edge e, int i, int j) {
        int bit = 1 << (i + 2 * j);
        return (e.around() & bit) != 0 ? HIDDEN : (e.solid() & bit) != 0 ? SHOWN : OPEN;
    }

    /**
     * How hidden the most hidden block round {@code e} is, in {@code levels}.
     */
    static float levelOf(Edge e, Map<ConstellationOcclusion.Hidden, Float> levels) {
        int[] cross = crossAxes(e.axis());
        int[] cell = new int[3];
        float level = 0f;
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                if ((e.around() & (1 << (i + 2 * j))) == 0) continue;
                cell[0] = e.x();
                cell[1] = e.y();
                cell[2] = e.z();
                cell[cross[0]] += i - 1;
                cell[cross[1]] += j - 1;
                Float l = levels.get(new ConstellationOcclusion.Hidden(e.subLevel(), BlockPos.asLong(cell[0], cell[1], cell[2])));
                if (l != null) level = Math.max(level, l);
            }
        }
        return level;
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

    /** The hidden blocks {@link #edgesOf} last listed, and the list: the same blocks keep it. */
    private static Set<ConstellationOcclusion.Hidden> listedBlocks = Set.of();
    private static List<Edge> listed = List.of();
    private static float[] sparkBuffer = new float[3 * SPOTS * LANES];

    /**
     * {@link #edges} of the blocks in {@code levels}, listed again only when which blocks are there
     * changes (not while they only fade), with their neighbours' solidity read then.
     */
    static List<Edge> edgesOf(Map<ConstellationOcclusion.Hidden, Float> levels, Solids solids) {
        if (!levels.keySet().equals(listedBlocks)) {
            listedBlocks = Set.copyOf(levels.keySet());
            listed = edges(listedBlocks, solids);
        }
        return listed;
    }

    /**
     * The line and sparks along every outline edge, white at {@code alpha} times each edge's level, in
     * the caller's stencil and depth state. Carriage edges are placed with their carriage's render pose.
     *
     * @param lineAngle the line's width on screen, as an angle in radians
     */
    static void draw(Matrix4f view, List<Edge> edges, Map<ConstellationOcclusion.Hidden, Float> levels,
                     Map<UUID, dev.ryanhcode.sable.sublevel.ClientSubLevel> subs,
                     Vec3 cam, float partialTick, float alpha, float lineAngle, double time) {
        if (edges.isEmpty() || alpha <= 0f) return;
        ConstellationCrack.Flow how = ConstellationCrack.flow();
        Map<UUID, dev.ryanhcode.sable.companion.math.Pose3dc> poses = new HashMap<>();
        Map<UUID, Vector3d> eyes = new HashMap<>();
        Vector3d world = new Vector3d(cam.x, cam.y, cam.z);
        Vector3d local = new Vector3d();
        Vector3f a = new Vector3f(), b = new Vector3f(), out = new Vector3f();
        Vector3f side = new Vector3f(), dir = new Vector3f(), at = new Vector3f(), up = new Vector3f();
        Vector3f p0 = new Vector3f(), p1 = new Vector3f(), p2 = new Vector3f(), p3 = new Vector3f(), s = new Vector3f();
        int[] o = new int[3];
        int sparksUsed = 0;
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int quads = 0;
        for (Edge e : edges) {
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
            float edgeAlpha = alpha * Math.min(1f, levelOf(e, levels));
            if (edgeAlpha <= 0f) continue;
            int[] cross = crossAxes(e.axis());
            place(e, 0f, 0f, 0f, 0f, pose, cam, local, a);
            place(e, 1f, 0f, 0f, 0f, pose, cam, local, b);
            // the outward direction, placed as a point half a block out from the edge's middle
            o[0] = o[1] = o[2] = 0;
            o[cross[0]] = outward[0];
            o[cross[1]] = outward[1];
            place(e, 0.5f, 0.5f * o[0], 0.5f * o[1], 0.5f * o[2], pose, cam, local, out);
            out.sub(at.set(a).add(b).mul(0.5f));

            dir.set(b).sub(a);
            if (dir.lengthSquared() < 1.0e-8f) continue;
            dir.normalize();
            int argb = SkyDomeDraw.argb(edgeAlpha, ConstellationCrack.GLOW_RGB);
            float wa = lineAngle * a.length(), wb = lineAngle * b.length();
            // the line from just inside the edge (no gap against the cut) to LINE outside it, run on
            // past both ends so corners close
            sideAt(dir, a, out, side);
            at.set(a).fma(-wa, dir);
            vertex(bb, view, p0.set(at).fma(-0.5f * wa, side), argb);
            p3.set(at).fma(wa, side);
            sideAt(dir, b, out, side);
            at.set(b).fma(wb, dir);
            vertex(bb, view, p1.set(at).fma(-0.5f * wb, side), argb);
            vertex(bb, view, p2.set(at).fma(wb, side), argb);
            vertex(bb, view, p3, argb);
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
                at.fma((off + 0.5f) * w, side);
                float half = ConstellationCrack.SPARK / ConstellationCrack.LINE * w / 2f;
                up.set(side).cross(at).normalize().mul(half);
                s.set(side).mul(half);
                int col = sa >= 1f ? argb : SkyDomeDraw.argb(edgeAlpha * sa, ConstellationCrack.GLOW_RGB);
                vertex(bb, view, p0.set(at).sub(s).sub(up), col);
                vertex(bb, view, p0.set(at).add(s).sub(up), col);
                vertex(bb, view, p0.set(at).add(s).add(up), col);
                vertex(bb, view, p0.set(at).sub(s).add(up), col);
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
