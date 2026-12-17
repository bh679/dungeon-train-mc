package games.brennan.dungeontrain.client.constellation;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.block.ConstellationBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;

/**
 * Drives the constellation patch: once a frame, is the player in a block, how far open is the patch,
 * where is the crosshair on it, and redraw its picture; then draw it over the finished level.
 *
 * <p>Drawn at {@code AFTER_WEATHER}, the last level stage, so it covers terrain, carriages, entities,
 * particles and weather, but the hand and HUD still draw over it. Everything else on screen stays the
 * world: only the disc is the night sky.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ConstellationClient {

    /** The crack the patch opens with ({@link ConstellationCrack}). */
    static final ConstellationCrack.Opening OPENING = new ConstellationCrack.Opening();
    /** Eating a sky apple opens the crack before the carpet is down ({@link ConstellationEating}). */
    static final ConstellationEating EATING = new ConstellationEating();
    /** After the apple: the sky stays open while looked at, and shrinks while looked away from. */
    static final ConstellationGaze GAZE = new ConstellationGaze();
    /** Shooting stars that point the way back to the sky while the player is not looking into it. */
    static final ShootingStars STARS = new ShootingStars(new java.util.Random());
    /** The tear's edge this frame, radians from its centre: where shooting stars vanish. */
    private static float starsEdge;
    private static float alpha;
    /** For the window block's punch: while the player stands in one, its own cubes are not punched. */
    private static boolean inside;
    private static long lastFrameNanos;

    private ConstellationClient() {}

    /** Is the patch showing this frame? */
    public static boolean patchOpen() {
        return alpha > 0f;
    }

    /**
     * Is the block at {@code pos} (a world position, or a carriage plot position) hidden by the open
     * patch, at least half way? Mods that name the looked-at block (Jade) stand aside for it.
     */
    public static boolean isHiddenBlock(long pos) {
        if (!patchOpen()) return false;
        for (java.util.Map.Entry<ConstellationOcclusion.Hidden, Float> e : ConstellationBlockFade.levels().entrySet()) {
            if (e.getKey().pos() == pos && e.getValue() >= 0.5f) return true;
        }
        return false;
    }

    /** A block the patch hides is sky to the player: no selection box on it. */
    @SubscribeEvent
    public static void onHighlight(net.neoforged.neoforge.client.event.RenderHighlightEvent.Block event) {
        if (isHiddenBlock(event.getTarget().getBlockPos().asLong())) event.setCanceled(true);
    }

    /** Is the player standing in a constellation block right now? */
    public static boolean inside() {
        return inside;
    }

    @SubscribeEvent
    public static void onFrameStart(RenderFrameEvent.Pre event) {
        ConstellationSky.newFrame();
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) {
            inside = false;
            alpha = 0f;
            return;
        }
        if (player.isDeadOrDying() || !games.brennan.dungeontrain.client.perks.state.PerkClientBalances.appleOpensSky()
            || !ConstellationBlocks.active()) {
            GAZE.close();
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        inside = !player.isSpectator() && ConstellationInside.test(mc.level, player, partial);
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0f : Math.min(0.25f, (now - lastFrameNanos) / 1.0e9f);
        lastFrameNanos = now;
        // The crack opens and closes the patch: shown at full strength while any of it is open.
        // Eating a sky apple opens it bite by bite, turned to face the player; once eaten, it stays open
        // while they look into it (shrinking while they look away) until they click away from it. A
        // constellation block they stand in (test worlds) holds it open too.
        boolean eating = EATING.active();
        Vector3f gaze = mc.gameRenderer.getMainCamera().getLookVector();
        float awayDeg = (float) Math.toDegrees(gaze.angle(ConstellationGeometry.forward()));
        GAZE.look(ConstellationSky.tearDistance(ConstellationGeometry.hit(gaze)), awayDeg, eating ? 0f : dt);
        boolean held = inside || GAZE.open();
        if (held || !eating) OPENING.advance(dt, held);
        if (eating) OPENING.openTo(EATING.progress(partial));
        // Eating, or a block stood in, shows it whole; else it is as big as the gaze left it, closing
        // included, so a sky clicked away from while shrunk closes from there rather than growing first.
        OPENING.size(eating || inside ? 1f : GAZE.size());
        boolean shown = OPENING.shown();
        alpha = shown ? 1f : 0f;
        stepStars(mc, dt);
        if (shown) {
            ConstellationSky.easeCore(ConstellationOcclusion.reach(), dt);
            ConstellationBlockFade.advance(ConstellationOcclusion.hidden(), dt);
        } else {
            ConstellationSky.resetCore();
            ConstellationBlockFade.clear();
        }
        // Size the disc for the window, GUI scale and FOV setting, open or closed, so the sky always
        // measures the same as the 2D menu; it changes only when one of those settings does.
        ConstellationSky.fitToWindow(mc);
        // The picture is wanted by an open patch, and by a window block in view (it asks for one). A
        // second after neither has, it is let go, so a closed sky stops redrawing the whole menu.
        if (shown) ConstellationSky.markWanted();
        if (!shown && !ConstellationSky.wanted()) {
            if (ConstellationSky.held()) ConstellationSky.release();
            return;
        }
        if (!ConstellationBlocks.active()) {
            ConstellationSky.release();
            return;
        }
        Vector3f look = shown ? mc.gameRenderer.getMainCamera().getLookVector() : null;
        ConstellationSky.aim(look);
        ConstellationSky.refresh(partial);
    }

    /** Shooting stars: none once the sky has closed; while open, wanted unless the player looks into it. */
    private static void stepStars(Minecraft mc, float dt) {
        if (!GAZE.open()) {
            STARS.clear();
            return;
        }
        net.minecraft.client.Camera camera = mc.gameRenderer.getMainCamera();
        com.mojang.blaze3d.platform.Window window = mc.getWindow();
        float aspect = window.getHeight() <= 0 ? 1f : (float) window.getWidth() / window.getHeight();
        ShootingStars.View view = new ShootingStars.View(new Vector3f(camera.getLookVector()),
            new Vector3f(camera.getLeftVector()), new Vector3f(camera.getUpVector()),
            (float) Math.tan(Math.toRadians(mc.options.fov().get() / 2.0)), aspect);
        Vector3f target = ConstellationGeometry.forward();
        float reach = ConstellationSky.shownReach();
        if (reach == Float.MAX_VALUE) reach = Math.max(ConstellationGaze.MIN_AREA, ConstellationSky.starArea());
        starsEdge = (float) Math.atan(reach * ConstellationGeometry.radius() / ConstellationGeometry.DISTANCE);
        boolean wanted = ShootingStars.wanted(GAZE.open(), GAZE.looking(), GAZE.armed(),
            ShootingStars.onScreen(target, view));
        STARS.step(dt, wanted, target, starsEdge, view);
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            ConstellationSky.drawLateTear(); // only ever asked for under a shader pack
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) return;
        if (alpha <= 0f) return;
        Minecraft mc = Minecraft.getInstance();
        ShootingStarsDraw.draw(STARS.streaks(), ConstellationGeometry.forward(), starsEdge,
            event.getModelViewMatrix(), event.getProjectionMatrix());
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        net.minecraft.world.phys.Vec3 cam = event.getCamera().getPosition();
        ConstellationSky.drawPatch(event.getModelViewMatrix(), event.getProjectionMatrix(), alpha,
            ConstellationEdge.current(), cam, partial);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ConstellationSky.tick();
        Minecraft mc = Minecraft.getInstance();
        tickEating(mc.player);
        GAZE.points(games.brennan.dungeontrain.client.perks.state.PerkClientBalances.activePoints(), net.minecraft.Util.getMillis());
        if (patchOpen() && mc.level != null && mc.player != null) {
            // The directions are worked out once a refresh, on its first tick.
            ConstellationOcclusion.tick(mc.level, mc.player.getEyePosition(), ConstellationSky::starDirections,
                mc.player.getBoundingBox().deflate(1.0e-3));
        } else {
            ConstellationOcclusion.clear();
            ConstellationBlockFade.clear();
        }
    }

    /** Is the player eating a cosmic apple that will open the sky? Feeds {@link #EATING}. */
    private static void tickEating(LocalPlayer player) {
        boolean skyApple = player != null && !player.isSpectator() && player.isUsingItem()
            && games.brennan.dungeontrain.perks.item.CosmicAppleItem.isCosmicApple(player.getUseItem())
            && games.brennan.dungeontrain.client.perks.state.PerkClientBalances.appleOpensSky()
            && ConstellationBlocks.active();
        if (skyApple) {
            EATING.tick(true, player.getUseItemRemainingTicks(), player.getUseItem().getUseDuration(player));
        } else {
            EATING.tick(false, 0, 0);
        }
        if (EATING.takeFinished()) GAZE.start(); // eaten: the gaze keeps it open from here
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        OPENING.reset();
        EATING.reset();
        GAZE.reset();
        STARS.clear();
        alpha = 0f;
        inside = false;
        ConstellationSky.release();
        ConstellationGeometry.setHeading(0f);
    }
}
