package games.brennan.dungeontrain.client.constellation;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * The tear along hidden blocks: the sky tear's thin white line and its sparks ({@link ConstellationCrack})
 * wherever a block hidden in front of a star meets a block that still shows.
 *
 * <p>Found on screen, so every edge of the cut is torn whatever stands in front of it: a mask is drawn
 * into a texture of its own (red where a hidden block was cut away, green where a block shows, black
 * for sky and night) against the frame's own depth, then the {@code block_tear} shader lights every
 * green pixel within a line width of red, and sparks a little further out. Nothing lands on the night
 * or on open sky.</p>
 *
 * <p>Render thread only; the sizes and the spark curve are pure and unit-tested.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ConstellationTearMask {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation SHADER_ID =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "block_tear");

    /** How far out sparks reach, in line widths (the shader's {@code BAND}). */
    static final float BAND = 3.5f;
    /** Where sparks are thickest, in line widths from the cut (the shader's {@code MIDDLE}). */
    static final float MIDDLE = 1.5f;
    /** How fast they thin out, in line widths (the shader's {@code FOCUS}). */
    static final float FOCUS = 1.2f;
    /** The share still lit at the band's outside (the shader's {@code SPARSEST}). */
    static final float SPARSEST = 0.04f;

    private static ShaderInstance shader;
    private static int framebuffer, colour, width, height;
    /** Under a shader pack: the scene depth kept at the weather stage ({@link #captureDepth}). */
    private static int depthCopy, depthWidth, depthHeight;

    private ConstellationTearMask() {}

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), SHADER_ID, DefaultVertexFormat.POSITION),
                loaded -> shader = loaded);
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] block_tear shader failed to load; hidden blocks get no torn edge", e);
        }
    }

    /**
     * How wide the line is on screen, in pixels: {@code angle} radians seen through {@code projection}
     * (its {@code m11}, one over the tangent of half the vertical FOV) on a frame {@code heightPx} tall.
     */
    static float linePixels(float angle, float m11, int heightPx) {
        return Math.max(1f, angle * m11 * heightPx / 2f);
    }

    /** The share of spark cells lit {@code out} line widths from the cut: thickest just past the line. */
    static float sparkKeep(float out) {
        if (out > BAND) return 0f;
        float f = (out - MIDDLE) / FOCUS;
        return Math.max(SPARSEST, (float) Math.exp(-f * f));
    }

    /**
     * The stencil bit that marks a pixel as sky though something with depth is drawn there: a cloud
     * ({@link ConstellationClouds#BIT}). A cut next to one is against the sky, so it gets no tear. Only
     * the cloud bit: the skybox ids in the low bits are not cleared every frame, so they can't say.
     */
    static final int SKY_BITS = ConstellationClouds.BIT;

    /**
     * Start the mask, before the patch draws (the cloud pass clears {@link ConstellationClouds#BIT}
     * near the stars): its own framebuffer, sharing the frame's depth and stencil, cleared to black,
     * with every solid block pixel green: depth nearer than the far plane and not a cloud
     * ({@link #SKY_BITS}, when the clouds were marked this frame). Back
     * on the frame when it returns. Later {@link #resumeMask} adds the cut. False, with nothing
     * changed, when there is no shader or the mask can't be made.
     *
     * <p>{@code late}: under a shader pack, after Iris' final pass, the mask tests against the depth
     * {@link #captureDepth} kept at the weather stage instead of the frame's own (Iris doesn't hand the
     * scene depth back), with no stencil.</p>
     */
    static boolean beginMask(boolean late) {
        if (shader == null) return false;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (main.width <= 0 || main.height <= 0) return false;
        if (late && (depthCopy == 0 || depthWidth != main.width || depthHeight != main.height)) return false;
        if (!ensure(main, late)) return false;
        bindFramebuffer(framebuffer);
        RenderSystem.viewport(0, 0, width, height);
        RenderSystem.colorMask(true, true, true, true);
        GL11.glClearColor(0f, 0f, 0f, 0f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        RenderSystem.disableBlend();
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        // every block pixel: the depth there is nearer than the far plane
        GL11.glDepthRange(1.0, 1.0);
        RenderSystem.depthFunc(GL11.GL_GREATER);
        if (!late && main.isStencilEnabled() && ConstellationClouds.markedThisFrame()) {
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            RenderSystem.stencilMask(0x00);
            RenderSystem.stencilFunc(GL11.GL_EQUAL, 0, SKY_BITS);
            RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        }
        RenderSystem.setShaderColor(0f, 1f, 0f, 1f);
        fullScreen(GameRenderer::getPositionShader);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        RenderSystem.stencilMask(0xFF);
        RenderSystem.stencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
        GL11.glDepthRange(0.0, 1.0);
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        main.bindWrite(true);
        return true;
    }

    /**
     * Back into the mask begun this frame, for the hidden blocks' cubes in {@link #cutColour()}; then
     * {@link #endMask}. Depth test on, nothing written but colour.
     */
    static void resumeMask() {
        bindFramebuffer(framebuffer);
        RenderSystem.viewport(0, 0, width, height);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        GL11.glDepthRange(0.0, 1.0);
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
    }

    /** The colour the hidden blocks' cubes are drawn in, as shader colour: red. */
    static void cutColour() {
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1f, 0f, 0f, 1f);
    }

    /** Back to the frame. */
    static void endMask() {
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        RenderSystem.bindTexture(colour);
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
    }

    /**
     * The line and sparks over the frame from the mask, white at {@code alpha}, the line
     * {@code lineAngle} radians wide seen through {@code projection}.
     */
    static void drawEdges(Matrix4f projection, float alpha, float lineAngle, double time) {
        if (shader == null || framebuffer == 0 || alpha <= 0f) return;
        float line = linePixels(lineAngle, projection.m11(), height);
        float spark = Math.max(1f, line * ConstellationCrack.SPARK / ConstellationCrack.LINE);
        shader.getUniform("ScreenSize").set((float) width, (float) height);
        shader.getUniform("LinePx").set(line);
        shader.getUniform("SparkPx").set(spark);
        shader.getUniform("Time").set((float) time);
        shader.getUniform("Alpha").set(alpha);
        RenderSystem.setShaderTexture(0, colour);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        fullScreen(() -> shader);
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
    }

    /**
     * Under a shader pack, at the weather stage with the pack's level framebuffer bound: copy its depth
     * into a texture of this class's own, for {@link #beginMask beginMask(true)} after Iris' final pass
     * (as {@code PostFogPass} does). False, with nothing kept, when there is no tear shader or no frame.
     */
    static boolean captureDepth() {
        if (shader == null) return false;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (main.width <= 0 || main.height <= 0) return false;
        if (depthCopy == 0) depthCopy = GL11.glGenTextures();
        RenderSystem.activeTexture(GL13_TEXTURE0);
        RenderSystem.bindTexture(depthCopy);
        if (main.width != depthWidth || main.height != depthHeight) {
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL30.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL30.GL_CLAMP_TO_EDGE);
            // a 32-bit float depth destination is legal from a combined depth-stencil source
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH_COMPONENT32F, main.width, main.height, 0,
                GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, (ByteBuffer) null);
            depthWidth = main.width;
            depthHeight = main.height;
        }
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, main.width, main.height);
        return true;
    }

    /** Let the mask go: the patch has closed, or the world is left. */
    static void release() {
        if (framebuffer != 0) GL30.glDeleteFramebuffers(framebuffer);
        if (colour != 0) GL11.glDeleteTextures(colour);
        if (depthCopy != 0) GL11.glDeleteTextures(depthCopy);
        framebuffer = colour = width = height = 0;
        depthCopy = depthWidth = depthHeight = 0;
    }

    private static final int GL13_TEXTURE0 = 0x84C0;

    /**
     * The framebuffer, made or remade for {@code main}'s size, its depth re-attached: the frame's own,
     * or when {@code late} the copy {@link #captureDepth} kept.
     */
    private static boolean ensure(RenderTarget main, boolean late) {
        if (framebuffer == 0) framebuffer = GL30.glGenFramebuffers();
        if (colour == 0) colour = GL11.glGenTextures();
        bindFramebuffer(framebuffer);
        if (main.width != width || main.height != height) {
            RenderSystem.bindTexture(colour);
            // mip levels average the cut, for the shader's quick out; two half-float channels (cut, block)
            // so one cut pixel in a big texel still counts
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST_MIPMAP_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL30.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL30.GL_CLAMP_TO_EDGE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RG16F, main.width, main.height, 0,
                GL30.GL_RG, GL11.GL_FLOAT, (ByteBuffer) null);
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colour, 0);
            width = main.width;
            height = main.height;
        }
        // the depth, re-attached every time: the main target remakes its own on resize, and one mask
        // framebuffer serves both kinds of frame. Clear both slots first so the two never mix.
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL11.GL_TEXTURE_2D, 0, 0);
        if (late) {
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depthCopy, 0);
        } else {
            int attach = main.isStencilEnabled() ? GL30.GL_DEPTH_STENCIL_ATTACHMENT : GL30.GL_DEPTH_ATTACHMENT;
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, attach, GL11.GL_TEXTURE_2D, main.getDepthTextureId(), 0);
        }
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            LOGGER.warn("[DungeonTrain] hidden-block tear mask incomplete ({}); no torn edge", Integer.toHexString(status));
            main.bindWrite(true);
            release();
            shader = null; // don't try again every frame
            return false;
        }
        return true;
    }

    private static void bindFramebuffer(int fbo) {
        com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
    }

    /** A quad over the whole frame in clip space, with {@code program}. */
    private static void fullScreen(java.util.function.Supplier<ShaderInstance> program) {
        Matrix4f keepProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        org.joml.Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.identity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f(), com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.disableCull();
        RenderSystem.setShader(program);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        bb.addVertex(-1f, -1f, 0f);
        bb.addVertex(1f, -1f, 0f);
        bb.addVertex(1f, 1f, 0f);
        bb.addVertex(-1f, 1f, 0f);
        BufferUploader.drawWithShader(bb.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.setProjectionMatrix(keepProjection, com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
        modelView.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }
}
