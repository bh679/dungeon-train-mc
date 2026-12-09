package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.world.AutosaveStats;
import games.brennan.dungeontrain.world.LevelDataWriter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Moves the periodic autosave's {@code level.dat} write off the server thread.
 *
 * <p>{@code saveDataTag} builds the tag (world settings, time, the singleplayer host's player data) and
 * then calls {@code saveLevelData(tag)}: a temp file, {@code NbtIo.writeCompressed} on a {@code SYNC}
 * channel, and {@code Util.safeReplaceFile}. The build has to read live state, so it stays where it is.
 * The write is pure disk work, and on a slow disk it held the server thread for seconds every autosave.</p>
 *
 * <p>Inside the periodic autosave ({@link AutosaveStats#inAutosave()}) the write goes to
 * {@link LevelDataWriter} with a copy of the tag, so nothing the worker reads is reachable from live
 * state. Every other caller (Save and Quit, server stop, {@code /save-all}, the pause save,
 * {@code market/MarketSave}, {@code nap/NapWakeSave}) first waits for the writer and then writes on its
 * own thread exactly as vanilla does, so an older queued copy can never land after a newer one and a
 * save that must be on disk when it returns still is.</p>
 *
 * <p>What reaches disk is vanilla's own {@code saveLevelData}, untouched: same bytes, same temp file and
 * swap, same {@code SYNC}. Left {@code required}, so a NeoForge change to this method fails at startup
 * instead of silently restoring the stall. {@code -Ddungeontrain.levelData.async=false} turns it off.</p>
 */
@Mixin(LevelStorageSource.LevelStorageAccess.class)
public abstract class LevelStorageAccessAsyncLevelDataMixin {

    /** Dev builds only: every {@code level.dat} write sleeps this long first, to stand in for a slow disk. */
    @Unique
    private static final String DUNGEONTRAIN$DEV_DELAY_PROPERTY = "dungeontrain.debug.levelDataWriteDelayMs";

    @Unique
    private static long dungeontrain$devDelayMs = -1;

    @WrapOperation(
        method = "saveDataTag(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/storage/WorldData;Lnet/minecraft/nbt/CompoundTag;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;saveLevelData(Lnet/minecraft/nbt/CompoundTag;)V"
        )
    )
    private void dungeontrain$writeLevelDataOffThread(
        LevelStorageSource.LevelStorageAccess self, CompoundTag tag, Operation<Void> original) {
        LevelDataWriter writer = LevelDataWriter.shared();
        long start = System.nanoTime();
        boolean defer = LevelDataWriter.isEnabled() && AutosaveStats.inAutosave();
        if (defer) {
            CompoundTag snapshot = tag.copy();
            writer.submit(() -> {
                dungeontrain$devDelay();
                original.call(self, snapshot);
            });
        } else {
            // Not the periodic autosave: this write must be the newest on disk when it returns.
            writer.drain();
            dungeontrain$devDelay();
            original.call(self, tag);
        }
        AutosaveStats.noteLevelData(System.nanoTime() - start, defer);
    }

    @Unique
    private static void dungeontrain$devDelay() {
        long ms = dungeontrain$devDelayMs;
        if (ms < 0) {
            ms = DungeonTrain.isDevBuild() ? Math.max(0L, Long.getLong(DUNGEONTRAIN$DEV_DELAY_PROPERTY, 0L)) : 0L;
            dungeontrain$devDelayMs = ms;
        }
        if (ms == 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
