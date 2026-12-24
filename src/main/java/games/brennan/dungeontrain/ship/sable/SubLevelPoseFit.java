package games.brennan.dungeontrain.ship.sable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.math.LevelReusedVectors;
import dev.ryanhcode.sable.api.math.OrientedBoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.LevelExtension;
import dev.ryanhcode.sable.mixinterface.voxel_shape_iteration.FastVoxelShapeIterable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision;
import games.brennan.dungeontrain.event.TrainCrawlMirror;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.Collections;
import java.util.Iterator;
import java.util.function.Function;

/**
 * "Does this pose fit?" beside train blocks, for players who turned the Train Crawl option off.
 *
 * <p>Sable's own answer drops riders into a crawl in two ways. On the server the pose is picked
 * after the player's own tick has moved them by their velocity, and Sable skips train blocks for
 * that move, so a jump under a two-block ceiling is judged 0.42 to 0.62 blocks inside it. And
 * Sable's check shaves 0.05 off each side and reads the train one tick behind, while its collision
 * leaves a rider up to 1/16 into the side of a block, so brushing an overhead block counts as
 * standing in it.</p>
 *
 * <p>With the option off this judges the pose where the client last put the player, and refuses it
 * only when a block overlaps at both the train's last and current pose with {@link #SIDE_MARGIN}
 * shaved off each side. Height is never shaved: a gap too low to stand in still refuses standing.
 * With the option on (the default) it has no opinion and Sable decides as before.</p>
 */
public final class SubLevelPoseFit {

    /** Shaved off each horizontal side of the pose box. Sable's own check uses 0.05. */
    public static final double SIDE_MARGIN = 0.1;
    /** How far around the pose box a train counts as near. Sable's own figure. */
    private static final double REACH = 1.05;
    /** Vanilla's deflation of the pose box. */
    private static final double DEFLATE = 1.0E-7;

    /** The local player's own choice; client code keeps it current. Unset reads as on. */
    private static volatile boolean localCrawlEnabled = true;

    private SubLevelPoseFit() {}

    /** Called by the client whenever the local player's option is read or changed. */
    public static void setLocalCrawlEnabled(boolean enabled) {
        localCrawlEnabled = enabled;
    }

    /**
     * Whether {@code pose} fits, or null to leave the answer to vanilla and Sable: the option is
     * on for this player, or no train is within reach.
     */
    @Nullable
    public static Boolean fits(Player player, Pose pose) {
        if (crawlEnabled(player)) return null;
        Vec3 at = player.position();
        if (player instanceof PoseAnchor anchor && anchor.dungeontrain$confirmedPosition() != null) {
            at = anchor.dungeontrain$confirmedPosition();
        }
        AABB box = player.getDimensions(pose).makeBoundingBox(at).deflate(DEFLATE);
        Level level = player.level();
        BoundingBox3d reach = new BoundingBox3d(box);
        reach.expand(REACH);
        Iterator<SubLevel> near = Sable.HELPER.getAllIntersecting(level, reach).iterator();
        if (!near.hasNext()) return null;
        if (!level.noCollision(player, box)) return false;

        LevelReusedVectors sink = ((LevelExtension) level).sable$getJOMLSink();
        Function<BlockPos, Iterator<BoundingBox3dc>> shapes = pos -> {
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) return Collections.emptyIterator();
            return ((FastVoxelShapeIterable) state.getCollisionShape(level, pos)).sable$allBoxes();
        };
        while (near.hasNext()) {
            SubLevel subLevel = near.next();
            if (blockedAtBoth(box, subLevel.lastPose(), subLevel.logicalPose(), shapes, sink)) return false;
        }
        return true;
    }

    private static boolean crawlEnabled(Player player) {
        if (player instanceof ServerPlayer) return TrainCrawlMirror.isEnabled(player);
        // Other players on a client take their pose from the server.
        return !player.isLocalPlayer() || localCrawlEnabled;
    }

    /** Refused only when a block is in the way wherever the train was during the tick. */
    static boolean blockedAtBoth(AABB box, Pose3dc last, Pose3dc current,
                                 Function<BlockPos, Iterator<BoundingBox3dc>> shapes, LevelReusedVectors sink) {
        return overlaps(box, last, shapes, sink) && overlaps(box, current, shapes, sink);
    }

    /** Sable's fit walk (CanFallAtleastHelper) for one sub-level pose, with {@link #SIDE_MARGIN}. */
    static boolean overlaps(AABB box, Pose3dc pose, Function<BlockPos, Iterator<BoundingBox3dc>> shapes,
                            LevelReusedVectors sink) {
        sink.entityBoxOrientation.identity().rotateY(SubLevelEntityCollision.getHitBoxYaw(pose));
        OrientedBoundingBox3d playerBox = new OrientedBoundingBox3d(
                (box.minX + box.maxX) / 2.0, (box.minY + box.maxY) / 2.0, (box.minZ + box.maxZ) / 2.0,
                box.getXsize() - 2.0 * SIDE_MARGIN, box.getYsize(), box.getZsize() - 2.0 * SIDE_MARGIN,
                sink.entityBoxOrientation, sink);
        OrientedBoundingBox3d blockBox = new OrientedBoundingBox3d(sink);
        blockBox.getOrientation().set(pose.orientation());

        BoundingBox3d local = new BoundingBox3d(box);
        local.transformInverse(pose, new Matrix4d());
        Vector3d center = new Vector3d();
        Vector3d push = new Vector3d();
        for (BlockPos pos : BlockPos.betweenClosed(
                BlockPos.containing(local.minX, local.minY - 1.0, local.minZ),
                BlockPos.containing(local.maxX, local.maxY, local.maxZ))) {
            Iterator<BoundingBox3dc> boxes = shapes.apply(pos);
            while (boxes.hasNext()) {
                BoundingBox3dc shape = boxes.next();
                shape.center(center);
                blockBox.getPosition().set(pos.getX() + center.x, pos.getY() + center.y, pos.getZ() + center.z);
                pose.transformPosition(blockBox.getPosition());
                shape.size(blockBox.getDimensions());
                OrientedBoundingBox3d.sat(playerBox, blockBox, push);
                if (push.lengthSquared() > 0.0 && push.x() != Double.MAX_VALUE
                        && push.y() != Double.MAX_VALUE && push.z() != Double.MAX_VALUE) {
                    return true;
                }
            }
        }
        return false;
    }
}
