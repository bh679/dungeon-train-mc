package games.brennan.dungeontrain.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.world.AutosaveFileTimes;
import games.brennan.dungeontrain.world.LowDiskCheck;
import games.brennan.dungeontrain.world.PlayerFileWriter;
import games.brennan.dungeontrain.world.SlowDiskSeam;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The low disk space question every singleplayer save ends with is asked in the background
 * ({@link LowDiskCheck}). The warning is vanilla's own toast, shown on the render thread as before, only as
 * soon as the answer is in.
 */
@Mixin(IntegratedServer.class)
public abstract class IntegratedServerLowDiskCheckMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    @WrapOperation(
        method = "warnOnLowDiskSpace",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;checkForLowDiskSpace()Z"))
    private boolean dungeontrain$askInBackground(LevelStorageSource.LevelStorageAccess storage, Operation<Boolean> original) {
        long start = System.nanoTime();
        try {
            if (!PlayerFileWriter.isEnabled()) {
                SlowDiskSeam.pause();
                return original.call(storage);
            }
            Minecraft client = this.minecraft;
            LowDiskCheck.shared().ask(() -> {
                SlowDiskSeam.pause();
                return original.call(storage);
            }, () -> client.execute(() -> SystemToast.onLowDiskSpace(client)));
            return false;
        } finally {
            AutosaveFileTimes.since(AutosaveFileTimes.Step.DISK_CHECK, start);
        }
    }
}
