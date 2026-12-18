package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.block.PerkBlocks;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.perks.PerkTree;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.Map;

/**
 * One Engine Star's stars in world space for this frame: the layout, spun and scaled round the point at a
 * standing player's eyes above the block, then through the carriage's render pose when the block is in a
 * carriage plot. The renderer draws these positions and the picker aims at the very same ones, so a star
 * is clicked where it is seen, moving train or not.
 */
public record EngineStarScene(BlockPos block, Map<String, Vec3> stars, Map<String, Vec3> classes, Vec3 surface,
                              Vec3 deep, EngineStarRise rise) {

    /** Blocks from the centre to the edge of the sky: the cluster is about twice this across. */
    public static final double RADIUS = 2.0;
    /** Above the block's floor: a standing player's eye height, so they stand at The Engine. */
    public static final double EYE = 1.62;
    /** A class's name hangs this far (unit radii) past its furthest perk, along its lobe. */
    public static final double CLASS_LABEL_OUT = 0.22;
    /**
     * How far into the window, under its carpet-thin top, the line up to The Engine fades away: seen from about
     * three blocks off at eye height, that end lands just inside the window's edge.
     */
    public static final double DEPTH = 0.25;

    public static EngineStarScene build(BlockPos block, PerkTree tree, EngineStarLayout layout, double spin,
                                        float partialTick, EngineStarRise rise) {
        ClientSubLevel sub = carriage(block);
        Pose3dc pose = sub == null ? null : sub.renderPose(partialTick);
        double turn = spin + rise.spin(); // whirling as it spreads out
        double cos = Math.cos(turn), sin = Math.sin(turn);
        double floor = PerkBlocks.STAR_HEIGHT;
        // the cell's bottom as drawn: down on a carpet or slab the star was put on top of, so the whole
        // scene (window top, rise, eye height, the fall's floor) sits on it rather than over it
        double base = block.getY()
            - games.brennan.dungeontrain.client.constellation.ConstellationCarpetSink.sink(block.asLong(), sub);
        // The Engine comes up from the window's top to eye height, and the rest spread out from it
        double cx = block.getX() + 0.5, cy = base + floor + (EYE - floor) * rise.rise, cz = block.getZ() + 0.5;
        Map<String, Vec3> out = new HashMap<>();
        for (PerkTree.Perk p : tree.perks()) {
            double[] u = layout.position(p.id());
            if (u == null) continue;
            out.put(p.id(), place(scaled(u, rise.bloom), cos, sin, cx, cy, cz, pose));
        }
        Map<String, Vec3> classes = new HashMap<>();
        for (PerkTree.PerkClass c : tree.classes()) {
            double[] u = classAnchor(tree, layout, c.id());
            if (u != null) classes.put(c.id(), place(scaled(u, rise.bloom), cos, sin, cx, cy, cz, pose));
        }
        // straight below The Engine: the window's top, and where the line has faded away inside it (through the
        // pose as the stars are, so they ride a carriage with them)
        double wy = base + floor;
        Vec3 surface = place(new double[] {0, 0, 0}, cos, sin, cx, wy, cz, pose);
        Vec3 deep = place(new double[] {0, -DEPTH / RADIUS, 0}, cos, sin, cx, wy, cz, pose);
        return new EngineStarScene(block, Map.copyOf(out), Map.copyOf(classes), surface, deep, rise);
    }

    private static double[] scaled(double[] u, double by) {
        return by == 1.0 ? u : new double[] {u[0] * by, u[1] * by, u[2] * by};
    }

    private static Vec3 place(double[] u, double cos, double sin, double cx, double cy, double cz, Pose3dc pose) {
        double x = u[0] * cos - u[2] * sin, z = u[0] * sin + u[2] * cos;
        Vector3d at = new Vector3d(cx + x * RADIUS, cy + u[1] * RADIUS, cz + z * RADIUS);
        if (pose != null) pose.transformPosition(at);
        return new Vec3(at.x, at.y, at.z);
    }

    /**
     * Where a class's name hangs, in unit layout space: out along the middle of its lobe (the mean of its
     * perks' directions), just past its furthest perk. Null for a class with no perks.
     */
    static double[] classAnchor(PerkTree tree, EngineStarLayout layout, String classId) {
        double sx = 0, sy = 0, sz = 0, far = 0;
        int n = 0;
        for (PerkTree.Perk p : tree.perksOf(classId)) {
            double[] u = layout.position(p.id());
            if (u == null) continue;
            sx += u[0];
            sy += u[1];
            sz += u[2];
            far = Math.max(far, Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]));
            n++;
        }
        double len = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (n == 0 || len < 1.0e-6) return null;
        double r = far + CLASS_LABEL_OUT;
        return new double[] {sx / len * r, sy / len * r, sz / len * r};
    }

    /**
     * Could the star at {@code block} be within {@code range} of {@code cam}? Its block centre in the world
     * (through its carriage's render pose when on one, as {@link #build} places it), without building the scene.
     */
    static boolean mayReach(BlockPos block, float partialTick, Vec3 cam, double range) {
        ClientSubLevel sub = carriage(block);
        Pose3dc pose = sub == null ? null : sub.renderPose(partialTick);
        Vector3d at = new Vector3d(block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5);
        if (pose != null) pose.transformPosition(at);
        double dx = at.x - cam.x, dy = at.y - cam.y, dz = at.z - cam.z;
        return dx * dx + dy * dy + dz * dz <= range * range;
    }

    /** The carriage whose plot holds {@code block}, else null (main world). */
    private static ClientSubLevel carriage(BlockPos block) {
        SubLevel sub = Sable.HELPER.getContainingClient(new Vector3d(block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5));
        return sub instanceof ClientSubLevel client && !client.isRemoved() ? client : null;
    }

    /** Where the cluster's centre (The Engine) is, in world space. */
    public Vec3 centre() {
        return stars.getOrDefault(PerkTree.ROOT, Vec3.atCenterOf(block));
    }
}
