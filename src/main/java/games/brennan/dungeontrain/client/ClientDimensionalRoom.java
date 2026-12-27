package games.brennan.dungeontrain.client;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/**
 * The client's twin of {@code DimensionalRoomEffects}: is the player (or the camera) in a dimensional
 * carriage? There, every band effect stands aside: no End or Nether fog tint, band lighting, band sky
 * colour, band music, wind or sphere gravity. The room's own sky and ambience
 * ({@link ClientPortalRoomSky}, {@code ClientPortalMusic}) are left as they are.
 *
 * <p>Answered from {@link ClientUpsideDownBand#isInPortalTwinSpace}, the same geometry the server uses.</p>
 */
public final class ClientDimensionalRoom {

    private ClientDimensionalRoom() {}

    /** True when world position {@code (x, y)} of the overworld is in twin space. */
    public static boolean contains(double x, double y) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().equals(Level.OVERWORLD)) return false;
        return ClientUpsideDownBand.isInPortalTwinSpace(Mth.floor(x), Mth.floor(y));
    }

    /** True when the local player is in a dimensional carriage. */
    public static boolean playerInside() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && contains(mc.player.getX(), mc.player.getY());
    }

    /** True when the main camera is in a dimensional carriage. */
    public static boolean cameraInside() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameRenderer == null) return false;
        Camera camera = mc.gameRenderer.getMainCamera();
        return camera != null && contains(camera.getPosition().x, camera.getPosition().y);
    }

    /** {@code bandIntensity}, or 0 when the camera is in a dimensional carriage. */
    public static double atCamera(double bandIntensity) {
        return bandIntensity > 0.0 && cameraInside() ? 0.0 : bandIntensity;
    }
}
