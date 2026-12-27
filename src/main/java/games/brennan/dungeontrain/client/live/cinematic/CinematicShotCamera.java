package games.brennan.dungeontrain.client.live.cinematic;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.client.snapshot.CarriageOcclusion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import javax.annotation.Nullable;
import java.util.List;

/**
 * One outside shot's camera: fixed to the carriage, so it glides with the train, and turned to keep
 * the player in frame.
 *
 * <p>Everything is worked out per stream frame at render time, through the carriage's
 * frame-interpolated pose, the one Sable draws its blocks with: a tick-time position would lag the
 * carriage it stands beside and shake. The aim follows the player with a little lag, in the
 * carriage's frame, so a jump or a step does not jerk the picture. The lens drifts slowly along
 * the train for the length of the shot.</p>
 *
 * <p>Every few frames it checks that no carriage block stands between lens and player
 * ({@link CarriageOcclusion}); two failed checks in a row and it stops giving poses, which ends
 * the shot.</p>
 */
final class CinematicShotCamera implements CinematicStreamPass.Shot {

    /** Blocks a second the lens slides along the train. */
    private static final double DRIFT_PER_SECOND = 0.25;
    /** How quickly the aim catches up with the player (per second; higher is tighter). */
    private static final double AIM_FOLLOW = 5.0;
    private static final int OCCLUSION_EVERY = 5;
    private static final double OCCLUSION_RADIUS = 14.0;
    private static final int BLOCKED_LIMIT = 2;

    private final ClientSubLevel carriage;
    private final Vector3d cameraLocal;
    private final long startNanos = System.nanoTime();
    @Nullable private Vector3d aimLocal;
    private long lastNanos = startNanos;
    private int frame;
    private int blockedStreak;

    CinematicShotCamera(CinematicShotFinder.Plan plan) {
        this.carriage = plan.carriage();
        this.cameraLocal = new Vector3d(plan.cameraLocal());
    }

    /** The lens in the carriage's frame right now, drift included. */
    Vector3d cameraLocalNow() {
        double seconds = (System.nanoTime() - startNanos) / 1e9;
        return new Vector3d(cameraLocal.x + seconds * DRIFT_PER_SECOND, cameraLocal.y, cameraLocal.z);
    }

    @Override
    @Nullable
    public CinematicCameraController.Pose pose(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || carriage.isRemoved()) return null;
        Pose3dc pose = carriage.renderPose(partialTick);
        if (pose == null) return null;

        Vec3 feet = player.getPosition(partialTick);
        Vec3 head = new Vec3(feet.x, feet.y + player.getEyeHeight() * 0.85, feet.z);
        Vector3d headLocal = pose.transformPositionInverse(new Vector3d(head.x, head.y, head.z));
        long now = System.nanoTime();
        if (aimLocal == null) {
            aimLocal = headLocal;
        } else {
            double dt = Math.min(0.25, (now - lastNanos) / 1e9);
            aimLocal.lerp(headLocal, 1.0 - Math.exp(-dt * AIM_FOLLOW));
        }
        lastNanos = now;

        Vector3d cam = pose.transformPosition(cameraLocalNow(), new Vector3d());
        Vector3d aim = pose.transformPosition(aimLocal, new Vector3d());
        Vec3 camWorld = new Vec3(cam.x, cam.y, cam.z);

        if (frame++ % OCCLUSION_EVERY == 0) {
            Vec3 chest = new Vec3(feet.x, feet.y + player.getBbHeight() * 0.6, feet.z);
            List<CarriageOcclusion.Carriage> near =
                CarriageOcclusion.gatherNearby(level, feet, OCCLUSION_RADIUS, partialTick);
            blockedStreak = CarriageOcclusion.blocked(near, camWorld, chest, head) ? blockedStreak + 1 : 0;
        }
        if (blockedStreak >= BLOCKED_LIMIT) return null;

        double dx = aim.x - cam.x, dy = aim.y - cam.y, dz = aim.z - cam.z;
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * Mth.RAD_TO_DEG);
        return new CinematicCameraController.Pose(camWorld, yaw, pitch);
    }
}
