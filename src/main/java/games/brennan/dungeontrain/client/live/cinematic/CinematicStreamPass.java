package games.brennan.dungeontrain.client.live.cinematic;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.client.snapshot.RideSnapshotCapture;
import games.brennan.dungeontrain.compat.ExposureCaptureState;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.slf4j.Logger;

import javax.annotation.Nullable;

/**
 * Draws the world once more from an outside camera and hands that picture to the stream, without
 * changing what the player sees.
 *
 * <p>The same trick as {@link RideSnapshotCapture}, run steadily: at the HEAD of
 * {@code GameRenderer.renderLevel} the outside pose is drawn into the main target and read by the
 * {@link Sink}; the original pass then draws the player's real view over it, so only the real view
 * reaches the screen. A separate off-screen target is not an option: Veil and Sodium keep their own
 * hold on the main framebuffer and leave a swapped one black (see {@link RideSnapshotCapture}).</p>
 *
 * <p>Render thread only. Armed by {@link CinematicShotDirector} for the length of one shot; a photo
 * wanting the same frame goes first.</p>
 */
public final class CinematicStreamPass {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Where an outside frame goes: the live stream's grabber, or the dev trial's own. */
    public interface Sink {
        /** A stream frame is wanted now (the stream's own frame pacing). */
        boolean due();

        /** Read the outside picture, just drawn into {@code main}. */
        void grab(RenderTarget main);
    }

    /** The camera for this frame, worked out at render time; null when there is no clear view right now. */
    public interface Shot {
        @Nullable
        CinematicCameraController.Pose pose(float partialTick);
    }

    @Nullable private static Sink sink;
    @Nullable private static Shot shot;
    private static boolean capturing;
    @Nullable private static CinematicCameraController.Pose capturePose;
    /** Outside frames drawn, and frames wanted but not drawn (no pose), since {@link #arm}. */
    private static int drawn;
    private static int missed;
    private static long lastDrawNanos;

    private CinematicStreamPass() {}

    public static void arm(Sink newSink, Shot newShot) {
        sink = newSink;
        shot = newShot;
        drawn = 0;
        missed = 0;
        lastDrawNanos = 0L;
    }

    public static void disarm() {
        sink = null;
        shot = null;
    }

    /** A shot owns the stream's picture: the stream's ordinary frame read stands aside. */
    public static boolean armed() {
        return sink != null;
    }

    /** The outside pass is being drawn right now (camera, field of view and the like follow it). */
    public static boolean isCapturing() {
        return capturing;
    }

    @Nullable
    public static CinematicCameraController.Pose capturePose() {
        return capturePose;
    }

    public static int drawn() {
        return drawn;
    }

    /** Frames in a row that were due but had no clear camera; the director cuts when this grows. */
    public static int missed() {
        return missed;
    }

    /** Render-thread time the last outside pass took, world draw and read together. */
    public static long lastDrawNanos() {
        return lastDrawNanos;
    }

    /** {@code renderLevel} HEAD, after the photo pass has had its turn. */
    public static void run(GameRenderer gr, DeltaTracker deltaTracker) {
        Sink s = sink;
        Shot sh = shot;
        if (s == null || sh == null || capturing) return;
        // A photo is being taken or is about to be: it has the frame, and a third draw is too many.
        if (RideSnapshotCapture.isCapturing() || RideSnapshotCapture.hasPending()) return;
        if (ExposureCaptureState.captureInFlight()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !s.due()) return;

        CinematicCameraController.Pose pose = sh.pose(deltaTracker.getGameTimeDeltaPartialTick(false));
        if (pose == null) {
            missed++;
            return;
        }
        long start = System.nanoTime();
        CameraType savedCameraType = mc.options.getCameraType();
        capturePose = pose;
        capturing = true;
        // Third person: the player's body is drawn and the hand is not.
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        gr.setRenderBlockOutline(false);
        try {
            mc.getMainRenderTarget().bindWrite(true);
            gr.renderLevel(deltaTracker);
            s.grab(mc.getMainRenderTarget());
            drawn++;
            missed = 0;
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] cinematic stream pass failed", e);
            missed++;
        } finally {
            capturing = false;
            capturePose = null;
            mc.options.setCameraType(savedCameraType);
            gr.setRenderBlockOutline(true);
            // The original pass draws the player's own view over this one.
            mc.getMainRenderTarget().bindWrite(true);
            lastDrawNanos = System.nanoTime() - start;
        }
    }
}
