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
 * The lens as a visitor arrives, in two stages:
 *
 * <ol>
 *   <li><b>Out from the screen</b> ({@link #OUT_MS}): the lens starts on the picture's axis, at the
 *   height of its centre and level, as close as it takes for the picture to fill the view. It holds
 *   still there while the menu dissolves into the TV ({@link #HOLD_MS}), the same rectangle at the same
 *   size, then backs straight out along the axis to where the player stands.</li>
 *   <li><b>Down to the player</b> ({@link #DOWN_MS}): from there it slides down to their eyes and turns
 *   to their own look, which {@link #aimAtPicture} has pointed at the picture's centre.</li>
 * </ol>
 *
 * <p>The second stage follows the player live, so a mouse moved once control is back carries the lens
 * with it. {@code CameraCinematicMixin} applies {@link #pose}; the maths is pure ({@link #axisPoint},
 * {@link #stageAt}, {@link #blend}).</p>
 */
public final class TributeArrivalCamera {

    /** Held still on the picture while the menu dissolves into it, so the two match pixel for pixel. */
    public static final long HOLD_MS = TributeArrivalScreen.FADE_IN_MS;
    /** Stage one: out from the screen to the player's distance. */
    public static final long OUT_MS = 1000L;
    /** Stage two: down to the player's eyes and look. */
    public static final long DOWN_MS = 800L;
    /** Nearer than this to the picture's plane, the lens is not moved: there is no axis to stand on. */
    static final double MIN_DISTANCE = 0.5;

    private static boolean active;
    private static long startMs;
    private static TributeRoomCamera.Centre centre = new TributeRoomCamera.Centre(0, 0, 0);
    private static Direction facing = Direction.NORTH;
    private static double fromDistance;
    private static double toDistance;

    private TributeArrivalCamera() {}

    /** Which stage the arrival is in {@code sinceFadeMs} after the fade began (the hold counting as the start of stage one), and how far through it, eased (0..1). */
    record Stage(int index, double progress) {
        static final int OUT = 0, DOWN = 1, DONE = 2;
    }

    static Stage stageAt(long sinceFadeMs) {
        long elapsedMs = sinceFadeMs - HOLD_MS;
        if (elapsedMs < OUT_MS) return new Stage(Stage.OUT, smooth(Math.max(0L, elapsedMs) / (double) OUT_MS));
        if (elapsedMs < OUT_MS + DOWN_MS) return new Stage(Stage.DOWN, smooth((elapsedMs - OUT_MS) / (double) DOWN_MS));
        return new Stage(Stage.DONE, 1.0);
    }

    private static double smooth(double t) {
        double c = Mth.clamp(t, 0.0, 1.0);
        return c * c * (3.0 - 2.0 * c);
    }

    /**
     * The lens on the picture's axis, {@code distance} out from its centre {@code c} along {@code facing},
     * at the centre's height, looking back along the axis, level.
     */
    static CinematicCameraController.Pose axisPoint(TributeRoomCamera.Centre c, Direction facing, double distance) {
        Vec3 pos = new Vec3(c.x() + facing.getStepX() * distance, c.y(), c.z() + facing.getStepZ() * distance);
        return new CinematicCameraController.Pose(pos, Mth.wrapDegrees(facing.getOpposite().toYRot()), 0f);
    }

    /** How far the eye at {@code eye} stands out from the picture's plane, along its {@code facing}. */
    static double distanceOut(TributeRoomCamera.Centre c, Direction facing, Vec3 eye) {
        return (eye.x - c.x()) * facing.getStepX() + (eye.z - c.z()) * facing.getStepZ();
    }

    /**
     * Where stage one starts: as close as a {@code fov} view needs to be for the picture, {@code pictureH}
     * tall, to fill it, but never further out than the player ({@code playerDistance}). A narrow FOV that
     * would start behind them starts at their distance, the zoom ({@link TributeArrivalFov}) making up
     * the rest.
     */
    static double startDistance(double pictureH, double fov, double playerDistance) {
        return Math.min(TributeArrivalFov.fillDistance(pictureH, fov), playerDistance);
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

    /** The lens {@code sinceFadeMs} after the fade began: held, out along the axis, then down to the player. Null once done. */
    @Nullable
    static CinematicCameraController.Pose at(long sinceFadeMs, TributeRoomCamera.Centre c, Direction facing,
                                             double from, double to, Vec3 eye, float yaw, float pitch) {
        Stage stage = stageAt(sinceFadeMs);
        return switch (stage.index()) {
            case Stage.OUT -> axisPoint(c, facing, Mth.lerp(stage.progress(), from, to));
            case Stage.DOWN -> blend(axisPoint(c, facing, to), eye, yaw, pitch, stage.progress());
            default -> null;
        };
    }

    /**
     * The fade starts: turn the player to look at the picture's centre {@code c} from their own eyes, and
     * put the lens on its axis where the picture ({@code pictureH} tall) fills a {@code fov} view.
     * Returns the distance the lens starts at, for the zoom's start, or NaN when the player stands too
     * near the picture's plane to have an axis (the lens then stays at the eyes).
     */
    static double begin(TributeRoomCamera.Centre c, Direction facing, double pictureH, double fov, long nowMs) {
        LocalPlayer player = Minecraft.getInstance().player;
        active = false;
        if (player == null) return Double.NaN;
        aimAtPicture(player, c);
        double distance = distanceOut(c, facing, player.getEyePosition());
        if (!(distance >= MIN_DISTANCE)) return Double.NaN;
        centre = c;
        TributeArrivalCamera.facing = facing;
        toDistance = distance;
        fromDistance = startDistance(pictureH, fov, distance);
        startMs = nowMs;
        active = true;
        return fromDistance;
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

    /** The lens for this frame while the arrival runs, or null once it is over (or for a nested TV render). */
    @Nullable
    public static CinematicCameraController.Pose pose(float partialTick) {
        if (!active || VistaRenderPass.isNestedRender()) return null;
        LocalPlayer player = Minecraft.getInstance().player;
        CinematicCameraController.Pose pose = player == null ? null
            : at(System.currentTimeMillis() - startMs, centre, facing, fromDistance, toDistance,
                player.getEyePosition(partialTick), player.getViewYRot(partialTick), player.getViewXRot(partialTick));
        if (pose == null) active = false;
        return pose;
    }
}
