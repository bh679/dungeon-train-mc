package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.world.AutosaveStats;
import games.brennan.dungeontrain.world.AutosaveStats.Phase;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.minecraft.util.ProgressListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Splits one level's part of the periodic autosave ({@code ServerLevel.save}) into its calls, for
 * {@link AutosaveStats}: SavedData files, the chunk cache (distance-manager catch-up, then chunks), entities,
 * and NeoForge's {@code LevelEvent.Save} listeners. Whatever is left (mods hooking the method itself, such as
 * Sable) reads as "other". Observes only, and only while {@link AutosaveStats#inAutosave()}.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelAutosavePhasesMixin {

    @Inject(require = 0, method = "save", at = @At("HEAD"))
    private void dungeontrain$beginLevelSave(ProgressListener progress, boolean flush, boolean skipSave, CallbackInfo ci) {
        if (AutosaveStats.inAutosave()) AutosaveStats.beginLevelSave();
    }

    @Inject(require = 0, method = "save", at = @At("RETURN"))
    private void dungeontrain$endLevelSave(ProgressListener progress, boolean flush, boolean skipSave, CallbackInfo ci) {
        if (AutosaveStats.inAutosave()) AutosaveStats.endLevelSave((ServerLevel) (Object) this);
    }

    @WrapOperation(require = 0, method = "save", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;saveLevelData()V"))
    private void dungeontrain$timeLevelData(ServerLevel self, Operation<Void> original) {
        long t = System.nanoTime();
        try {
            original.call(self);
        } finally {
            AutosaveStats.addPhase(Phase.SAVED_DATA, System.nanoTime() - t);
        }
    }

    @WrapOperation(require = 0, method = "save", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerChunkCache;save(Z)V"))
    private void dungeontrain$timeChunkCache(ServerChunkCache cache, boolean flush, Operation<Void> original) {
        long t = System.nanoTime();
        try {
            original.call(cache, flush);
        } finally {
            AutosaveStats.addPhase(Phase.CHUNK_CACHE, System.nanoTime() - t);
        }
    }

    @WrapOperation(require = 0, method = "save", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/entity/PersistentEntitySectionManager;autoSave()V"))
    private void dungeontrain$timeEntities(PersistentEntitySectionManager<?> manager, Operation<Void> original) {
        long t = System.nanoTime();
        try {
            original.call(manager);
        } finally {
            AutosaveStats.addPhase(Phase.ENTITIES, System.nanoTime() - t);
        }
    }

    @WrapOperation(require = 0, method = "save", at = @At(value = "INVOKE",
        target = "Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;"))
    private Event dungeontrain$timeSaveEvent(IEventBus bus, Event event, Operation<Event> original) {
        long t = System.nanoTime();
        try {
            return original.call(bus, event);
        } finally {
            AutosaveStats.addPhase(Phase.SAVE_EVENT, System.nanoTime() - t);
        }
    }
}
