package games.brennan.dungeontrain.client;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import javax.annotation.Nullable;

/**
 * Whether <b>Distant Horizons</b> is drawing its LODs right now: its own "Enable Rendering" setting
 * (or another mod's override of it), read through DH's API.
 *
 * <p><b>Loading.</b> This names DH types, so reach it only behind
 * {@link GraphicsCapabilities#distantHorizonsActive()}, like {@link DistantHorizonsPauseHold}.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class DistantHorizonsRendering {

    private DistantHorizonsRendering() {}

    /** DH's rendering switch, or {@code null} when DH's config is not ready yet or cannot be read. */
    @Nullable
    public static Boolean enabled() {
        try {
            IDhApiConfig configs = DhApi.Delayed.configs;
            if (configs == null) return null;
            return configs.graphics().renderingEnabled().getValue();
        } catch (Throwable t) {
            return null;
        }
    }
}
