package games.brennan.dungeontrain.client.menu.review;

import games.brennan.dungeontrain.client.review.ReviewClientState;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Camera-ray hover for the review panels: the nearest panel the crosshair is on, looked up in the same layout
 * the renderer draws. A panel behind a wall is not hit, unless it is one drawn over the wall.
 */
final class ReviewPanelRaycast {

    /** Same reach as the other editor panels. */
    private static final double MAX_REACH = 12.0;
    private static final double PARALLEL = 1.0e-6;

    private ReviewPanelRaycast() {}

    static void updateHovered() {
        ReviewPanels.setHovered(Minecraft.getInstance().screen == null && ReviewClientState.active()
            ? find() : ReviewPanels.Hover.NONE);
    }

    private static ReviewPanels.Hover find() {
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        Vec3 eye = camera.getPosition();
        Vector3f look = camera.getLookVector();
        Vec3 dir = new Vec3(look.x, look.y, look.z);
        ReviewPanels.Hover nearest = ReviewPanels.Hover.NONE;
        double nearestReach = MAX_REACH;
        for (ReviewPanelPlacement panel : ReviewPanels.placements()) {
            double reach = reachTo(panel, eye, dir);
            if (reach < 0 || reach > nearestReach) continue;
            Vec3 point = eye.add(dir.scale(reach));
            ReviewPanelLayout.Hit hit = hitAt(panel, point);
            if (!hit.onPanel() || (!panel.throughBlocks(eye) && isHidden(eye, point))) continue;
            nearest = new ReviewPanels.Hover(panel.anchor().spot(), hit);
            nearestReach = reach;
        }
        return nearest;
    }

    /** How far along {@code dir} the panel's plane is, or -1 when it is not ahead or faces away. */
    private static double reachTo(ReviewPanelPlacement panel, Vec3 eye, Vec3 dir) {
        double toward = dir.dot(panel.normal());
        return toward > -PARALLEL ? -1 : panel.centre().subtract(eye).dot(panel.normal()) / toward;
    }

    private static ReviewPanelLayout.Hit hitAt(ReviewPanelPlacement panel, Vec3 point) {
        Vec3 offset = point.subtract(panel.centre());
        double scale = ClientDisplayConfig.getWorldspaceScale();
        return ReviewPanelLayout.hitFor(ReviewPanelRenderer.layout(panel.isSeeBuild()),
            offset.dot(panel.right()) / scale, offset.dot(panel.up()) / scale);
    }

    private static boolean isHidden(Vec3 eye, Vec3 point) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return false;
        return mc.level.clip(new ClipContext(eye, point, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player))
            .getType() != HitResult.Type.MISS;
    }
}
