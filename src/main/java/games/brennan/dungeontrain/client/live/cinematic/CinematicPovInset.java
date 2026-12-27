package games.brennan.dungeontrain.client.live.cinematic;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import games.brennan.dungeontrain.client.live.LiveAspect;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import games.brennan.dungeontrain.config.LiveFeedClientConfig.CinematicShots;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

import javax.annotation.Nullable;

/**
 * High mode: the player's own view, small, in the top right corner of an outside shot.
 *
 * <p>The outside picture is drawn before the player's own in a frame, so the corner shows the view
 * from the frame before: one frame late, which nobody can see. The copy is taken where the stream
 * would have read the frame anyway ({@code LiveStreamController.grabFrame}), so it holds exactly
 * what viewers are allowed to see of the player's screen, no more: chat and menus kept off the
 * stream are kept out of the corner too. It is drawn into the stream's own small frame, so there is
 * no second video to encode and nothing for the relay to do.</p>
 *
 * <p>Render thread only.</p>
 */
public final class CinematicPovInset {

    /** The corner picture's width as a share of the stream's. */
    private static final int SHARE = 4;
    /** Gap to the frame's edge, as a share of the stream's width. */
    private static final int MARGIN_SHARE = 64;
    /** A copy older than this is not shown: the corner would be a frozen picture. */
    private static final long FRESH_NANOS = 500_000_000L;

    @Nullable private static TextureTarget copy;
    private static long takenNanos;

    private CinematicPovInset() {}

    static boolean wanted() {
        return LiveFeedClientConfig.cinematicShots() == CinematicShots.HIGH;
    }

    /**
     * Keep a small copy of the player's view as it stands in {@code main} right now, cropped to the
     * stream's shape as the stream itself would crop it.
     */
    public static void capture(RenderTarget main, int streamWidth, int streamHeight) {
        if (!wanted() || main == null || streamWidth <= 0 || streamHeight <= 0) return;
        int w = Math.max(16, streamWidth / SHARE);
        int h = Math.max(9, streamHeight / SHARE);
        if (copy == null || copy.width != w || copy.height != h) {
            if (copy != null) copy.destroyBuffers();
            copy = new TextureTarget(w, h, false, Minecraft.ON_OSX);
        }
        int[] crop = LiveAspect.cropRect(main.width, main.height, streamWidth, streamHeight);
        GlStateManager._glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
        GL30C.glBlitFramebuffer(crop[0], crop[1], crop[2], crop[3], 0, 0, w, h,
            GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_LINEAR);
        main.bindWrite(true);
        takenNanos = System.nanoTime();
    }

    /** Draw the copy into the top right of the stream's frame. The caller rebinds what it needs after. */
    public static void drawInto(RenderTarget streamFrame) {
        TextureTarget c = copy;
        if (!wanted() || c == null || System.nanoTime() - takenNanos > FRESH_NANOS) return;
        int margin = Math.max(4, streamFrame.width / MARGIN_SHARE);
        int x1 = streamFrame.width - margin;
        int x0 = x1 - c.width;
        // GL's origin is the bottom left: the top of the picture is the high Y.
        int y1 = streamFrame.height - margin;
        int y0 = y1 - c.height;
        if (x0 < 0 || y0 < 0) return;
        GlStateManager._glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, c.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, streamFrame.frameBufferId);
        GL30C.glBlitFramebuffer(0, 0, c.width, c.height, x0, y0, x1, y1,
            GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_NEAREST);
    }

    /** Stream over: give the texture back. */
    public static void close() {
        if (copy != null) copy.destroyBuffers();
        copy = null;
    }
}
