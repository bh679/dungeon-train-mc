package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.world.PlayerFileWriter;
import games.brennan.dungeontrain.world.SlowDiskSeam;
import net.minecraft.stats.ServerStatsCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.io.File;

/**
 * In the periodic autosave (and in {@code market/MarketSave}) the stats file is written by
 * {@link PlayerFileWriter}: the text is made here, only the write moves. Any other save waits for a queued
 * copy of the same file, then writes in place.
 */
@Mixin(ServerStatsCounter.class)
public abstract class ServerStatsCounterAutosaveMixin {

    @WrapOperation(method = "save", at = @At(value = "INVOKE", remap = false,
        target = "Lorg/apache/commons/io/FileUtils;writeStringToFile(Ljava/io/File;Ljava/lang/String;)V"))
    private void dungeontrain$writeInBackground(File file, String text, Operation<Void> original) {
        PlayerFileWriter writer = PlayerFileWriter.shared();
        if (PlayerFileWriter.defersRecords()) {
            writer.submit(file.toPath(), () -> {
                SlowDiskSeam.pause();
                original.call(file, text);
            });
            return;
        }
        writer.drain(file.toPath());
        SlowDiskSeam.pause();
        original.call(file, text);
    }
}
