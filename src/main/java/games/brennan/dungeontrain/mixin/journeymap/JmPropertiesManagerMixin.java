package games.brennan.dungeontrain.mixin.journeymap;

import games.brennan.dungeontrain.compat.journeymap.JourneyMapRadarLock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Holds JourneyMap's entity radar off every time it (re)loads its server settings, unless this world
 * said yes — see {@code cheat.JourneyMapRadarIntegrity}. {@code reloadConfigs} (run after every Server
 * Admin save) goes through {@code loadConfigs} too. JourneyMap keeps one settings file per install, so
 * a world that said yes leaves the next world's radar on until this runs for it.
 */
@Pseudo
@Mixin(targets = "journeymap.common.properties.PropertiesManager", remap = false)
public abstract class JmPropertiesManagerMixin {

    @Inject(method = "loadConfigs()V", at = @At("TAIL"), require = 0, remap = false)
    private void dungeontrain$holdRadarOff(CallbackInfo ci) {
        JourneyMapRadarLock.enforce();
    }
}
