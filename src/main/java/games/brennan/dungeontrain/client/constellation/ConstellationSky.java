package games.brennan.dungeontrain.client.constellation;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import games.brennan.dungeontrain.client.perks.draw.SkyDomeDraw;
import games.brennan.dungeontrain.client.perks.PerksScreen;
import games.brennan.dungeontrain.client.perks.SkyViewAccess;
import games.brennan.dungeontrain.client.perks.draw.ScreenToTexture;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/**
 * The constellation patch's picture and its draw.
 *
 * <p>The picture is the Perks menu's own sky ({@link PerksScreen#forSky()}) drawn into a texture by
 * the tribute TV's {@link ScreenToTexture}, so what hangs in the sky is exactly what the menu shows:
 * the same stars, links, class titles and lit perks, and names only on hover. The crosshair is the
 * mouse: {@link #aim} turns the look direction into a point on the menu's canvas.</p>
 *
 * <p>The disc is the menu's square sky region (the map's 800 x 800 fit), mapped round onto
 * {@link ConstellationGeometry}. See {@link #drawPatch} for how it meets the sky, clouds and blocks:
 * a block is either in front of a star and hidden whole, or drawn as normal, never partway. The
 * patch's passes force the fragment depth to the far plane with {@code glDepthRange(1, 1)} so the
 * depth test does the sorting; depth is never written.</p>
 *
 * <p>Render thread only.</p>
 */
public final class ConstellationSky {

    private static final int SEGMENTS = 72;
    /** Rings across the feather, for a smooth falloff with per-vertex alpha. */
    private static final int FEATHER_RINGS = 8;
    private static final int OFF = -10_000;

    private static ScreenToTexture texture;
    private static long lastDrawnMs = SkyPictureSchedule.NEVER;
    /** Last time the picture was asked for: the patch shown, or a window block drawing it. */
    private static long lastWantedMs = SkyPictureSchedule.NEVER;
    private static int mouseX = OFF, mouseY = OFF;
    /** What the crosshair was on when the picture was last drawn ({@link PerksScreen#skyTargetAt}). */
    private static String drawnTarget;

    private ConstellationSky() {}

    /** Point the menu's mouse at where {@code look} meets the disc, or nowhere. */
    static void aim(Vector3f look) {
        if (texture == null) return;
        float[] hit = look == null ? null : ConstellationGeometry.hit(look);
        if (hit == null || hit[0] * hit[0] + hit[1] * hit[1] > 1f) {
            mouseX = OFF;
            mouseY = OFF;
            return;
        }
        float[] r = SkyViewAccess.skySquare(texture.guiWidth(), texture.guiHeight());
        mouseX = Math.round(r[0] + hit[0] * r[2]);
        mouseY = Math.round(r[1] - hit[1] * r[2]);
    }

    /**
     * Draw the picture if it is due ({@link SkyPictureSchedule#redrawDue}): at once when the crosshair
     * moves onto something else (a star, a class title, empty sky, off the disc), else on the menu's own
     * cadence. Frame start only, before the level pass.
     */
    static void refresh(float partialTick) {
        ScreenToTexture t = texture();
        long now = Util.getMillis();
        String target = t.screen() instanceof PerksScreen s && mouseX != OFF ? s.skyTargetAt(mouseX, mouseY) : null;
        if (!SkyPictureSchedule.redrawDue(now, lastDrawnMs, t.hasPicture(), target, drawnTarget)) return;
        t.renderFrame(mouseX, mouseY, partialTick);
        lastDrawnMs = now;
        drawnTarget = target;
    }

    /** The picture is asked for now: the patch is shown, or a window block is drawing it. */
    static void markWanted() {
        lastWantedMs = Util.getMillis();
    }

    static void tick() {
        if (texture != null) texture.tick();
    }

    /**
     * Size the disc for the window and the player's FOV setting, so the menu in the sky measures the
     * same on screen as the 2D menu ({@link ConstellationGeometry#angularRadiusFor}). Every frame, open
     * or closed: it changes only when the window, GUI scale or FOV setting does. A picture made for
     * another GUI size is let go, to be drawn again at this one. The FOV setting, not the rendered FOV:
     * sprinting and speed would make the patch breathe.
     */
    static void fitToWindow(Minecraft mc) {
        var window = mc.getWindow();
        int guiWidth = window.getGuiScaledWidth(), guiHeight = window.getGuiScaledHeight();
        // the picture's own canvas, never smaller than ScreenToTexture makes it
        int canvasWidth = Math.max(320, guiWidth), canvasHeight = Math.max(240, guiHeight);
        if (texture != null && (texture.guiWidth() != canvasWidth || texture.guiHeight() != canvasHeight)) release();
        float[] sq = SkyViewAccess.skySquare(canvasWidth, canvasHeight);
        ConstellationGeometry.fit(ConstellationGeometry.angularRadiusFor(sq[2], guiHeight, mc.options.fov().get()));
    }

    /** Let the picture go: leaving a world, or the patch has closed. */
    static void release() {
        ConstellationTearMask.release();
        if (texture != null) texture.close();
        texture = null;
        ConstellationSkyMeshes.close();
        lastDrawnMs = SkyPictureSchedule.NEVER;
        drawnTarget = null;
        mouseX = mouseY = OFF;
    }

    /** The sky copy of the Perks menu behind the picture, or null before there is one. */
    static PerksScreen screen() {
        return texture != null && texture.screen() instanceof PerksScreen s ? s : null;
    }

    /** The server refused a point put in from the sky: the bar over the hotbar says why. */
    public static void onRefused(String perkId, String reasonKey) {
        PerksScreen s = screen();
        if (s != null) s.skyRefused(perkId, reasonKey);
    }

    /**
     * Something still wants the picture: the patch was shown, or a window block drew it, within the
     * last {@link SkyPictureSchedule#WANTED_GRACE_MS}. Once not, it is let go and stops redrawing.
     */
    static boolean wanted() {
        return texture != null && SkyPictureSchedule.keep(Util.getMillis(), lastWantedMs);
    }

    /** Is there a picture (drawn or waiting for its first draw) to let go? */
    static boolean held() {
        return texture != null;
    }

    static boolean hasPicture() {
        return texture != null && texture.hasPicture();
    }

    private static ScreenToTexture texture() {
        if (texture == null) {
            texture = new ScreenToTexture(PerksScreen.SKY_BG & 0xFFFFFF).opaque();
            texture.attach(PerksScreen.forSky());
        }
        return texture;
    }

    /**
     * Stencil bit the patch's own shape is stamped into over the clouds, just for the cloud pass: the
     * skybox ids hold the low four bits, the hidden blocks {@link #HIDE_BIT}, clouds
     * {@link ConstellationClouds#BIT} and the hole reopen {@code 0x80}.
     */
    static final int PATCH_BIT = 0x10;

    /** Stamp {@link #PATCH_BIT} wherever the patch (night or picture) lies over a cloud; no colour. */
    private static void markPatch(Matrix4f view, boolean soft) {
        RenderSystem.colorMask(false, false, false, false);
        RenderSystem.stencilFunc(GL11.GL_EQUAL, ConstellationClouds.BIT | PATCH_BIT, ConstellationClouds.BIT);
        RenderSystem.stencilMask(PATCH_BIT);
        RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
        drawDisc(view, 1f, soft);
        RenderSystem.colorMask(true, true, true, true);
    }

    /** Clear {@link #PATCH_BIT} again over the whole frame, leaving every other bit as it was. */
    private static void clearPatchMark() {
        RenderSystem.stencilMask(PATCH_BIT);
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
    }

    /** Stencil bit the blocks in front of a star are stamped into, just for the draw. */
    static final int HIDE_BIT = 0x20;
    /**
     * How far out the hidden-block pass reaches, in radii (70 to 86 degrees off the patch's centre, as
     * the patch's size follows FOV from 30 to 110): the
     * patch is solid all the way over a hidden block, so it is hidden whole and never crossfaded.
     */
    private static final float HIDDEN_REACH = 10f;

    /** How far past a class title or perk name clouds give way and the rim stays solid, GUI px. */
    private static final float LABEL_PADDING = 2f;
    /** How far past a class title or perk name blocks clear, GUI px: wider than {@link #LABEL_PADDING}. */
    private static final float LABEL_HIDE_PADDING = 5f;
    /** The widest gap between a label's rays, GUI px: under a line of its text. */
    private static final float LABEL_SPACING = 4f;

    /**
     * Directions from the eye across everything blocks must clear for: each star and a padding round it
     * three times its size ({@link StarPadding#HIDE_PADDING}), round the Engine a disc twice as wide as the tier 1 ring, so the middle of the
     * constellation is clear too, and every class title and perk name drawn. A block any of these rays
     * meets is hidden whole. Empty with no picture.
     */
    static java.util.List<Vector3f> starDirections() {
        if (texture == null || !(texture.screen() instanceof PerksScreen screen)) return java.util.List.of();
        float[] sq = SkyViewAccess.skySquare(texture.guiWidth(), texture.guiHeight());
        java.util.List<float[]> stars = screen.drawnStars();
        java.util.List<float[]> samples = new java.util.ArrayList<>();
        for (float[] star : stars) StarPadding.around(star[0], star[1], star[2], samples);
        float[] engine = null;
        float tierOne = 0f;
        for (float[] star : stars) if (star.length > 3 && star[3] == 0) engine = star;
        if (engine != null) {
            for (float[] star : stars) {
                if (star.length > 3 && star[3] == 1) tierOne = Math.max(tierOne, (float) Math.hypot(star[0] - engine[0], star[1] - engine[1]));
            }
            if (tierOne > 0) StarPadding.disc(engine[0], engine[1], 2f * tierOne, engine[2], samples);
        }
        for (float[] label : screen.drawnLabels()) {
            StarPadding.box(label[0], label[1], label[2], label[3], LABEL_HIDE_PADDING, LABEL_SPACING, samples);
        }
        java.util.List<Vector3f> out = new java.util.ArrayList<>();
        float shown = Math.min(1f, shownReach());
        for (float[] at : samples) {
            float x = (at[0] - sq[0]) / sq[2];
            float y = -(at[1] - sq[1]) / sq[2];
            if (x * x + y * y >= shown * shown) continue;
            out.add(ConstellationGeometry.point(x, y).normalize());
        }
        return out;
    }

    /**
     * The patch, over the finished level, at {@code alpha}.
     *
     * <ol>
     *   <li>The real sky (depth still at the far plane) gets the rim ({@link ConstellationEdge}).</li>
     *   <li>Clouds ({@link ConstellationClouds}) draw over the patch, except close to a star
     *       ({@link #starDiscs}), where the constellation goes over them.</li>
     *   <li>Blocks in front of a star ({@link ConstellationOcclusion}) are hidden whole: every pixel of
     *       them gets the patch at full strength, with no rim fade: the crossfade happens over open sky
     *       only. Every other block draws as normal.</li>
     * </ol>
     *
     * @param view the level's camera-rotation matrix ({@code RenderLevelStageEvent#getModelViewMatrix})
     */
    static void drawPatch(Matrix4f view, Matrix4f projection, float alpha, ConstellationEdge edge,
                          net.minecraft.world.phys.Vec3 cam, float partialTick) {
        if (!hasPicture() || alpha <= 0f) {
            ConstellationClouds.frameDone();
            return;
        }
        cracking = true;
        boolean clouds = ConstellationClouds.markedThisFrame();
        java.util.Map<Float, java.util.List<ConstellationOcclusion.Hidden>> fading =
            fadeStepsOf(ConstellationBlockFade.levels());
        boolean shaders = games.brennan.dungeontrain.client.ShaderCompat.active();
        boolean blocks = !fading.isEmpty() && games.brennan.dungeontrain.client.skybox.SkyboxStencil.isAvailable()
            && games.brennan.dungeontrain.client.ShaderCompat.allows(
                games.brennan.dungeontrain.client.ShaderCompat.Feature.CONSTELLATION_HIDDEN_BLOCKS)
            && (!shaders || packFramebufferHasStencil());
        // By the last level stage the model-view stack may already hold the camera rotation, and other
        // passes may have left their own projection: draw in exactly the level's frame, once.
        org.joml.Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.identity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(projection, com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
        try {
            // 0. The tear's mask of solid blocks, before the cloud pass below clears the cloud marks.
            // Under a pack Iris latches writes off for the tear's own shader until its final pass is
            // done, so the frame's depth is kept now and the whole tear drawn at AFTER_LEVEL instead.
            boolean torn = blocks && edge.soft() && crackPlaying();
            boolean tear = torn && !shaders && ConstellationTearMask.beginMask(false);
            if (torn && shaders && ConstellationTearMask.captureDepth()) {
                lateTear = new LateTear(new Matrix4f(view), new Matrix4f(projection), cam, partialTick,
                    alpha * crackReveal());
            }
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            GL11.glDepthRange(1.0, 1.0);

            // 1. The real sky: depth still at the far plane.
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            drawDisc(view, alpha, edge.soft());

            // 2. Clouds draw over the patch like over any sky, except too close to a star: there (the
            //    padding blocks clear for) the picture goes over the cloud, each pixel once.
            if (clouds) {
                ConstellationClouds.Look look = ConstellationClouds.look();
                GL11.glEnable(GL11.GL_STENCIL_TEST);
                RenderSystem.stencilFunc(GL11.GL_EQUAL, ConstellationClouds.BIT, ConstellationClouds.BIT);
                RenderSystem.depthFunc(GL11.GL_ALWAYS);
                if (look == ConstellationClouds.Look.OFF) {
                    // No clouds over the patch at all: the patch over every cloud pixel.
                    RenderSystem.stencilMask(0x00);
                    drawDisc(view, alpha, edge.soft());
                } else {
                    // Night clouds: the patch part way over them first, leaving them marked, so the
                    // stars' cover below lands on top of the tint.
                    RenderSystem.stencilMask(0x00);
                    if (look.tinted()) drawDisc(view, alpha * ConstellationClouds.NIGHT_TINT, edge.soft());
                    java.util.List<float[]> discs = starDiscs();
                    // the words too, the same way as the stars
                    java.util.List<float[]> labels = labelDiscs();
                    if (!discs.isEmpty() || !labels.isEmpty()) {
                        // Clouds give way only inside the night: stamp the patch's own shape over the
                        // cloud first, and let the stars' cover land only where both bits are set.
                        markPatch(view, edge.soft());
                        RenderSystem.stencilFunc(GL11.GL_EQUAL, ConstellationClouds.BIT | PATCH_BIT,
                            ConstellationClouds.BIT | PATCH_BIT);
                        RenderSystem.stencilMask(ConstellationClouds.BIT);
                        RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_ZERO);
                        float a = alpha * crackReveal();
                        java.util.List<float[]> both = new java.util.ArrayList<>(discs);
                        both.addAll(labels);
                        // a shrunk tear: none past its reach
                        java.util.List<float[]> all = edge.soft()
                            ? ConstellationSkyMeshes.withinShown(both, ConstellationClouds.FADE_REACH, shownReach())
                            : both;
                        drawStarDiscs(view, a, all);
                        if (look.fades()) drawStarHalos(view, a, all, ConstellationClouds.FADE_REACH);
                        RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
                        clearPatchMark();
                        RenderSystem.stencilMask(0x00);
                    }
                }
            }

            // 3. Blocks in a star's way: hidden whole, the patch solid over them (the rim's fade belongs
            //    to open sky only). Blocks hide and show at once ({@link ConstellationBlockFade}),
            //    so there is one step, at full strength.
            if (blocks) {
                java.util.Map<java.util.UUID, dev.ryanhcode.sable.sublevel.ClientSubLevel> subs = subLevels();
                for (java.util.Map.Entry<Float, java.util.List<ConstellationOcclusion.Hidden>> step : fading.entrySet()) {
                    GL11.glDepthRange(0.0, 1.0);
                    RenderSystem.depthMask(false);
                    markHidden(view, step.getValue(), subs, cam, partialTick);
                    GL11.glDepthRange(1.0, 1.0);
                    GL11.glEnable(GL11.GL_STENCIL_TEST);
                    RenderSystem.stencilMask(0x00);
                    RenderSystem.stencilFunc(GL11.GL_EQUAL, HIDE_BIT, HIDE_BIT);
                    RenderSystem.depthFunc(GL11.GL_GREATER);
                    float a = alpha * step.getKey() * crackReveal();
                    // The picture first, clearing the bit where it lands; then night over every hidden
                    // pixel left, the whole screen over, so a block at any angle (underfoot too) is
                    // covered whole, with nothing laid down twice.
                    RenderSystem.stencilMask(HIDE_BIT);
                    RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_ZERO);
                    drawPicture(view, a);
                    RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
                    RenderSystem.stencilMask(0x00);
                    fillScreen(a);
                }
                if (tear) drawBlockTear(view, projection, subs, cam, partialTick, alpha * crackReveal());
            }
        } finally {
            cracking = false;
            RenderSystem.stencilMask(0xFF);
            RenderSystem.stencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
            RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            RenderSystem.colorMask(true, true, true, true);
            ConstellationClouds.frameDone();
            GL11.glDepthRange(0.0, 1.0);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.restoreProjectionMatrix();
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** What the weather stage kept for {@link #drawLateTear}, under a shader pack; null when nothing. */
    private record LateTear(Matrix4f view, Matrix4f projection, net.minecraft.world.phys.Vec3 cam,
                            float partialTick, float alpha) {}

    private static LateTear lateTear;

    /**
     * Under a shader pack, after Iris' final pass ({@code AFTER_LEVEL}): the tear along the hidden
     * blocks, against the depth {@link ConstellationTearMask#captureDepth} kept at the weather stage.
     * Draws nothing on a frame the patch didn't ask for one.
     */
    static void drawLateTear() {
        LateTear t = lateTear;
        lateTear = null;
        if (t == null) return;
        org.joml.Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.identity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(t.projection(), com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
        try {
            if (ConstellationTearMask.beginMask(true)) {
                drawBlockTear(t.view(), t.projection(), subLevels(), t.cam(), t.partialTick(), t.alpha());
            }
        } finally {
            GL11.glDepthRange(0.0, 1.0);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableCull();
            RenderSystem.restoreProjectionMatrix();
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** The pack whose level framebuffer {@link #packFramebufferHasStencil} last read, and its answer. */
    private static String stencilPack;
    private static boolean stencilPackHas;

    /**
     * Whether the framebuffer a shader pack renders the level into carries a stencil attachment.
     * Iris normally shares the main target's depth-stencil texture with its gbuffers; read off the
     * bound GL object once per pack rather than assumed, so a pack that doesn't keeps blocks shown.
     */
    private static boolean packFramebufferHasStencil() {
        String pack = games.brennan.dungeontrain.client.ShaderCompat.packName();
        if (!pack.equals(stencilPack)) {
            String kind = games.brennan.dungeontrain.client.skybox.SkyboxStencil.boundFramebufferStencil();
            stencilPack = pack;
            stencilPackHas = !"none".equals(kind);
            com.mojang.logging.LogUtils.getLogger().info(
                "[DungeonTrain] Constellation hidden blocks under pack '{}': stencil {} -> {}",
                pack, kind, stencilPackHas ? "on" : "off");
        }
        return stencilPackHas;
    }

    /** The levels {@link #fadeStepsOf} last grouped, and their groups: unchanged levels keep them. */
    private static java.util.Map<ConstellationOcclusion.Hidden, Float> groupedLevels;
    private static java.util.Map<Float, java.util.List<ConstellationOcclusion.Hidden>> groupedSteps;

    /** {@link #fadeSteps}, grouped again only when the levels have changed. */
    private static java.util.Map<Float, java.util.List<ConstellationOcclusion.Hidden>> fadeStepsOf(
            java.util.Map<ConstellationOcclusion.Hidden, Float> levels) {
        if (levels != groupedLevels) {
            groupedSteps = fadeSteps(levels);
            groupedLevels = levels;
        }
        return groupedSteps;
    }

    /** How finely a crossing block's fade is drawn: this many strengths, each its own stamp and draw. */
    static final int FADE_STEPS = 12;

    /**
     * The fading blocks grouped by strength, rounded to one of {@link #FADE_STEPS}: each group is one
     * stamp-and-draw. Whole ones together under 1.
     */
    static java.util.Map<Float, java.util.List<ConstellationOcclusion.Hidden>> fadeSteps(
            java.util.Map<ConstellationOcclusion.Hidden, Float> levels) {
        java.util.Map<Float, java.util.List<ConstellationOcclusion.Hidden>> out = new java.util.TreeMap<>();
        for (java.util.Map.Entry<ConstellationOcclusion.Hidden, Float> e : levels.entrySet()) {
            float v = Math.round(Math.min(1f, e.getValue()) * FADE_STEPS) / (float) FADE_STEPS;
            if (v <= 0f) continue;
            out.computeIfAbsent(v, k -> new java.util.ArrayList<>()).add(e.getKey());
        }
        return out;
    }

    /**
     * Stamp {@link #HIDE_BIT} wherever a hidden block's cell is the nearest thing drawn: its cube,
     * a hair larger than the block so its faces win the depth test against the block's own, colour
     * writes off. Carriage blocks are placed with their carriage's render pose.
     */
    private static void markHidden(Matrix4f view, java.util.Collection<ConstellationOcclusion.Hidden> hidden,
                                   java.util.Map<java.util.UUID, dev.ryanhcode.sable.sublevel.ClientSubLevel> subs,
                                   net.minecraft.world.phys.Vec3 cam, float partialTick) {
        games.brennan.dungeontrain.client.skybox.SkyboxStencil.beginMarkPass(HIDE_BIT);
        drawHiddenCubes(view, hidden, subs, cam, partialTick, false);
    }

    /**
     * The hidden blocks' cubes in the caller's stencil state, in the shader colour when {@code colour},
     * else with colour writes off.
     */
    private static void drawHiddenCubes(Matrix4f view, java.util.Collection<ConstellationOcclusion.Hidden> hidden,
                                        java.util.Map<java.util.UUID, dev.ryanhcode.sable.sublevel.ClientSubLevel> subs,
                                        net.minecraft.world.phys.Vec3 cam, float partialTick, boolean colour) {
        if (!colour) RenderSystem.colorMask(false, false, false, false);
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionShader);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        org.joml.Vector3d local = new org.joml.Vector3d();
        org.joml.Vector3d world = new org.joml.Vector3d();
        float[] cx = new float[8], cy = new float[8], cz = new float[8];
        final double grow = 0.003;
        int quads = 0;
        for (ConstellationOcclusion.Hidden h : hidden) {
            dev.ryanhcode.sable.companion.math.Pose3dc pose = null;
            if (h.subLevel() != null) {
                dev.ryanhcode.sable.sublevel.ClientSubLevel sub = subs.get(h.subLevel());
                if (sub == null || (pose = sub.renderPose(partialTick)) == null) continue;
            }
            int bx = net.minecraft.core.BlockPos.getX(h.pos());
            int by = net.minecraft.core.BlockPos.getY(h.pos());
            int bz = net.minecraft.core.BlockPos.getZ(h.pos());
            for (int c = 0; c < 8; c++) {
                local.set(bx + ((c & 1) == 0 ? -grow : 1 + grow), by + ((c & 2) == 0 ? -grow : 1 + grow),
                    bz + ((c & 4) == 0 ? -grow : 1 + grow));
                if (pose != null) pose.transformPosition(local, world);
                else world.set(local);
                cx[c] = (float) (world.x - cam.x);
                cy[c] = (float) (world.y - cam.y);
                cz[c] = (float) (world.z - cam.z);
            }
            for (int[] face : CUBE_FACES) {
                for (int c : face) bb.addVertex(view, cx[c], cy[c], cz[c]);
                quads++;
            }
        }
        com.mojang.blaze3d.vertex.MeshData mesh = bb.build();
        if (mesh != null) {
            if (quads > 0) BufferUploader.drawWithShader(mesh);
            else mesh.close();
        }
        RenderSystem.colorMask(true, true, true, true);
    }

    /**
     * The tear along the hidden blocks ({@link ConstellationTearMask}), after their cover: the cut added
     * to the mask of solid blocks begun before the patch drew, then the line and sparks on every solid
     * block pixel next to the cut.
     */
    private static void drawBlockTear(Matrix4f view, Matrix4f projection,
                                      java.util.Map<java.util.UUID, dev.ryanhcode.sable.sublevel.ClientSubLevel> subs,
                                      net.minecraft.world.phys.Vec3 cam, float partialTick, float alpha) {
        float a = alpha * ConstellationCrack.glow(ConstellationClient.OPENING.seconds());
        java.util.Map<ConstellationOcclusion.Hidden, Float> levels = ConstellationBlockFade.levels();
        if (a <= 0f || levels.isEmpty()) return;
        ConstellationTearMask.resumeMask();
        try {
            ConstellationTearMask.cutColour();
            drawHiddenCubes(view, levels.keySet(), subs, cam, partialTick, true);
        } finally {
            ConstellationTearMask.endMask();
        }
        float lineAngle = ConstellationCrack.LINE * ConstellationGeometry.radius() / ConstellationGeometry.DISTANCE;
        double time = (System.nanoTime() % 3_600_000_000_000L) / 1.0e9;
        ConstellationTearMask.drawEdges(projection, a, lineAngle, time);
        GL11.glDepthRange(1.0, 1.0);
    }

    /** Corner indices ({@code bit 0 = x, bit 1 = y, bit 2 = z}) of the cube's six faces. */
    private static final int[][] CUBE_FACES = {
        {0, 1, 3, 2}, {4, 6, 7, 5}, // -z, +z
        {0, 2, 6, 4}, {1, 5, 7, 3}, // -x, +x
        {0, 4, 5, 1}, {2, 3, 7, 6}, // -y, +y
    };

    private static java.util.Map<java.util.UUID, dev.ryanhcode.sable.sublevel.ClientSubLevel> subLevels() {
        net.minecraft.client.multiplayer.ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) return java.util.Map.of();
        dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer container =
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
        if (container == null) return java.util.Map.of();
        java.util.Map<java.util.UUID, dev.ryanhcode.sable.sublevel.ClientSubLevel> out = new java.util.HashMap<>();
        for (dev.ryanhcode.sable.sublevel.ClientSubLevel sub : container.getAllSubLevels()) out.put(sub.getUniqueId(), sub);
        return out;
    }

    /**
     * The window block's sky: the night dome with the patch on it at full strength. Drawn into the
     * stencil-masked hole, depth test off, by {@code SkyboxStencil}.
     */
    public static void renderAsSkySource(Matrix4f view) {
        SkyDomeDraw.fillDome(view, PerksScreen.SKY_BG & 0xFFFFFF, 1.0F);
        markWanted();
        if (!hasPicture()) {
            // Seen through a window before anyone has stood in a block: make the picture next frame.
            texture();
            return;
        }
        RenderSystem.disableDepthTest();
        drawDisc(view, 1f, true);
    }

    /**
     * One disc: solid out to the current {@link #core}, then the rim ({@link ConstellationEdge#alphaAt}).
     * A night-coloured disc goes down first, and the menu's picture over it as far as the picture
     * reaches: once the core grows past the picture's edge, the patch carries on as plain night sky
     * instead of smearing the picture's last row of pixels outward.
     */
    private static void drawDisc(Matrix4f view, float alpha, boolean soft) {
        drawDisc(view, alpha, soft, core);
    }

    /** {@link #drawDisc(Matrix4f, float, boolean)} with the solid core out to {@code c} radii. */
    private static void drawDisc(Matrix4f view, float alpha, boolean soft, float c) {
        if (soft) {
            drawCrumble(view, alpha, c);
            return;
        }
        float[] sq = SkyViewAccess.skySquare(texture.guiWidth(), texture.guiHeight());
        float gw = texture.guiWidth(), gh = texture.guiHeight();
        float[] radii = ringRadii(soft, c);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

        // Night past the picture's edge only: under the picture too, a part-faded disc would lay its
        // alpha down twice there and show the picture's circle darker than the rest.
        float limit = Math.min(Math.min(sq[0], gw - sq[0]), Math.min(sq[1], gh - sq[1])) / sq[2];
        float[] fillRadii = beyondRadii(radii, limit);
        if (fillRadii.length >= 2) {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            BufferBuilder fill = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            rings(fillRadii, soft, c, alpha, (x, y, a) -> {
                Vector3f p = ConstellationGeometry.point(x, y);
                fill.addVertex(view, p.x, p.y, p.z).setColor(SkyDomeDraw.argb(a, PerksScreen.SKY_BG & 0xFFFFFF));
            });
            BufferUploader.drawWithShader(fill.buildOrThrow());
        }

        // the picture, as far as it goes
        float[] texRadii = clipRadii(radii, limit);
        if (texRadii.length >= 2) {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, texture.location());
            BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            rings(texRadii, soft, c, alpha, (x, y, a) -> vertex(bb, view, x, y, sq, gw, gh, a));
            BufferUploader.drawWithShader(bb.buildOrThrow());
        }

        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
    }

    /** Counts frames, so the crumble is worked out once per frame ({@link ConstellationCrumbleCells}). */
    private static long frame;
    private static ConstellationCrumbleCells crumble;

    /** A new frame has begun: the crumble is worked out afresh the first time it is drawn. */
    static void newFrame() {
        frame++;
    }

    /** This frame's crumble for a middle of {@code core}, worked out on the first ask. */
    private static ConstellationCrumbleCells crumbleCells(float core, float[] sq, float gw, float gh) {
        boolean crack = crackPlaying();
        ConstellationCrumbleCells c = crumble;
        if (c == null || c.frame() != frame || c.core() != core || c.crack() != crack) {
            c = ConstellationCrumbleCells.workOut(frame, core, crack ? ConstellationClient.OPENING : null, sq, gw, gh,
                labelCells(ConstellationCrumble.CELL));
            crumble = c;
        }
        return c;
    }

    /**
     * The soft patch as crumbling blocks ({@link ConstellationCrumble}): every night cell one square,
     * the picture where the picture reaches, plain night past it. Cells never overlap, so a patch
     * fading in or out fades evenly, with no ring showing through.
     */
    private static void drawCrumble(Matrix4f view, float alpha, float core) {
        float[] sq = SkyViewAccess.skySquare(texture.guiWidth(), texture.guiHeight());
        float gw = texture.guiWidth(), gh = texture.guiHeight();
        float cell = ConstellationCrumble.CELL;
        ConstellationCrumbleCells c = crumbleCells(core, sq, gw, gh);
        int night = SkyDomeDraw.argb(alpha, PerksScreen.SKY_BG & 0xFFFFFF);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        // One builder at a time: they share the Tesselator's buffer.
        int[] off = c.offPic();
        if (off.length > 0) {
            BufferBuilder fill = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (int k = 0; k < off.length; k += 2) {
                int i = off[k], j = off[k + 1];
                corner(fill, view, c, i, j).setColor(night);
                corner(fill, view, c, i + 1, j).setColor(night);
                corner(fill, view, c, i + 1, j + 1).setColor(night);
                corner(fill, view, c, i, j + 1).setColor(night);
            }
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            BufferUploader.drawWithShader(fill.buildOrThrow());
        }
        float picAlpha = alpha * c.picReveal();
        int[] on = c.onPic();
        if (on.length > 0 && picAlpha > 0f) {
            int white = SkyDomeDraw.argb(picAlpha, 0xFFFFFF);
            BufferBuilder pic = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (int k = 0; k < on.length; k += 2) {
                int i = on[k], j = on[k + 1];
                float x0 = i * cell, y0 = j * cell, x1 = x0 + cell, y1 = y0 + cell;
                corner(pic, view, c, i, j).setUv(u(x0, sq, gw), v(y0, sq, gh)).setColor(white);
                corner(pic, view, c, i + 1, j).setUv(u(x1, sq, gw), v(y0, sq, gh)).setColor(white);
                corner(pic, view, c, i + 1, j + 1).setUv(u(x1, sq, gw), v(y1, sq, gh)).setColor(white);
                corner(pic, view, c, i, j + 1).setUv(u(x0, sq, gw), v(y1, sq, gh)).setColor(white);
            }
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, texture.location());
            BufferUploader.drawWithShader(pic.buildOrThrow());
        }
        if (c.crack()) drawTear(view, alpha * c.tearGlow(), c);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /** Cell corner {@code (i, j)} of {@code c}, its point already worked out. */
    private static com.mojang.blaze3d.vertex.VertexConsumer corner(BufferBuilder bb, Matrix4f view,
                                                                   ConstellationCrumbleCells c, int i, int j) {
        int k = c.corner(i, j);
        return bb.addVertex(view, c.px()[k], c.py()[k], c.pz()[k]);
    }

    /** The picture's {@code u} at patch {@code x} (radii). */
    private static float u(float x, float[] sq, float gw) {
        return (sq[0] + x * sq[2]) / gw;
    }

    /** The picture's {@code v} at patch {@code y} (radii). */
    private static float v(float y, float[] sq, float gh) {
        return (sq[1] - y * sq[2]) / gh;
    }

    /**
     * {@link #labelDiscs} grown by one crumble cell, so a cell whose centre is outside them cannot reach
     * a label.
     */
    private static java.util.List<float[]> labelCells(float cell) {
        java.util.List<float[]> discs = labelDiscs();
        java.util.List<float[]> out = new java.util.ArrayList<>(discs.size());
        for (float[] d : discs) out.add(new float[] {d[0], d[1], d[2] + cell});
        return out;
    }

    /** Is {@code (x, y)} inside any of {@code discs} ({@code {x, y, radius}})? */
    static boolean inAny(java.util.List<float[]> discs, float x, float y) {
        for (float[] d : discs) {
            float dx = x - d[0], dy = y - d[1];
            if (dx * dx + dy * dy <= d[2] * d[2]) return true;
        }
        return false;
    }

    /** Set for the patch's own draw only: the window block's sky never plays the crack. */
    private static boolean cracking;

    /** Is the crack (opening, open or closing) drawn in this draw? */
    private static boolean crackPlaying() {
        return cracking && ConstellationClient.OPENING.shown();
    }

    /** How strongly hidden blocks are covered: not until the cracks have spread. */
    private static float crackReveal() {
        return crackPlaying() ? ConstellationCrack.reveal(ConstellationClient.OPENING.progress()) : 1f;
    }

    /** The tear at {@code alpha}: its thin white line round the night, and the sparks just outside. */
    private static void drawTear(Matrix4f view, float alpha, ConstellationCrumbleCells c) {
        ConstellationSkyMeshes.drawTear(view, alpha, c);
    }

    /**
     * Where clouds give way to the constellation, as discs {@code {x, y, radius}} in patch radii: each
     * star's padding ({@link StarPadding#STAR_PADDING} times its size), and round the Engine a disc
     * twice as wide as the tier 1 ring. The same places blocks are cleared from (the labels' own discs
     * are {@link #labelDiscs}). Empty with no picture.
     */
    static java.util.List<float[]> starDiscs() {
        if (texture == null || !(texture.screen() instanceof PerksScreen screen)) return java.util.List.of();
        float[] sq = SkyViewAccess.skySquare(texture.guiWidth(), texture.guiHeight());
        java.util.List<float[]> stars = screen.drawnStars();
        java.util.List<float[]> out = new java.util.ArrayList<>();
        float[] engine = null;
        float shown = shownReach();
        for (float[] star : stars) {
            float x = (star[0] - sq[0]) / sq[2], y = -(star[1] - sq[1]) / sq[2];
            if (x * x + y * y <= shown * shown) out.add(new float[] {x, y, star[2] * StarPadding.STAR_PADDING / sq[2]});
            if (star.length > 3 && star[3] == 0) engine = star;
        }
        if (engine != null) {
            float tierOne = 0f;
            for (float[] star : stars) {
                if (star.length > 3 && star[3] == 1) tierOne = Math.max(tierOne, (float) Math.hypot(star[0] - engine[0], star[1] - engine[1]));
            }
            if (tierOne > 0) out.add(new float[] {(engine[0] - sq[0]) / sq[2], -(engine[1] - sq[1]) / sq[2], 2f * tierOne / sq[2]});
        }
        return out;
    }

    /**
     * The star area, in patch radii: out to the farthest star drawn, with its cloud padding
     * ({@link #starDiscs}). The whole disc with no picture yet.
     */
    static float starArea() {
        if (texture == null || !(texture.screen() instanceof PerksScreen screen)) return ConstellationGaze.AREA;
        float[] sq = SkyViewAccess.skySquare(texture.guiWidth(), texture.guiHeight());
        float far = 0f;
        for (float[] star : screen.drawnStars()) {
            float x = (star[0] - sq[0]) / sq[2], y = -(star[1] - sq[1]) / sq[2];
            far = Math.max(far, (float) Math.hypot(x, y) + star[2] * StarPadding.STAR_PADDING / sq[2]);
        }
        return far > 0f ? far : ConstellationGaze.AREA;
    }

    /**
     * Discs {@code {x, y, radius}} in patch radii covering every class title and perk name drawn, with
     * its padding ({@link StarPadding#labelDiscs}): where clouds give way to the words, and where the
     * crumbling rim stays solid. Empty with no picture.
     */
    static java.util.List<float[]> labelDiscs() {
        if (texture == null || !(texture.screen() instanceof PerksScreen screen)) return java.util.List.of();
        float[] sq = SkyViewAccess.skySquare(texture.guiWidth(), texture.guiHeight());
        java.util.List<float[]> gui = new java.util.ArrayList<>();
        for (float[] label : screen.drawnLabels()) {
            StarPadding.labelDiscs(label[0], label[1], label[2], label[3], LABEL_PADDING, gui);
        }
        java.util.List<float[]> out = new java.util.ArrayList<>(gui.size());
        for (float[] d : gui) out.add(new float[] {(d[0] - sq[0]) / sq[2], -(d[1] - sq[1]) / sq[2], d[2] / sq[2]});
        return out;
    }

    /** The picture over each of {@code discs} ({@code {x, y, radius}} in patch radii), solid, at {@code alpha}. */
    private static void drawStarDiscs(Matrix4f view, float alpha, java.util.List<float[]> discs) {
        float[] sq = SkyViewAccess.skySquare(texture.guiWidth(), texture.guiHeight());
        ConstellationSkyMeshes.drawStarDiscs(view, alpha, discs, sq, texture.guiWidth(), texture.guiHeight(),
            texture.location());
    }

    /**
     * Round each of {@code discs}, a ring {@code reach} wide of the picture, solid at the disc and gone at
     * the ring's outside: clouds come back gradually away from a star ({@link ConstellationSkyMeshes#drawStarHalos}).
     */
    private static void drawStarHalos(Matrix4f view, float alpha, java.util.List<float[]> discs, float reach) {
        float[] sq = SkyViewAccess.skySquare(texture.guiWidth(), texture.guiHeight());
        ConstellationSkyMeshes.drawStarHalos(view, alpha, discs, reach, sq, texture.guiWidth(), texture.guiHeight(),
            texture.location());
    }

    /**
     * The menu's picture alone, solid, over its whole canvas; no night past it. The whole rectangle, as
     * the disc draws it ({@link #onPicture}), not just the circle inside it: a hidden block near the
     * canvas's edge gets the same picture as the open sky beside it. The patch is a plane, so one quad
     * samples the picture exactly as the disc's cells do.
     */
    private static void drawPicture(Matrix4f view, float alpha) {
        float[] sq = SkyViewAccess.skySquare(texture.guiWidth(), texture.guiHeight());
        float gw = texture.guiWidth(), gh = texture.guiHeight();
        float left = -sq[0] / sq[2], right = (gw - sq[0]) / sq[2];
        float top = sq[1] / sq[2], bottom = -(gh - sq[1]) / sq[2];
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, texture.location());
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        vertex(bb, view, left, top, sq, gw, gh, alpha);
        vertex(bb, view, right, top, sq, gw, gh, alpha);
        vertex(bb, view, right, bottom, sq, gw, gh, alpha);
        vertex(bb, view, left, bottom, sq, gw, gh, alpha);
        BufferUploader.drawWithShader(bb.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /** Night over the whole screen, at the far plane (the caller's stencil and depth tests pick where). */
    private static void fillScreen(float alpha) {
        Matrix4f keepProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        RenderSystem.setProjectionMatrix(new Matrix4f(), com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        int c = SkyDomeDraw.argb(alpha, PerksScreen.SKY_BG & 0xFFFFFF);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        bb.addVertex(-1f, -1f, 0f).setColor(c);
        bb.addVertex(1f, -1f, 0f).setColor(c);
        bb.addVertex(1f, 1f, 0f).setColor(c);
        bb.addVertex(-1f, 1f, 0f).setColor(c);
        BufferUploader.drawWithShader(bb.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.setProjectionMatrix(keepProjection, com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
    }

    /** Is the patch point {@code (x, y)} (radii) on the picture's canvas? */
    static boolean onPicture(float x, float y, float[] sq, float gw, float gh) {
        float u = sq[0] + x * sq[2], v = sq[1] - y * sq[2];
        return u >= 0 && u <= gw && v >= 0 && v <= gh;
    }

    private interface Emit {
        void at(float x, float y, float alpha);
    }

    /** Triangles for the rings between consecutive {@code radii}, each vertex at its falloff alpha. */
    private static void rings(float[] radii, boolean soft, float core, float alpha, Emit emit) {
        for (int ring = 0; ring < radii.length - 1; ring++) {
            float r0 = radii[ring], r1 = radii[ring + 1];
            float a0 = alpha * ConstellationEdge.alphaAt(r0, soft, core);
            float a1 = alpha * ConstellationEdge.alphaAt(Math.min(r1, ConstellationEdge.rim(soft, core) - 1.0e-4f), soft, core);
            for (int s = 0; s < SEGMENTS; s++) {
                double t0 = 2 * Math.PI * s / SEGMENTS, t1 = 2 * Math.PI * (s + 1) / SEGMENTS;
                float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0);
                float c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
                if (r0 == 0f) {
                    emit.at(0f, 0f, a0);
                    emit.at(r1 * c0, r1 * s0, a1);
                    emit.at(r1 * c1, r1 * s1, a1);
                } else {
                    emit.at(r0 * c0, r0 * s0, a0);
                    emit.at(r1 * c0, r1 * s0, a1);
                    emit.at(r1 * c1, r1 * s1, a1);
                    emit.at(r0 * c0, r0 * s0, a0);
                    emit.at(r1 * c1, r1 * s1, a1);
                    emit.at(r0 * c1, r0 * s1, a0);
                }
            }
        }
    }

    /** Centre, the core's edge, rings across the feather to the rim. Hard: centre and rim only. */
    static float[] ringRadii(boolean soft, float core) {
        if (!soft) return new float[] {0f, ConstellationEdge.rim(false, core)};
        float[] r = new float[FEATHER_RINGS + 2];
        r[0] = 0f;
        for (int i = 0; i <= FEATHER_RINGS; i++) r[i + 1] = core + ConstellationEdge.FEATHER_WIDTH * i / FEATHER_RINGS;
        return r;
    }

    /** The part of {@code radii} past {@code limit}, starting at the limit itself; empty when none is. */
    static float[] beyondRadii(float[] radii, float limit) {
        java.util.List<Float> out = new java.util.ArrayList<>();
        out.add(limit);
        for (float r : radii) if (r > limit) out.add(r);
        if (out.size() < 2) return new float[0];
        float[] a = new float[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    /** {@code radii} cut off at {@code limit}, with the limit itself as the last ring. */
    static float[] clipRadii(float[] radii, float limit) {
        java.util.List<Float> out = new java.util.ArrayList<>();
        for (float r : radii) {
            if (r >= limit) {
                out.add(limit);
                break;
            }
            out.add(r);
        }
        float[] a = new float[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    // ---- the solid core, grown to cover the hidden blocks ----------------------------------------------

    /** How far out the patch is solid, in radii; eased toward {@link #coreTarget}. */
    private static float core = ConstellationEdge.FEATHER_START;
    /** How fast the core follows its target, per second (exponential). */
    private static final float CORE_RATE = 6f;

    /**
     * Ease the core toward covering the hidden blocks: at least {@link ConstellationEdge#FEATHER_START},
     * else just past the farthest hidden block ({@code reach}), so every hidden block sits inside the
     * solid part before the rim starts to fade.
     */
    static void easeCore(float reach, float dtSeconds) {
        float target = coreTarget(reach);
        float k = 1f - (float) Math.exp(-CORE_RATE * Math.max(0f, dtSeconds));
        core += (target - core) * k;
    }

    static float coreTarget(float reach) {
        return Math.max(ConstellationEdge.FEATHER_START, Math.min(reach, ConstellationOcclusion.MAX_REACH));
    }

    /**
     * How far out the patch shows, in radii: everywhere while fully open; while the player looks away
     * ({@link ConstellationGaze#shownReach}), only the shrunk opening, so blocks and clouds past it stay
     * as they are.
     */
    static float shownReach() {
        float size = ConstellationClient.OPENING.size();
        if (size >= 1f) return Float.MAX_VALUE;
        return ConstellationGaze.shownReach(size, starArea(), ConstellationCrumble.extent(core));
    }

    /**
     * How far a view ray meeting the disc at {@code hit} (radii, or null facing away) lands from the tear
     * as last drawn: 0 inside it, else the distance to its edge in radii. Far off with no tear yet.
     */
    static float tearDistance(float[] hit) {
        ConstellationCrumbleCells c = crumble;
        if (hit == null || c == null || !c.crack()) return Float.MAX_VALUE;
        return c.distanceToNight(hit[0], hit[1]);
    }

    /** Back to the smallest core: the patch has closed. */
    static void resetCore() {
        core = ConstellationEdge.FEATHER_START;
    }

    private static void vertex(BufferBuilder bb, Matrix4f view, float x, float y, float[] sq, float gw, float gh, float a) {
        Vector3f p = ConstellationGeometry.point(x, y);
        float u = (sq[0] + x * sq[2]) / gw;
        float v = (sq[1] - y * sq[2]) / gh;
        bb.addVertex(view, p.x, p.y, p.z).setUv(u, v).setColor(SkyDomeDraw.argb(a, 0xFFFFFF));
    }
}
