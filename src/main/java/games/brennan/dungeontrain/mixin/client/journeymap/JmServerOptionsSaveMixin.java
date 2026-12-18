package games.brennan.dungeontrain.mixin.client.journeymap;

import games.brennan.dungeontrain.client.JourneyMapRadarClient;
import games.brennan.dungeontrain.compat.journeymap.JourneyMapRadarLock;
import journeymap.common.properties.DefaultDimensionProperties;
import journeymap.common.properties.DimensionProperties;
import journeymap.common.properties.GlobalProperties;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * Holds the Save of JourneyMap's Server Admin screen while DT asks about the entity radar: when the
 * settings on screen turn the radar on and this world hasn't said yes, the save waits for
 * {@code client.JourneyMapRadarConfirmScreen}. "Keep radar off" saves everything else with the radar
 * at None; "Turn on (Free Play)" tells the server first, then saves as set. See
 * {@code cheat.JourneyMapRadarIntegrity}; the server guards the save again on its side.
 */
@Pseudo
@Mixin(targets = "journeymap.client.ui.option.ServerOptionsManager", remap = false)
public abstract class JmServerOptionsSaveMixin {

    @Shadow(remap = false)
    private GlobalProperties globalProperties;

    @Shadow(remap = false)
    private DefaultDimensionProperties defaultDimensionProperties;

    @Shadow(remap = false)
    private Map<ResourceKey<Level>, DimensionProperties> dimensionPropertyMap;

    @Shadow(remap = false)
    protected abstract void save();

    @Inject(method = "save()V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void dungeontrain$askAboutRadar(CallbackInfo ci) {
        if (JourneyMapRadarClient.isSaving() || JourneyMapRadarClient.isRadarAllowed()) return;
        try {
            if (!dungeontrain$radarOnScreen()) return;
        } catch (Throwable t) {
            return; // the server's guard still holds the radar off
        }
        ci.cancel();
        JourneyMapRadarClient.ask(
            () -> {
                dungeontrain$forceRadarOff();
                JourneyMapRadarClient.saveAsked(this::save);
            },
            () -> {
                JourneyMapRadarClient.sendConsent();
                JourneyMapRadarClient.saveAsked(this::save);
            });
    }

    private boolean dungeontrain$radarOnScreen() {
        if (globalProperties != null && JourneyMapRadarLock.globalRadarOn(globalProperties)) return true;
        if (defaultDimensionProperties != null
            && JourneyMapRadarLock.defaultDimensionRadarOn(defaultDimensionProperties)) return true;
        if (dimensionPropertyMap != null) {
            for (DimensionProperties dim : dimensionPropertyMap.values()) {
                if (dim != null && JourneyMapRadarLock.dimensionRadarOn(dim)) return true;
            }
        }
        return false;
    }

    private void dungeontrain$forceRadarOff() {
        if (globalProperties != null) JourneyMapRadarLock.forceOff(globalProperties);
        if (defaultDimensionProperties != null) JourneyMapRadarLock.forceOff(defaultDimensionProperties);
        if (dimensionPropertyMap != null) {
            for (DimensionProperties dim : dimensionPropertyMap.values()) {
                if (dim != null) JourneyMapRadarLock.forceOff(dim);
            }
        }
    }
}
