package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.world.AutosaveStats;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.saveddata.SavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.File;

/**
 * Times each SavedData file the periodic autosave serialises (on the server thread; only the write goes to
 * NeoForge's IO worker), so {@link AutosaveStats} can name the slowest. Observes only.
 */
@Mixin(SavedData.class)
public abstract class SavedDataAutosaveTimingMixin {

    @Unique
    private long dungeontrain$saveStart;

    @Inject(require = 0, method = "save(Ljava/io/File;Lnet/minecraft/core/HolderLookup$Provider;)V", at = @At("HEAD"))
    private void dungeontrain$startTimer(File file, HolderLookup.Provider registries, CallbackInfo ci) {
        dungeontrain$saveStart = System.nanoTime();
    }

    @Inject(require = 0, method = "save(Ljava/io/File;Lnet/minecraft/core/HolderLookup$Provider;)V", at = @At("RETURN"))
    private void dungeontrain$stopTimer(File file, HolderLookup.Provider registries, CallbackInfo ci) {
        if (AutosaveStats.inAutosave()) AutosaveStats.noteSavedData(file.getName(), System.nanoTime() - dungeontrain$saveStart);
    }
}
