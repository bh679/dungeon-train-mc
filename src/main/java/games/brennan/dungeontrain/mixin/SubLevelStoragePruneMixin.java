package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.sublevel.storage.region.SubLevelRegionFile;
import dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelStorage;
import games.brennan.dungeontrain.ship.sable.DeferredCloseFile;
import games.brennan.dungeontrain.ship.sable.SableFileCloser;
import games.brennan.dungeontrain.ship.sable.SableStorageSync;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;

/**
 * Stops an autosave waiting for the disk once per empty Sable storage file.
 *
 * <p>{@code pruneCache()} runs at the end of every Sable save and closes each empty file; {@code close()}
 * always syncs. On a save that is not a flush save, the two closes it makes go to {@link SableFileCloser}
 * instead, which syncs and closes on a background thread. Flush saves (Save &amp; Quit, server stop,
 * {@code /save-all flush}), a full queue, and the closes Sable makes when its cache overflows all
 * still run Sable's own {@code close()}. So does everything when
 * {@code -Ddungeontrain.sable.asyncPrune=false} or {@code -Ddungeontrain.sable.forceOnAutosave=true}.</p>
 *
 * <p>Skipping the prune instead would only move the wait: the files would be synced at Save &amp; Quit, or
 * mid-play once Sable's 128-file cache fills.</p>
 *
 * <p>Bytecode-verified against {@code sable-2.0.6+mc1.21.1}; {@code SablePruneTargetsTest} pins the shape.
 * The prune wrappers are {@code require = 0}: if a Sable bump moves them the stall comes back, nothing
 * else. The drain in {@code close()} is required, because leaving a world must end with every file
 * closed. <b>Re-verify on any {@code sable_version} bump.</b></p>
 */
@Mixin(value = SubLevelStorage.class, remap = false)
public abstract class SubLevelStoragePruneMixin {

    @WrapOperation(method = "pruneCache", require = 0, at = @At(value = "INVOKE",
        target = "Ldev/ryanhcode/sable/sublevel/storage/region/SubLevelStorageFile;close()V"))
    private void dungeontrain$closeStorageFile(SubLevelStorageFile file, Operation<Void> original) throws IOException {
        if (!dungeontrain$closeInBackground(file)) original.call(file);
    }

    @WrapOperation(method = "pruneCache", require = 0, at = @At(value = "INVOKE",
        target = "Ldev/ryanhcode/sable/sublevel/storage/region/SubLevelRegionFile;close()V"))
    private void dungeontrain$closeRegionFile(SubLevelRegionFile file, Operation<Void> original) throws IOException {
        if (!dungeontrain$closeInBackground(file)) original.call(file);
    }

    /** Leaving the world: the background closes finish before Sable closes the rest. */
    @Inject(method = "close", at = @At("HEAD"))
    private void dungeontrain$finishBackgroundCloses(CallbackInfo ci) {
        SableFileCloser.shared().drain();
    }

    /** @return false when Sable's own {@code close()} should run instead */
    @Unique
    private static boolean dungeontrain$closeInBackground(SubLevelStorageFile file) throws IOException {
        if (SableStorageSync.shouldForce() || !SableFileCloser.isEnabled()) return false;
        if (((DeferredCloseFile) file).dungeontrain$closeInBackground(SableFileCloser.shared())) {
            SableStorageSync.recordBackgroundClose();
        }
        return true;
    }
}
