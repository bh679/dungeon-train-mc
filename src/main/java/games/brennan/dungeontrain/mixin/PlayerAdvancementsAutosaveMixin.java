package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.world.DeferredTextWriter;
import games.brennan.dungeontrain.world.PlayerFileWriter;
import games.brennan.dungeontrain.world.SlowDiskSeam;
import net.minecraft.FileUtil;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.ServerAdvancementManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.BufferedWriter;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;

/**
 * In the periodic autosave (and in {@code market/MarketSave}) the advancements file is written by
 * {@link PlayerFileWriter}: the text is made here, only the write moves. Any other save, and a read of the
 * file ({@code /reload}, a player joining), waits for a queued copy of it first.
 */
@Mixin(PlayerAdvancements.class)
public abstract class PlayerAdvancementsAutosaveMixin {

    @Shadow
    @Final
    private Path playerSavePath;

    @Inject(method = "load", at = @At("HEAD"))
    private void dungeontrain$readTheNewest(ServerAdvancementManager manager, CallbackInfo ci) {
        PlayerFileWriter.shared().drain(this.playerSavePath);
    }

    @WrapOperation(method = "save", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/FileUtil;createDirectoriesSafe(Ljava/nio/file/Path;)V"))
    private void dungeontrain$folderWithTheFile(Path folder, Operation<Void> original) {
        if (!PlayerFileWriter.defersRecords()) original.call(folder);
    }

    @WrapOperation(method = "save", at = @At(value = "INVOKE",
        target = "Ljava/nio/file/Files;newBufferedWriter(Ljava/nio/file/Path;Ljava/nio/charset/Charset;[Ljava/nio/file/OpenOption;)Ljava/io/BufferedWriter;"))
    private BufferedWriter dungeontrain$writeInBackground(Path file, Charset charset, OpenOption[] options,
                                                          Operation<BufferedWriter> original) {
        PlayerFileWriter writer = PlayerFileWriter.shared();
        if (PlayerFileWriter.defersRecords()) {
            return new DeferredTextWriter(text -> writer.submit(file, () -> {
                SlowDiskSeam.pause();
                FileUtil.createDirectoriesSafe(file.getParent());
                Files.writeString(file, text, charset, options);
            }));
        }
        writer.drain(file);
        SlowDiskSeam.pause();
        return original.call(file, charset, options);
    }
}
