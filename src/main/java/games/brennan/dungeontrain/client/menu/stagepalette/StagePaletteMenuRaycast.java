package games.brennan.dungeontrain.client.menu.stagepalette;

import games.brennan.dungeontrain.client.menu.PanelRay;
import games.brennan.dungeontrain.client.menu.EditorPlotLabelsRenderer;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Camera-ray hover detection for the Stage Palette panel — the single-panel copy of
 * {@link games.brennan.dungeontrain.client.menu.plot.EditorTypeMenuRaycast}: ray-plane
 * intersection against the panel's live billboard basis, hit coords divided back by the
 * world-space scale so {@link StagePaletteMenuRenderer#hitFor}'s panel-local rectangles apply.
 */
public final class StagePaletteMenuRaycast {

    private StagePaletteMenuRaycast() {}

    public static void updateHovered() {
        if (!StagePaletteMenu.isActive()) {
            StagePaletteMenu.setHovered(StagePaletteMenu.Hit.NONE);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 rayOrigin = camera.getPosition();
        Vector3f lookF = camera.getLookVector();
        Vec3 rayDir = new Vec3(lookF.x, lookF.y, lookF.z);

        BlockPos pos = StagePaletteMenu.anchor();
        Vec3 anchor = new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        // Culled for distance by Auto — not drawn, so not hoverable.
        if (!games.brennan.dungeontrain.client.EditorMenusModeState.withinRange(anchor, rayOrigin)) {
            StagePaletteMenu.setHovered(StagePaletteMenu.Hit.NONE);
            return;
        }
        Vec3[] basis = games.brennan.dungeontrain.client.menu.EditorPanelFacing.basis(pos, anchor, rayOrigin);
        Vec3 right = basis[0], up = basis[1], normal = basis[2];

        PanelRay.Hit ray = PanelRay.hit(anchor, right, up, normal, rayOrigin, rayDir, ClientDisplayConfig.getWorldspaceScale());
        if (ray == null) {
            StagePaletteMenu.setHovered(StagePaletteMenu.Hit.NONE);
            return;
        }
        double hitX = ray.x();
        double hitY = ray.y();
        StagePaletteMenu.setHovered(StagePaletteMenuRenderer.hitFor(hitX, hitY));
    }
}
