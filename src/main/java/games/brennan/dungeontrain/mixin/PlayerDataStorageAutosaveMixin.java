package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import games.brennan.dungeontrain.world.AutosaveFileTimes;
import games.brennan.dungeontrain.world.OwnerSave;
import games.brennan.dungeontrain.world.PlayerFileWriter;
import games.brennan.dungeontrain.world.SlowDiskSeam;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;

/**
 * In the periodic autosave a singleplayer owner's {@code playerdata} file is written by
 * {@link PlayerFileWriter}, from a copy of the data. The game reads the owner back from {@code level.dat}, so
 * this file being a moment late loses nothing. Same steps as vanilla: temp file, synced write, swap.
 *
 * <p>Everyone else's file, and every other save (pause, Save and Quit, logout, {@code market/MarketSave}),
 * is written in place as before, after waiting for a queued copy of the same file.</p>
 */
@Mixin(PlayerDataStorage.class)
public abstract class PlayerDataStorageAutosaveMixin {

    @WrapOperation(method = "save", at = @At(value = "INVOKE",
        target = "Ljava/nio/file/Files;createTempFile(Ljava/nio/file/Path;Ljava/lang/String;Ljava/lang/String;[Ljava/nio/file/attribute/FileAttribute;)Ljava/nio/file/Path;"))
    private Path dungeontrain$noTempFileYet(Path dir, String prefix, String suffix, FileAttribute<?>[] attributes,
                                            Operation<Path> original, @Local(argsOnly = true) Player player) {
        Path file = dir.resolve(player.getStringUUID() + ".dat");
        // Deferred: the worker makes its own temp file, this name is never written to.
        if (dungeontrain$defers(player)) return file;
        PlayerFileWriter.shared().drain(file);
        SlowDiskSeam.pause();
        return original.call(dir, prefix, suffix, attributes);
    }

    @WrapOperation(method = "save", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/nbt/NbtIo;writeCompressed(Lnet/minecraft/nbt/CompoundTag;Ljava/nio/file/Path;)V"))
    private void dungeontrain$keepCopy(CompoundTag tag, Path temp, Operation<Void> original,
                                       @Local(argsOnly = true) Player player,
                                       @Share("copy") LocalRef<CompoundTag> copy) {
        if (dungeontrain$defers(player)) copy.set(tag.copy());
        else original.call(tag, temp);
    }

    @WrapOperation(method = "save", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/Util;safeReplaceFile(Ljava/nio/file/Path;Ljava/nio/file/Path;Ljava/nio/file/Path;)V"))
    private void dungeontrain$writeInBackground(Path file, Path temp, Path old, Operation<Void> original,
                                                @Local(argsOnly = true) Player player,
                                                @Share("copy") LocalRef<CompoundTag> copy) {
        CompoundTag data = copy.get();
        if (data == null) {
            original.call(file, temp, old);
            return;
        }
        String prefix = player.getStringUUID() + "-";
        PlayerFileWriter.shared().submit(file, () -> {
            SlowDiskSeam.pause();
            Path written = Files.createTempFile(file.getParent(), prefix, ".dat");
            NbtIo.writeCompressed(data, written);
            Util.safeReplaceFile(file, written, old);
        });
    }

    @WrapOperation(method = "save", at = @At(value = "INVOKE",
        target = "Lnet/neoforged/neoforge/event/EventHooks;firePlayerSavingEvent(Lnet/minecraft/world/entity/player/Player;Ljava/io/File;Ljava/lang/String;)V"))
    private void dungeontrain$timeListeners(Player player, File dir, String uuid, Operation<Void> original) {
        long start = System.nanoTime();
        try {
            original.call(player, dir, uuid);
        } finally {
            AutosaveFileTimes.since(AutosaveFileTimes.Step.LISTENERS, start);
        }
    }

    @Unique
    private static boolean dungeontrain$defers(Player player) {
        return PlayerFileWriter.defersPlayerFile(player instanceof ServerPlayer server && OwnerSave.isOwner(server));
    }
}
