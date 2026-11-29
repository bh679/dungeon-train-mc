package games.brennan.dungeontrain.client.constellation;

import com.mojang.blaze3d.systems.RenderSystem;
import games.brennan.dungeontrain.client.ShaderCompat;
import games.brennan.dungeontrain.client.skybox.SkyboxStencil;
import org.lwjgl.opengl.GL11;

/**
 * Which pixels are cloud, for the constellation patch: clouds float over the night like over any sky,
 * but close to a star (the padding blocks are cleared from) the constellation goes over them, so they
 * never cover a star.
 *
 * <p>Clouds write depth, so depth alone cannot tell them from blocks. While the patch is open, the cloud
 * pass ({@code LevelRendererConstellationCloudMixin}) stamps {@link #BIT} wherever a cloud fragment is
 * drawn. The bit is DT's to use: skybox variant ids sit in the low four bits and the hole reopen uses
 * {@code 0x80}. Off under a shader pack, where the pack owns the frame.</p>
 */
public final class ConstellationClouds {

    public static final int BIT = 0x40;

    /** How clouds over the patch look. Close to a star they give way whichever it is. Set by the dev command. */
    public enum Look {
        /** Ordinary clouds, floating over the night. */
        DAY,
        /** Darkened toward the night ({@link #NIGHT_TINT}), the constellation faint through them. */
        NIGHT,
        /** None over the patch: the night goes over them, as over the sky. */
        OFF,
        /** Gone at a star, coming back gradually further from it, over {@link #FADE_REACH}. */
        FADE,
        /** {@link #NIGHT} and {@link #FADE} together: darkened, and fading out toward the stars. The default. */
        NIGHT_FADE;

        boolean tinted() {
            return this == NIGHT || this == NIGHT_FADE;
        }

        boolean fades() {
            return this == FADE || this == NIGHT_FADE;
        }
    }

    /** With {@link Look#FADE}: how far past a star's clear disc the clouds take to come fully back, in patch radii. */
    static final float FADE_REACH = 0.25f;

    /** How far {@link Look#NIGHT} clouds are tinted toward the night. */
    static final float NIGHT_TINT = 0.75f;

    private static volatile Look look = Look.NIGHT_FADE;

    public static Look look() {
        return look;
    }

    public static void setLook(Look l) {
        look = l == null ? Look.NIGHT_FADE : l;
    }

    private static boolean marked;

    private ConstellationClouds() {}

    /** Before the clouds: start stamping, if the patch is open. Returns whether it did. */
    public static boolean beginMark() {
        marked = false;
        if (!ConstellationClient.patchOpen() || ShaderCompat.active() || !SkyboxStencil.isAvailable()) return false;
        SkyboxStencil.beginMarkPass(BIT);
        marked = true;
        return true;
    }

    /** After the clouds: stop stamping, and leave the stencil as the next pass expects it. */
    public static void endMark() {
        RenderSystem.stencilMask(0xFF);
        RenderSystem.stencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
        RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
    }

    /** Were clouds stamped this frame? If not, the patch has no cloud pass to draw. */
    static boolean markedThisFrame() {
        return marked;
    }

    /** The patch has drawn: the next frame stamps afresh. */
    static void frameDone() {
        marked = false;
    }
}
