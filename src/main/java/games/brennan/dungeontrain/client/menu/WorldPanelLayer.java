package games.brennan.dungeontrain.client.menu;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Draws every world-space editor menu on top of the world, nearest menu last.
 *
 * <h2>Why menus don't just draw themselves</h2>
 *
 * <p>A panel is three kinds of geometry: flat backing quads, item and block icons, and text.
 * Drawn straight into the level pass they disagree about blocks in front of them — quads and
 * icons are depth-tested and vanish, text is see-through and stays — so a panel behind a wall
 * was loose text with no backing and no icons. Icons go through vanilla's own item render types,
 * so there is no "ignore depth" variant of them to switch to.</p>
 *
 * <p>Instead each menu hands its draw here ({@link #submit}) and one handler, running after all
 * of them, replays the queue far to near with the depth range squeezed to the front of the
 * buffer. Every fragment a menu draws then passes the depth test against the world, while the
 * parts of one menu keep their own order (icon over backing, text over both) because the squeeze
 * is monotonic. Far to near is what makes the nearest menu cover the ones behind it — text never
 * tests depth, so draw order is the only thing that can.</p>
 *
 * <p>Only menus within {@link #ON_TOP_RANGE} blocks get that treatment. Farther ones draw in the
 * same pass with ordinary depth and depth-tested text ({@link #textMode()}), so a floor or wall
 * hides them whole. On top everywhere, a menu under the carriage floor or three plots away
 * showed through whatever the author was actually working on.</p>
 *
 * <p>Screen-space menus never come through here; they draw in GUI pixels.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class WorldPanelLayer {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * The slice of the depth buffer menus are squeezed into. Small enough to sit in front of
     * anything the world drew (the nearest world fragment is at the near plane, which only the
     * camera's own block could reach), large enough to keep a panel's internal layering apart.
     */
    private static final double DEPTH_RANGE_FAR = 0.01;

    /** How far from the camera, in blocks, a menu's centre can be and still draw over blocks. */
    static final double ON_TOP_RANGE = 16.0;

    /** True while the menu being drawn is one blocks should hide; see {@link #textMode()}. */
    private static boolean drawingHidden;

    /** One queued menu: where it is, for sorting, and how to draw it. */
    record Queued(Vec3 centre, Runnable draw) {}

    private static final List<Queued> QUEUE = new ArrayList<>();

    private WorldPanelLayer() {}

    /**
     * Queue a menu for this frame. {@code draw} must do the menu's whole draw, pose push and pop
     * included; the layer flushes the buffer source after it, so it need not.
     *
     * @param centre the menu's position in the world, used only to order menus by distance
     */
    public static void submit(Vec3 centre, Runnable draw) {
        if (centre == null || draw == null) return;
        QUEUE.add(new Queued(centre, draw));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (QUEUE.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        drain(event.getCamera().getPosition(), (draw, onTop) -> {
            if (onTop) GL11.glDepthRange(0.0, DEPTH_RANGE_FAR);
            try {
                draw.run();
                // Inside the squeeze, so icons and text queued by the menu land in front too.
                mc.renderBuffers().bufferSource().endBatch();
            } finally {
                if (onTop) GL11.glDepthRange(0.0, 1.0);
            }
        });
    }

    /** Whether a menu centred on {@code centre} is near enough to draw over blocks. */
    static boolean isOnTop(Vec3 cam, Vec3 centre) {
        return centre.distanceToSqr(cam) <= ON_TOP_RANGE * ON_TOP_RANGE;
    }

    /**
     * The text mode a menu's draw should use right now. See-through for a menu on top (and for
     * screen-space menus, which never come through here); depth-tested for a far one, so its
     * text is hidden by blocks along with its backing. Polygon offset rather than plain depth
     * testing, because text sits a hair above the backing and would flicker against it.
     */
    public static Font.DisplayMode textMode() {
        return drawingHidden ? Font.DisplayMode.POLYGON_OFFSET : Font.DisplayMode.SEE_THROUGH;
    }

    /** Runs one queued draw; told whether that menu is near enough to draw over blocks. */
    @FunctionalInterface
    interface Runner {
        void run(Runnable draw, boolean onTop);
    }

    /**
     * Run everything queued, far to near, and leave the queue empty whatever happens. A menu
     * that throws is logged and skipped so one broken panel cannot take the others, or the
     * frame, down with it.
     */
    static void drain(Vec3 cam, Runner runner) {
        List<Queued> frame = farToNear(cam, QUEUE);
        QUEUE.clear();
        for (Queued queued : frame) {
            boolean onTop = isOnTop(cam, queued.centre());
            drawingHidden = !onTop;
            try {
                runner.run(queued.draw(), onTop);
            } catch (RuntimeException e) {
                LOGGER.error("[DungeonTrain] World-space menu at {} failed to draw", queued.centre(), e);
            } finally {
                drawingHidden = false;
            }
        }
    }

    /**
     * A copy of {@code queued} ordered farthest from {@code cam} first. The sort is stable, so
     * menus at the same distance (a panel and the group panel stacked on it) keep the order they
     * were submitted in.
     */
    static List<Queued> farToNear(Vec3 cam, List<Queued> queued) {
        List<Queued> sorted = new ArrayList<>(queued);
        sorted.sort(Comparator.comparingDouble((Queued q) -> q.centre().distanceToSqr(cam)).reversed());
        return sorted;
    }

    /** How many menus are waiting to draw this frame. */
    static int queuedCount() {
        return QUEUE.size();
    }
}
