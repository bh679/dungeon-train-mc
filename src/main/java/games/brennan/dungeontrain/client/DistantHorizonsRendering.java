package games.brennan.dungeontrain.client;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiGeneratorPlan;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import javax.annotation.Nullable;

/**
 * What <b>Distant Horizons</b> is doing right now, read through DH's API: whether it is drawing its
 * LODs (its "Enable Rendering" setting) and whether it is building distant terrain (its "Distant
 * Generator Plan"), including another mod's override of either.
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

    /**
     * Whether DH's distant terrain generation is switched off (Distant Generator Plan: Disabled), or
     * {@code null} when DH's config is not ready yet or cannot be read.
     */
    @Nullable
    public static Boolean generationDisabled() {
        try {
            IDhApiConfig configs = DhApi.Delayed.configs;
            if (configs == null) return null;
            return configs.worldGenerator().GeneratorPlan().getValue() == EDhApiGeneratorPlan.DISABLED;
        } catch (Throwable t) {
            return null;
        }
    }
}
