package games.brennan.dungeontrain.client.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.ShaderCompat;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Fades a shader pack from one of its worlds to another.
 *
 * <p>A pipeline swap is binary: Iris renders the frame with one program set. So while a band or a
 * dimensional carriage is mid-ramp, the level is rendered <b>twice</b> — once reporting the world
 * being left, once the world being entered — and the first image is blended over the second at the
 * ramp's weight. Both pipelines keep rendering every frame through the fade, so their temporal
 * state (TAA, exposure) stays warm; outside the fade window there is one render as normal.</p>
 *
 * <p>The blend happens immediately after the second render returns, still inside
 * {@code GameRenderer.renderLevel}: Iris' final pass has run, the main framebuffer is bound, and its
 * shader overrides and write-lock are off, so the vanilla {@code position_tex} shader draws the
 * saved image straight over the frame.</p>
 *
 * <p>The vanilla path never enters here — with no pack, Dungeon Train's own sky overlays and
 * lightmap fades already cross-fade the bands.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ShaderWorldCrossfade {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** {@link #warmedGeneration} before anything has been warmed this session. */
    static final long NONE = Long.MIN_VALUE;

    /**
     * The Iris pipeline generation ({@link ShaderWorld#pipelineGeneration()}) whose Nether and End
     * pipelines have been built and have each rendered once, or {@link #NONE}.
     *
     * <p>Building a pipeline is only half its first-use cost: Iris' {@code beginLevelRendering} also
     * calls {@code LevelRenderer.allChanged()} (a full chunk rebuild) the first frame each pipeline
     * renders. Both used to land on the first fade frame of a band whenever Iris had thrown its cache
     * away since login, which it does on every pack change, pack option change and level change: the most
     * common freeze in the Nov 2026 Lag reports (14 players, median 3.7 s, worst 21.7 s).</p>
     */
    private static long warmedGeneration = NONE;

    private static int colorTexture = 0;
    private static int colorWidth = 0;
    private static int colorHeight = 0;

    private ShaderWorldCrossfade() {}

    /**
     * Wraps the one {@code LevelRenderer.renderLevel} call in {@code GameRenderer.renderLevel}.
     * Called by {@code GameRendererCrossfadeMixin}.
     */
    public static void render(LevelRenderer levelRenderer, DeltaTracker deltaTracker, boolean renderBlockOutline,
                              Camera camera, GameRenderer gameRenderer, LightTexture lightTexture,
                              Matrix4f frustumMatrix, Matrix4f projectionMatrix, Operation<Void> original) {
        if (!ShaderCompat.active()) {
            ShaderWorld.setReporting(null);
            ShaderWorld.recordFrame(new ShaderWorld.Blend(ShaderWorld.World.OVERWORLD, ShaderWorld.World.OVERWORLD, 0.0f), 1);
            original.call(levelRenderer, deltaTracker, renderBlockOutline, camera, gameRenderer, lightTexture, frustumMatrix, projectionMatrix);
            return;
        }

        ShaderWorld.Blend blend = ShaderWorld.decide(camera.getPosition().x);
        boolean fade = blend.fading() && ClientDisplayConfig.isShaderCrossfadeEnabled();
        Minecraft mc = Minecraft.getInstance();
        boolean realOverworld = mc.level != null && mc.level.dimension().equals(Level.OVERWORLD);
        long generation = ShaderWorld.pipelineGeneration();
        if (!realOverworld) {
            // No band fades outside the real Overworld (decide() answers NONE there), so a warm here
            // would be wasted; forget it so the return to the Overworld warms again.
            warmedGeneration = NONE;
        } else if (needsWarm(warmedGeneration, generation)) {
            warmedGeneration = warmPipelines(generation, warmWorlds(fade ? blend.from() : blend.settled()),
                levelRenderer, deltaTracker, renderBlockOutline, camera, gameRenderer, lightTexture,
                frustumMatrix, projectionMatrix, original);
        }

        if (!fade) {
            ShaderWorld.setReporting(blend.settled());
            ShaderWorld.recordFrame(blend, 1);
            original.call(levelRenderer, deltaTracker, renderBlockOutline, camera, gameRenderer, lightTexture, frustumMatrix, projectionMatrix);
            return;
        }

        // Render the world being left, keep the image.
        ShaderWorld.setReporting(blend.from());
        original.call(levelRenderer, deltaTracker, renderBlockOutline, camera, gameRenderer, lightTexture, frustumMatrix, projectionMatrix);
        int width = mc.getMainRenderTarget().width;
        int height = mc.getMainRenderTarget().height;
        boolean saved = width > 0 && height > 0;
        if (saved) copyMainColor(width, height);

        // Render the world being entered, then lay the saved image over it at (1 - w).
        ShaderWorld.setReporting(blend.to());
        original.call(levelRenderer, deltaTracker, renderBlockOutline, camera, gameRenderer, lightTexture, frustumMatrix, projectionMatrix);
        if (saved) blitSaved(1.0f - blend.w());
        ShaderWorld.recordFrame(blend, 2);
    }

    /**
     * Whether the Nether and End pipelines must be (re)built before this frame renders: Iris has
     * destroyed its cache since they were last warmed, or they never were. Without a readable
     * generation ({@code -1}) this still warms once per login, as the login-only pre-warm did.
     * Pure; unit-tested.
     */
    static boolean needsWarm(long warmed, long current) {
        return warmed != current;
    }

    /**
     * The worlds to render once while warming: every world except {@code firstRendered}, the one the
     * caller draws first this frame, which takes its own first-render cost there. Inside a Nether or
     * End band that leaves the Overworld in the list: Iris runs each pipeline's first-render setup
     * ({@code LevelRenderer.allChanged()}, a full chunk rebuild) on that pipeline's first frame, not when
     * it is built, so a pipeline that is only prepared would pay it on the band-exit fade. Pure;
     * unit-tested.
     */
    static List<ShaderWorld.World> warmWorlds(ShaderWorld.World firstRendered) {
        List<ShaderWorld.World> worlds = new ArrayList<>(3);
        for (ShaderWorld.World w : ShaderWorld.World.values()) {
            if (w != firstRendered) worlds.add(w);
        }
        return List.copyOf(worlds);
    }

    /**
     * What to record as warmed after a warm under {@code generation}, given Iris' generation once it
     * finished. Our own {@code preparePipeline} calls never move it; if it moved, something destroyed
     * the cache mid-warm, so record nothing and warm again next frame. Pure; unit-tested.
     */
    static long recordAfterWarm(long generation, long after) {
        return after == generation ? generation : NONE;
    }

    /**
     * Build the Nether, End and Overworld pipelines and render one frame with each of {@code worlds},
     * then leave the caller to render this frame's own world(s) last, so nothing but that ever reaches
     * the screen. Runs on the first frame after Iris drops its cache. That is usually behind a screen
     * the player is already waiting on (the loading screen on join and level change, the pack screens
     * after a pack or option change), but Iris' reload and toggle keybinds drop it in live play: the
     * warm then adds to the freeze Iris' own reload just caused ({@code screen=none} in the log),
     * rather than waiting for the next band fade.
     *
     * @return the generation to record as warmed. Recorded even when the warm fails, so a pack that
     *         cannot build its Nether is not recompiled every frame; the next destroy retries it.
     */
    private static long warmPipelines(long generation, List<ShaderWorld.World> worlds, LevelRenderer levelRenderer,
                                      DeltaTracker deltaTracker, boolean renderBlockOutline, Camera camera,
                                      GameRenderer gameRenderer, LightTexture lightTexture, Matrix4f frustumMatrix,
                                      Matrix4f projectionMatrix, Operation<Void> original) {
        long t0 = System.nanoTime();
        boolean built = ShaderWorld.prewarm();
        if (built) {
            ShaderWorld.World was = ShaderWorld.reporting();
            try {
                for (ShaderWorld.World warm : worlds) {
                    ShaderWorld.setReporting(warm);
                    original.call(levelRenderer, deltaTracker, renderBlockOutline, camera, gameRenderer,
                        lightTexture, frustumMatrix, projectionMatrix);
                }
            } finally {
                ShaderWorld.setReporting(was);
            }
        }
        Minecraft mc = Minecraft.getInstance();
        String screen = mc.screen == null ? "none" : mc.screen.getClass().getSimpleName();
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        if (built) {
            LOGGER.info("[DungeonTrain] Re-warmed shader pipelines after Iris rebuilt them "
                + "(gen {}, screen={}, rendered {}) in {} ms", generation, screen, worlds, ms);
        } else {
            LOGGER.warn("[DungeonTrain] Shader pipeline re-warm skipped (gen {}, screen={}); "
                + "a band fade may stall while Iris builds them", generation, screen);
        }
        return recordAfterWarm(generation, ShaderWorld.pipelineGeneration());
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        // The first in-world frame warms, behind the loading screen.
        warmedGeneration = NONE;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ShaderWorld.reset();
        warmedGeneration = NONE;
    }

    private static void copyMainColor(int width, int height) {
        if (colorTexture == 0) colorTexture = GL11.glGenTextures();
        RenderSystem.activeTexture(GL13_TEXTURE0);
        RenderSystem.bindTexture(colorTexture);
        if (width != colorWidth || height != colorHeight) {
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_CLAMP);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_CLAMP);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            colorWidth = width;
            colorHeight = height;
        }
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
    }

    /** Draw the saved frame over the current one at {@code alpha}, through identity matrices. */
    private static void blitSaved(float alpha) {
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f(), VertexSorting.ORTHOGRAPHIC_Z);
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.identity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, colorTexture);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            BufferBuilder builder = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            builder.addVertex(-1.0F, -1.0F, 0.0F).setUv(0.0F, 0.0F);
            builder.addVertex(1.0F, -1.0F, 0.0F).setUv(1.0F, 0.0F);
            builder.addVertex(1.0F, 1.0F, 0.0F).setUv(1.0F, 1.0F);
            builder.addVertex(-1.0F, 1.0F, 0.0F).setUv(0.0F, 1.0F);
            BufferUploader.drawWithShader(builder.buildOrThrow());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
        }
    }

    private static final int GL13_TEXTURE0 = 0x84C0;
}
