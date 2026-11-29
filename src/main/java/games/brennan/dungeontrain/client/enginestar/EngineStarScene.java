package games.brennan.dungeontrain.client.enginestar;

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
public record EngineStarScene(BlockPos block, Map<String, Vec3> stars) {

    /** Blocks from the centre to the edge of the sky: the cluster is about twice this across. */
    public static final double RADIUS = 2.0;
    /** Above the block's floor: a standing player's eye height, so they stand at The Engine. */
    public static final double EYE = 1.62;

    public static EngineStarScene build(BlockPos block, PerkTree tree, EngineStarLayout layout, double spin,
                                        float partialTick) {
        Pose3dc pose = renderPose(block, partialTick);
        double cos = Math.cos(spin), sin = Math.sin(spin);
        double cx = block.getX() + 0.5, cy = block.getY() + EYE, cz = block.getZ() + 0.5;
        Map<String, Vec3> out = new HashMap<>();
        for (PerkTree.Perk p : tree.perks()) {
            double[] u = layout.position(p.id());
            if (u == null) continue;
            double x = u[0] * cos - u[2] * sin, z = u[0] * sin + u[2] * cos;
            Vector3d at = new Vector3d(cx + x * RADIUS, cy + u[1] * RADIUS, cz + z * RADIUS);
            if (pose != null) pose.transformPosition(at);
            out.put(p.id(), new Vec3(at.x, at.y, at.z));
        }
        return new EngineStarScene(block, Map.copyOf(out));
    }

    /** The carriage's draw pose when {@code block} is a plot cell, else null (main world). */
    private static Pose3dc renderPose(BlockPos block, float partialTick) {
        SubLevel sub = Sable.HELPER.getContainingClient(new Vector3d(block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5));
        if (sub instanceof ClientSubLevel client && !client.isRemoved()) return client.renderPose(partialTick);
        return null;
    }

    /** Where the cluster's centre (The Engine) is, in world space. */
    public Vec3 centre() {
        return stars.getOrDefault(PerkTree.ROOT, Vec3.atCenterOf(block));
    }
}
