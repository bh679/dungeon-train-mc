package games.brennan.dungeontrain.client.live.cinematic;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import games.brennan.dungeontrain.client.CinematicCameraController;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaterniondc;

import java.util.Locale;

/**
 * Dev probe only: measures what could make an outside shot shake, frame by frame. The tilt Minecraft
 * adds to a picture (walking bob, hurt tilt) is read from the projection it was drawn with, for the
 * outside picture and the player's own; next to it the carriage's own rotation and height, and the
 * outside camera's movement.
 */
final class CinematicShakeMeter {

    /** The spread of one value over the measured frames. */
    private static final class Range {
        private double min = Double.POSITIVE_INFINITY;
        private double max = Double.NEGATIVE_INFINITY;

        void add(double v) {
            min = Math.min(min, v);
            max = Math.max(max, v);
        }

        @Override
        public String toString() {
            return max < min ? "none" : String.format(Locale.ROOT, "%.4f..%.4f", min, max);
        }
    }

    private Range outsidePitch = new Range();
    private Range outsideRoll = new Range();
    private Range ownPitch = new Range();
    private Range carriageAngle = new Range();
    private Range carriageX = new Range();
    private Range carriageY = new Range();
    private Range cameraY = new Range();
    private Range cameraPitch = new Range();
    private int frames;

    /** Once per drawn picture, outside and own alike. */
    void sample(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !CinematicShotDirector.shooting()) return;
        Matrix4f projection = event.getProjectionMatrix();
        double pitch = Math.toDegrees(Math.atan2(-projection.m21(), projection.m11()));
        if (!CinematicStreamPass.isCapturing()) {
            ownPitch.add(pitch);
            return;
        }
        frames++;
        outsidePitch.add(pitch);
        outsideRoll.add(Math.toDegrees(Math.atan2(-projection.m10(), projection.m00())));
        CinematicCameraController.Pose camera = CinematicStreamPass.capturePose();
        if (camera != null) {
            cameraY.add(camera.pos().y);
            cameraPitch.add(camera.pitch());
        }
        ClientSubLevel carriage = CinematicShotFinder.carriageUnder(mc.level, mc.player);
        Pose3dc pose = carriage == null ? null : carriage.renderPose(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        if (pose == null) return;
        Quaterniondc q = pose.orientation();
        double sin = Math.sqrt(q.x() * q.x() + q.y() * q.y() + q.z() * q.z());
        carriageAngle.add(Math.toDegrees(2 * Math.atan2(sin, Math.abs(q.w()))));
        carriageX.add(pose.position().x());
        carriageY.add(pose.position().y());
    }

    /** What was measured since the last call, and start again. */
    String take() {
        String result = frames + " frames, outside tilt " + outsidePitch + " roll " + outsideRoll
            + ", own view tilt " + ownPitch + ", carriage angle " + carriageAngle + " x " + carriageX + " y " + carriageY
            + ", camera y " + cameraY + " pitch " + cameraPitch;
        outsidePitch = new Range();
        outsideRoll = new Range();
        ownPitch = new Range();
        carriageAngle = new Range();
        carriageX = new Range();
        carriageY = new Range();
        cameraY = new Range();
        cameraPitch = new Range();
        frames = 0;
        return result;
    }
}
