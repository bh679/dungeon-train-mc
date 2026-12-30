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
 * With the option on (the default) this has no say: Sable decides, as it always has.</p>
 *
 * <p>FIXED ({@link TrainCrawlMode#FIXED}, on trial) only lets a player crawl by going forwards.
 * While they press forward Sable decides as with ON; while they do not, or just after a knock
 * ({@link RecentKnock}), they are judged as with the option off, so neither the train's own motion
 * nor a hit drops them into a crawl. On top of that a crawl entry ({@link TrainCrawlEntry}) refuses the
 * upright poses while it is on, so the player drops into a crawl. That entry works beside any low
 * block, a train's or the world's own, so it also works inside dimensional carriages and off the
 * train. The server follows the crawl its client reports until the player is upright again.</p>
 */
public final class SubLevelPoseFit {

    /** Shaved off each horizontal side of the pose box. Sable's own check uses 0.05. */
    public static final double SIDE_MARGIN = 0.1;
    /** How far around the pose box a train counts as near. Sable's own figure. */
    private static final double REACH = 1.05;
    /** Vanilla's deflation of the pose box. */
    private static final double DEFLATE = 1.0E-7;

    /** The local player's own choice; client code keeps it current. Unset reads as on. */
    private static volatile TrainCrawlMode localCrawlMode = TrainCrawlMode.ON;
    /** Whether the local player's crawl entry is on; the client keeps it current. */
    private static volatile boolean localCrawlEntry = false;
    /** Whether the local player is not going forwards by choice; the client keeps it current. */
    private static volatile boolean localStaysUp = false;

    private SubLevelPoseFit() {}

    /** Called by the client whenever the local player's option is read or changed. */
    public static void setLocalCrawlMode(TrainCrawlMode mode) {
        localCrawlMode = mode == null ? TrainCrawlMode.ON : mode;
    }

    /** Called by the client each time the local player's crawl entry turns on or off. */
    public static void setLocalCrawlEntry(boolean active) {
        localCrawlEntry = active;
    }

    /** Called by the client: true while the local player presses no forward, or was just knocked about. */
    public static void setLocalStaysUp(boolean staysUp) {
        localStaysUp = staysUp;
    }

    /**
     * Whether {@code pose} fits, or null to leave the answer to vanilla and Sable: the player's
     * choice is ON, or no train is within reach, or (FIXED) Sable still decides this case.
     */
    @Nullable
    public static Boolean fits(Player player, Pose pose) {
        TrainCrawlMode mode = modeOf(player);
        if (mode == null || mode == TrainCrawlMode.ON) return null;
        if (mode == TrainCrawlMode.OFF) return judge(player, pose);
        if (player instanceof ServerPlayer) return serverEntryFits(player, pose);
        if (localCrawlEntry) return isUpright(pose) ? Boolean.FALSE : null;
        return localStaysUp ? judge(player, pose) : null;
    }

    private static boolean isUpright(Pose pose) {
        return pose == Pose.STANDING || pose == Pose.CROUCHING;
    }

    /**
     * The server's side of a crawl its client reported. The client is believed: it is the side
     * that collides with train blocks, while the server's own view of a rider (moved through those
     * blocks, resting a little into the floor) can refuse every pose and leave them as they were.
     */
    @Nullable
    private static Boolean serverEntryFits(Player player, Pose pose) {
        TrainCrawlMirror.Entry entry = TrainCrawlMirror.entry(player);
        // The client reports every crawl by a train, so with none reported the player is upright.
        if (entry == TrainCrawlMirror.Entry.OFF) return judge(player, pose);
        if (entry == TrainCrawlMirror.Entry.RECOVERING && player.getPose() != Pose.SWIMMING) {
            TrainCrawlMirror.entryRecovered(player);
            return judge(player, pose);
        }
        if (pose != Pose.SWIMMING && !isUpright(pose)) return null;
        boolean train = trainNear(player, pose);
        if (!train && !blockNear(player)) return null;
        return followed(entry == TrainCrawlMirror.Entry.RECOVERING, pose == Pose.SWIMMING, train);
    }

    /**
     * The server's answer for a pose while it follows its client's crawl. While the crawl is on:
     * crawl, never upright. Once the client is upright again the server follows it beside a train;
     * beside the world's own blocks the game judges that correctly by itself (null).
     */
    @Nullable
    static Boolean followed(boolean recovering, boolean crawlPose, boolean trainNear) {
        if (!recovering) return crawlPose;
        return trainNear ? Boolean.TRUE : null;
    }

    /**
     * Whether one of the world's own blocks is within reach of {@code player} above crawling
     * height: something a body could be crawling under. Keeps a reported crawl out of open ground.
     */
    static boolean blockNear(Player player) {
        Vec3 at = player.position();
        double half = player.getDimensions(Pose.STANDING).width() / 2.0 + REACH;
        AABB band = new AABB(at.x - half, at.y + player.getDimensions(Pose.SWIMMING).height(), at.z - half,
                at.x + half, at.y + player.getDimensions(Pose.STANDING).height(), at.z + half).deflate(DEFLATE);
        return !player.level().noCollision(player, band);
    }

    /** Whether any train is within reach of {@code player} in {@code pose}, standing on it or not. */
    public static boolean trainNear(Player player, Pose pose) {
        BoundingBox3d reach = new BoundingBox3d(player.getDimensions(pose).makeBoundingBox(player.position()));
        reach.expand(REACH);
        return Sable.HELPER.getAllIntersecting(player.level(), reach).iterator().hasNext();
    }

    /** Whether a body in {@code box} is inside a block of any train near it, where the train is now. */
    public static boolean overlapsTrain(Level level, AABB box, double margin) {
        BoundingBox3d reach = new BoundingBox3d(box);
        reach.expand(REACH);
        LevelReusedVectors sink = ((LevelExtension) level).sable$getJOMLSink();
        Function<BlockPos, Iterator<BoundingBox3dc>> shapes = shapesOf(level);
        for (SubLevel subLevel : Sable.HELPER.getAllIntersecting(level, reach)) {
            if (overlaps(box, subLevel.logicalPose(), shapes, sink, margin)) return true;
        }
        return false;
    }

    private static Function<BlockPos, Iterator<BoundingBox3dc>> shapesOf(Level level) {
        return pos -> {
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) return Collections.emptyIterator();
            return ((FastVoxelShapeIterable) state.getCollisionShape(level, pos)).sable$allBoxes();
        };
    }

    /** DT's own answer: the pose judged where the client last put the player. Null with no train near. */
    @Nullable
    private static Boolean judge(Player player, Pose pose) {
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
        Function<BlockPos, Iterator<BoundingBox3dc>> shapes = shapesOf(level);
        while (near.hasNext()) {
            SubLevel subLevel = near.next();
            if (blockedAtBoth(box, subLevel.lastPose(), subLevel.logicalPose(), shapes, sink)) return false;
        }
        return true;
    }

    /** The choice that applies to {@code player} on this side, or null where this side does not pick their pose. */
    @Nullable
    private static TrainCrawlMode modeOf(Player player) {
        if (player instanceof ServerPlayer) return TrainCrawlMirror.mode(player);
        // Other players on a client take their pose from the server.
        return player.isLocalPlayer() ? localCrawlMode : null;
    }

    /** Refused only when a block is in the way wherever the train was during the tick. */
    static boolean blockedAtBoth(AABB box, Pose3dc last, Pose3dc current,
                                 Function<BlockPos, Iterator<BoundingBox3dc>> shapes, LevelReusedVectors sink) {
        return overlaps(box, last, shapes, sink) && overlaps(box, current, shapes, sink);
    }

    /** Sable's fit walk (CanFallAtleastHelper) for one sub-level pose, with {@link #SIDE_MARGIN}. */
    static boolean overlaps(AABB box, Pose3dc pose, Function<BlockPos, Iterator<BoundingBox3dc>> shapes,
                            LevelReusedVectors sink) {
        return overlaps(box, pose, shapes, sink, SIDE_MARGIN);
    }

    /** The same walk with {@code margin} shaved off each horizontal side of the box. */
    static boolean overlaps(AABB box, Pose3dc pose, Function<BlockPos, Iterator<BoundingBox3dc>> shapes,
                            LevelReusedVectors sink, double margin) {
        sink.entityBoxOrientation.identity().rotateY(SubLevelEntityCollision.getHitBoxYaw(pose));
        OrientedBoundingBox3d playerBox = new OrientedBoundingBox3d(
                (box.minX + box.maxX) / 2.0, (box.minY + box.maxY) / 2.0, (box.minZ + box.maxZ) / 2.0,
                box.getXsize() - 2.0 * margin, box.getYsize(), box.getZsize() - 2.0 * margin,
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
