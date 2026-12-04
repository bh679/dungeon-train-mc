package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.world.AutosaveStats;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/**
 * Feeds {@link AutosaveStats}: how often vanilla's incremental chunk saver at the end of
 * {@code processUnloads} had time to run and how many chunks it wrote, and what the periodic autosave's
 * chunk pass ({@code saveAllChunks(false)} while {@link AutosaveStats#inAutosave()}) found and cost.
 * Every hook is {@code require = 0}: if another mod or a NeoForge patch moves a call site, that
 * number reads 0 instead of the game failing to start. Observes only: nothing vanilla does here changes.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapAutosaveStatsMixin {

    @Shadow @Final ServerLevel level;

    @Shadow
    protected abstract Iterable<ChunkHolder> getChunks();

    @Inject(require = 0, method = "processUnloads", at = @At("HEAD"))
    private void dungeontrain$noteSaverTime(BooleanSupplier hasMoreTime, CallbackInfo ci) {
        AutosaveStats.noteVanillaTick(this.level, hasMoreTime.getAsBoolean());
    }

    @WrapOperation(require = 0, method = "processUnloads", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ChunkMap;saveChunkIfNeeded(Lnet/minecraft/server/level/ChunkHolder;)Z"))
    private boolean dungeontrain$countVanillaWrite(ChunkMap self, ChunkHolder holder, Operation<Boolean> original) {
        boolean written = original.call(self, holder);
        if (written) AutosaveStats.noteVanillaWrite(this.level);
        return written;
    }

    @Inject(require = 0, method = "saveAllChunks", at = @At("HEAD"))
    private void dungeontrain$beginAutosavePass(boolean flush, CallbackInfo ci) {
        if (!flush && AutosaveStats.inAutosave()) AutosaveStats.beginChunkPass(this.level, getChunks());
    }

    @Inject(require = 0, method = "saveAllChunks", at = @At("RETURN"))
    private void dungeontrain$endAutosavePass(boolean flush, CallbackInfo ci) {
        if (!flush && AutosaveStats.inAutosave()) AutosaveStats.endChunkPass(this.level, getChunks());
    }
}
