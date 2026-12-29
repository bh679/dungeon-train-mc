package games.brennan.dungeontrain.client.menu.creakingheart;

import games.brennan.dungeontrain.client.menu.PanelRay;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Camera-ray hover for the creaking heart panel: ray-plane intersection against the panel's
 * pinned basis, divided back by the world-space scale, then looked up in the same layout the
 * renderer draws ({@link CreakingHeartPanelLayout#hitFor}). Same reach cap as the Z menu.
 */
public final class CreakingHeartPanelRaycast {

    private static final double MAX_REACH = 12.0;

    private CreakingHeartPanelRaycast() {}

    public static void updateHovered() {
        if (!CreakingHeartPanel.isActive() || Minecraft.getInstance().screen != null) {
            CreakingHeartPanel.setHovered(CreakingHeartPanelLayout.Hit.NONE);
            return;
        }
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        Vec3 origin = camera.getPosition();
        Vector3f lookF = camera.getLookVector();
        Vec3 dir = new Vec3(lookF.x, lookF.y, lookF.z);

        PanelRay.Hit ray = PanelRay.hit(CreakingHeartPanel.anchor(), CreakingHeartPanel.right(), CreakingHeartPanel.up(),
            CreakingHeartPanel.normal(), origin, dir, ClientDisplayConfig.getWorldspaceScale());
        if (ray == null || ray.t() > MAX_REACH) {
            CreakingHeartPanel.setHovered(CreakingHeartPanelLayout.Hit.NONE);
            return;
        }
        double hitX = ray.x();
        double hitY = ray.y();
        CreakingHeartPanel.setHovered(CreakingHeartPanelLayout.hitFor(CreakingHeartPanelRenderer.layout(), hitX, hitY));
    }
}
