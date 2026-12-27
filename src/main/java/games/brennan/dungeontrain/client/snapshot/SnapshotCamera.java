package games.brennan.dungeontrain.client.snapshot;

import games.brennan.dungeontrain.client.CinematicCameraController;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Picks a clip-safe, player-in-view third-person camera pose for a snapshot.
 *
 * <p>For the chosen {@link SnapshotTag} it evaluates several candidate angles
 * around the player (preferred direction first). Each candidate is ray-checked
 * from the player toward the camera against the world ({@link ClientLevel#clip}):
 * if a block is in the way the camera is pulled to open air <em>on the player's
 * side</em> of it, so the lens never sits inside a block and the player is never
 * occluded by world geometry. The candidate with the clearest line of sight
 * wins. If even the best angle can't see the player from at least
 * {@link #MIN_VISIBLE_DIST} blocks (boxed in), it returns {@code null} and the
 * director simply tries again shortly.</p>
 *
 * <p>World terrain is cleared by {@link ClientLevel#clip}; carriage walls are Sable
 * sub-level blocks that {@code clip} can't see, so a second pass
 * ({@link CarriageOcclusion}) ray-marches each candidate's camera→player line through
 * the nearby carriages' blocks and rejects any angle a wall occludes. If no candidate
 * has a clear, unobstructed view of the player the capture is skipped.</p>
 */
public final class SnapshotCamera {

    /** Keep the camera this far off a hit block so it isn't flush against the face. */
    private static final double CLIP_MARGIN = 0.4;
    /** Reject a framing that can't see the player from at least this far (too cramped). */
    private static final double MIN_VISIBLE_DIST = 2.5;
    /** Prefer well-lit moments — skip when the player's spot is darker than this (0-15). */
    private static final int MIN_LIGHT = 8;
    /** How far out to look for carriages whose walls might occlude an angle (covers the widest tag, SCENIC). */
    private static final double CARRIAGE_SCAN_RADIUS = 12.0;

    /**
     * {@link SnapshotTag#TRIBUTE} angles, in degrees off the way the player faces, best first: three-quarter
     * front shows their face and the flower at their feet side by side; from behind, they would hide it.
     */
    private static final double[] TRIBUTE_ANGLES = { 60, -60, 35, -35, 90, -90, 0, 135, -135, 180 };
    /** Each later tribute angle stands this much closer, so an earlier one wins when both are fully clear. */
    private static final double TRIBUTE_ANGLE_STEP = 0.01;
    /** Where a tribute shot aims: this far in front of the player and above their feet, so the ground is in frame. */
    private static final double TRIBUTE_AIM_FORWARD = 0.8;
    private static final double TRIBUTE_AIM_HEIGHT = 0.7;

    private SnapshotCamera() {}

    /**
     * A clip-safe pose framing the local player, or {@code null} if there is no clean
     * angle right now or the player's spot is too dark. <b>Must be called at
     * render time</b> ({@code player.position()} is the real world position
     * then — at tick time a player on a Sable ship reports far sub-level coords).
     * Thin overload over {@link #poseFor(ClientLevel, SnapshotTag, Entity, float)}.
     */
    public static CinematicCameraController.Pose poseFor(ClientLevel level, SnapshotTag tag, LocalPlayer player, float partialTick) {
        return poseFor(level, tag, (Entity) player, partialTick, SnapshotFraming.NONE);
    }

    /**
     * A clip-safe pose framing an arbitrary {@code subject} entity (the local player, or a remote
     * echo for the encounter-story screenshot), or {@code null} if there is no clean angle right now
     * or the subject's spot is too dark. <b>Must be called at render time</b> ({@code subject.position()}
     * is the real world position then — at tick time an entity on a Sable ship reports far sub-level
     * coords).
     */
    public static CinematicCameraController.Pose poseFor(ClientLevel level, SnapshotTag tag, Entity subject, float partialTick) {
        return poseFor(level, tag, subject, partialTick, SnapshotFraming.NONE);
    }

    /**
     * As above, but with {@code framing} restricting where the camera may stand — used by the
     * {@link SnapshotTag#THRESHOLD} shot to keep the lens inside the room copy the player is in and
     * out of the twin corridors. Pass {@link SnapshotFraming#NONE} for no restriction.
     */
    public static CinematicCameraController.Pose poseFor(ClientLevel level, SnapshotTag tag, Entity subject,
                                                         float partialTick, SnapshotFraming framing) {
        if (framing == null) framing = SnapshotFraming.NONE;
        // Prefer well-lit moments (checked here, in render space, so the light sample is at the real spot).
        BlockPos eye = BlockPos.containing(subject.getX(), subject.getEyeY(), subject.getZ());
        if (level.getMaxLocalRawBrightness(eye) < MIN_LIGHT) return null;

        Vec3 p = subject.position();
        Vec3 lookTarget = new Vec3(p.x, p.y + subject.getEyeHeight() * 0.85, p.z);
        // Ray origin at the subject's chest — a clear ray to the camera means the subject is visible.
        Vec3 from = new Vec3(p.x, p.y + subject.getBbHeight() * 0.6, p.z);

        double[] base = baseFor(tag);
        double dist = base[0], height = base[1];

        // Carriage walls are Sable sub-level blocks that level.clip can't see; snapshot the
        // nearby carriages once (this frame's render pose) so each candidate angle can be
        // rejected when a wall stands between the camera and the subject — see CarriageOcclusion.
        List<CarriageOcclusion.Carriage> carriages =
                CarriageOcclusion.gatherNearby(level, p, CARRIAGE_SCAN_RADIUS, partialTick);

        Vec3 best = null;
        double bestClear = -1.0;
        for (double[] dir : dirsFor(tag, subject.getYRot())) {
            Vec3 want = new Vec3(p.x + dir[0] * dist, p.y + height, p.z + dir[1] * dist);
            Vec3 adj = clipTowardOpenAir(level, subject, from, want);
            double clear = adj.distanceTo(from);
            // Reject this angle if it's too cramped by world geometry, or if a carriage wall
            // hides the subject's chest or head from it — only fully-clear angles can win.
            if (clear < MIN_VISIBLE_DIST) continue;
            // …or if it stands somewhere this shot is not allowed to look from — the next copy of a
            // tiled room, or inside a twin corridor. Nothing is in the way (clip just proved that),
            // which is exactly why the geometry has to say so. See SnapshotFraming.
            if (!framing.allows(adj)) continue;
            if (CarriageOcclusion.blocked(carriages, adj, from, lookTarget)) continue;
            if (clear > bestClear) {
                bestClear = clear;
                best = adj;
            }
        }
        if (best == null) return null; // no lit, clip-free, wall-free angle right now → skip + retry

        float[] yp = lookAt(best, tag == SnapshotTag.TRIBUTE ? tributeAim(p, subject.getYRot()) : lookTarget);
        return new CinematicCameraController.Pose(best, yp[0], yp[1]);
    }

    /** {horizontal distance, height above player} per tag. */
    private static double[] baseFor(SnapshotTag tag) {
        return switch (tag) {
            case COMBAT -> new double[] { 4.5, 2.0 };
            case GEAR   -> new double[] { 4.0, 1.8 };
            case LORE   -> new double[] { 3.5, 2.2 };
            case SOCIAL -> new double[] { 4.0, 1.6 };
            // Close enough that the blocks the player just set are readable, high enough to show
            // the room around them rather than a wall.
            case BUILDING -> new double[] { 4.0, 2.0 };
            // Nearly as wide as SCENIC: the subject is the room they have just walked into.
            case THRESHOLD -> new double[] { 6.5, 3.0 };
            // High enough to look down on the flower, near enough to fit a carriage.
            case TRIBUTE -> new double[] { 4.0, 2.2 };
            case SCENIC -> new double[] { 7.0, 3.5 };
        };
    }

    /** {@link SnapshotTag#TRIBUTE} directions for a player facing {@code yaw} (MC convention), best first. Pure. */
    static double[][] tributeDirs(float yaw) {
        double[][] dirs = new double[TRIBUTE_ANGLES.length][];
        for (int i = 0; i < dirs.length; i++) {
            double rad = Math.toRadians(yaw + TRIBUTE_ANGLES[i]);
            double reach = 1.0 - i * TRIBUTE_ANGLE_STEP;
            dirs[i] = new double[] { -Math.sin(rad) * reach, Math.cos(rad) * reach };
        }
        return dirs;
    }

    /** The point a {@link SnapshotTag#TRIBUTE} shot looks at, for a player at {@code feet} facing {@code yaw}. Pure. */
    static Vec3 tributeAim(Vec3 feet, float yaw) {
        double rad = Math.toRadians(yaw);
        return feet.add(-Math.sin(rad) * TRIBUTE_AIM_FORWARD, TRIBUTE_AIM_HEIGHT, Math.cos(rad) * TRIBUTE_AIM_FORWARD);
    }

    /**
     * Candidate horizontal directions, preferred angle first (train travels +X,
     * so {@code -X} is "behind"). The scorer keeps the first fully-clear one, so
     * order encodes the tag's ideal look while still falling back to any clear angle.
     * Only {@link SnapshotTag#TRIBUTE} goes by {@code yaw}, the way the player faces.
     */
    private static double[][] dirsFor(SnapshotTag tag, float yaw) {
        return switch (tag) {
            case COMBAT -> new double[][] { {0, 1}, {0, -1}, {-0.7, 0.7}, {-0.7, -0.7}, {-1, 0}, {0.7, 0.7}, {0.7, -0.7} };
            case GEAR   -> new double[][] { {1, 0}, {0.7, 0.7}, {0.7, -0.7}, {0, 1}, {0, -1}, {-0.7, 0.7}, {-0.7, -0.7} };
            case LORE   -> new double[][] { {0, 1}, {0, -1}, {-0.7, 0.7}, {-0.7, -0.7}, {-1, 0} };
            case SOCIAL -> new double[][] { {0, 1}, {0, -1}, {0.7, 0.7}, {0.7, -0.7}, {-0.7, 0.7}, {-0.7, -0.7}, {1, 0} };
            // Side-on first, like GEAR: a carriage interior is long and narrow, so a broadside
            // angle sees the most of what the player has changed.
            case BUILDING -> new double[][] { {0, 1}, {0, -1}, {0.7, 0.7}, {0.7, -0.7}, {-0.7, 0.7}, {-0.7, -0.7}, {1, 0} };
            // Across the train first, then the diagonals, and only then along it. The twin corridors
            // run along the train's axis, so a straight -X angle is the one most likely to put the
            // camera in a corridor; SnapshotFraming would reject it, and starting side-on means we
            // usually don't spend a candidate finding that out.
            case THRESHOLD -> new double[][] { {0, 1}, {0, -1}, {-0.7, 0.7}, {-0.7, -0.7}, {0.7, 0.7}, {0.7, -0.7}, {-1, 0} };
            case TRIBUTE -> tributeDirs(yaw);
            case SCENIC -> new double[][] { {-1, 0}, {-0.7, 0.7}, {-0.7, -0.7}, {0, 1}, {0, -1}, {0.7, 0.7}, {0.7, -0.7} };
        };
    }

    /**
     * Clip the segment {@code from → want} against world blocks. Clear → return
     * {@code want}. Blocked → return a point just short of the hit so the camera
     * sits in open air on the subject's side (nothing between it and the subject).
     */
    public static Vec3 clipTowardOpenAir(ClientLevel level, Entity subject, Vec3 from, Vec3 want) {
        double len = want.subtract(from).length();
        if (len < 1.0e-6) return from;
        BlockHitResult hit = level.clip(new ClipContext(
                from, want, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, subject));
        if (hit.getType() == HitResult.Type.MISS) return want;
        double hitDist = hit.getLocation().distanceTo(from);
        // A real hit lies on the from→want segment (hitDist ≤ len). Sable wraps Level.clip to
        // redirect the ray into a ship's sub-level, which returns a hit at far sub-level coords —
        // ignore those and keep the nice-coord candidate, or the camera teleports into the void.
        if (hitDist > len + 0.5) return want;
        Vec3 dir = want.subtract(from).scale(1.0 / len);
        double d = Math.max(0.0, hitDist - CLIP_MARGIN);
        return from.add(dir.scale(d));
    }

    /** Yaw/pitch (MC convention) to look from {@code pos} toward {@code target}. */
    private static float[] lookAt(Vec3 pos, Vec3 target) {
        double dx = target.x - pos.x;
        double dy = target.y - pos.y;
        double dz = target.z - pos.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, horizontal));
        return new float[] { yaw, pitch };
    }
}
