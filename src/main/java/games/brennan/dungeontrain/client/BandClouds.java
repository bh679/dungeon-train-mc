package games.brennan.dungeontrain.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/**
 * Where the overworld's clouds must not show: the Nether and End bands, once their sky has mostly faded
 * in. One rule for both things that draw clouds, so they always agree: vanilla's cloud pass
 * ({@code LevelRendererVoidSkyMixin}) and Distant Horizons, which switches vanilla's off and draws its own
 * ({@link DistantHorizonsSuppression}).
 */
public final class BandClouds {

    /** Above this band-sky intensity, clouds are hidden. */
    static final double HIDE_THRESHOLD = 0.5;

    /** The name Distant Horizons gives its cloud objects ({@code DistantHorizons:Clouds}). */
    private static final String DH_NAMESPACE = "DistantHorizons";
    private static final String DH_CLOUDS = "Clouds";

    private BandClouds() {}

    /** Whether clouds are hidden for a camera at this world X. Only the real Overworld has bands. */
    public static boolean hiddenAt(double camX) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().equals(Level.OVERWORLD)) return false;
        return hides(ClientVoidBand.endSkyIntensityAt(camX), ClientNetherBand.netherIntensityAt(camX));
    }

    /** The rule itself. Pure; unit-tested. */
    static boolean hides(double endSkyIntensity, double netherIntensity) {
        return endSkyIntensity > HIDE_THRESHOLD || netherIntensity > HIDE_THRESHOLD;
    }

    /** Whether a Distant Horizons object is its clouds, not a beacon beam or another mod's object. */
    static boolean isDistantHorizonsClouds(String namespace, String path) {
        return DH_NAMESPACE.equalsIgnoreCase(namespace) && DH_CLOUDS.equalsIgnoreCase(path);
    }
}
