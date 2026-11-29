package games.brennan.dungeontrain.client.tributeroom;

import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.compat.vista.VistaRenderPass;
import games.brennan.dungeontrain.portal.tribute.TributeRoomCamera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The lens as a visitor arrives. The menu dissolves into the TV from straight in front of the picture,
 * at the height of its centre: square on, so the picture on the TV is the same rectangle as the one
 * on the window, not a trapezoid seen from below. Over the arrival zoom ({@link TributeArrivalFov})
 * the lens slides down to the player's eyes and turns to their own look, which is aimed at the
 * picture's centre ({@link #aimAtPicture}), so the view settles where it started: on the TV.
 *
 * <p>The ease follows the player live, so a mouse moved once control is back carries the lens with it.
 * {@code CameraCinematicMixin} applies {@link #pose}; the maths is pure ({@link #lensStart},
 * {@link #blend}).</p>
 */
public final class TributeArrivalCamera {

    /** Nearer than this to the picture's plane, the lens is not moved: there is no axis to stand on. */
    static final double MIN_DISTANCE = 0.5;

    private static boolean active;
    private static Vec3 startPos = Vec3.ZERO;
    private static float startYaw;

    private TributeArrivalCamera() {}

    /**
     * Where the lens starts: on the picture's axis, {@code distance} out from its centre {@code c} along
     * {@code facing}, at the centre's height. Its yaw looks back along the axis, its pitch is level.
     */
    static CinematicCameraController.Pose lensStart(TributeRoomCamera.Centre c, Direction facing, double distance) {
        Vec3 pos = new Vec3(c.x() + facing.getStepX() * distance, c.y(), c.z() + facing.getStepZ() * distance);
        return new CinematicCameraController.Pose(pos, Mth.wrapDegrees(facing.getOpposite().toYRot()), 0f);
    }

    /** How far the eye at {@code eye} stands out from the picture's plane, along its {@code facing}. */
    static double distanceOut(TributeRoomCamera.Centre c, Direction facing, Vec3 eye) {
        return (eye.x - c.x()) * facing.getStepX() + (eye.z - c.z()) * facing.getStepZ();
    }

    /** The lens {@code progress} of the way from {@code start} to the player's own eye and look. */
    static CinematicCameraController.Pose blend(CinematicCameraController.Pose start, Vec3 eye, float yaw, float pitch,
                                                double progress) {
        double p = Mth.clamp(progress, 0.0, 1.0);
        Vec3 pos = start.pos().lerp(eye, p);
        float y = start.yaw() + Mth.wrapDegrees(yaw - start.yaw()) * (float) p;
        float x = Mth.lerp((float) p, start.pitch(), pitch);
        return new CinematicCameraController.Pose(pos, y, x);
    }

    /**
     * The fade starts: turn the player to look at the picture's centre from their own eyes, and put the
     * lens square on to it. Returns the distance out the lens stands, for the zoom's start, or NaN when
     * the player stands too near the picture's plane to have an axis (the lens then stays at the eyes).
     */
    static double begin(TributeRoomCamera.Centre c, Direction facing) {
        LocalPlayer player = Minecraft.getInstance().player;
        active = false;
        if (player == null) return Double.NaN;
        aimAtPicture(player, c);
        double distance = distanceOut(c, facing, player.getEyePosition());
        if (!(distance >= MIN_DISTANCE)) return Double.NaN;
        CinematicCameraController.Pose start = lensStart(c, facing, distance);
        startPos = start.pos();
        startYaw = start.yaw();
        active = true;
        return distance;
    }

    /** The player's own look, straight at the picture's centre from where their eyes are. */
    static void aimAtPicture(LocalPlayer player, TributeRoomCamera.Centre c) {
        Vec3 eye = player.getEyePosition();
        float[] look = TributeRoomCamera.aim(c, eye.x, eye.y, eye.z);
        player.setYRot(look[0]);
        player.setXRot(look[1]);
        player.yRotO = look[0];
        player.xRotO = look[1];
        player.setYHeadRot(look[0]);
        player.yHeadRotO = look[0];
    }

    public static void reset() {
        active = false;
    }

    /** The lens for this frame while the arrival eases, or null once it is over (or for a nested TV render). */
    @Nullable
    public static CinematicCameraController.Pose pose(float partialTick) {
        if (!active || VistaRenderPass.isNestedRender()) return null;
        LocalPlayer player = Minecraft.getInstance().player;
        double progress = TributeArrivalFov.progress(System.currentTimeMillis());
        if (player == null || progress >= 1.0) {
            active = false;
            return null;
        }
        CinematicCameraController.Pose start = new CinematicCameraController.Pose(startPos, startYaw, 0f);
        return blend(start, player.getEyePosition(partialTick), player.getViewYRot(partialTick),
            player.getViewXRot(partialTick), progress);
    }
}
