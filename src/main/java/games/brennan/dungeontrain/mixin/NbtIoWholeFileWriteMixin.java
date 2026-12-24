package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.util.SaveFileOpenOptions;
import games.brennan.dungeontrain.util.WholeFileOutputStream;
import net.minecraft.nbt.NbtIo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.io.OutputStream;
import java.nio.file.OpenOption;
import java.nio.file.Path;

/**
 * Makes an NBT file the game saves wait for the disk once (once per 256 KB when larger), not once per 8 KB.
 *
 * <p>{@code NbtIo.writeCompressed(tag, path)} and {@code NbtIo.write(tag, path)} open the file with
 * {@code SYNC} and write through an 8 KB buffer. Player files, {@code level.dat}, saved data, and DT's own
 * chest and visit stores (and EnderChestPersistence's) all go through the first. Both keep vanilla's open,
 * its flags and its close; only the stream the encoder writes into is swapped for a
 * {@link WholeFileOutputStream}, which passes the bytes down in one write (one per 256 KB for a larger file). Why, and what stays
 * the same, is on that class.</p>
 *
 * <p>The open itself loses only its truncate, and only for a file that is empty or not there yet
 * ({@link SaveFileOpenOptions}): on Windows that truncate is one more wait for the disk.</p>
 *
 * <p>The two targets are the only {@code NbtIo} methods that take a {@code Path} to write (1.21.1).</p>
 */
@Mixin(NbtIo.class)
public abstract class NbtIoWholeFileWriteMixin {

    @ModifyArg(
        method = "writeCompressed(Lnet/minecraft/nbt/CompoundTag;Ljava/nio/file/Path;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/nbt/NbtIo;writeCompressed(Lnet/minecraft/nbt/CompoundTag;Ljava/io/OutputStream;)V"
        ),
        index = 1
    )
    private static OutputStream dungeontrain$compressedInOneWrite(OutputStream file) {
        return WholeFileOutputStream.wrap(file);
    }

    @ModifyArg(
        method = "write(Lnet/minecraft/nbt/CompoundTag;Ljava/nio/file/Path;)V",
        at = @At(value = "INVOKE", target = "Ljava/io/DataOutputStream;<init>(Ljava/io/OutputStream;)V"),
        index = 0
    )
    private static OutputStream dungeontrain$plainInOneWrite(OutputStream file) {
        return WholeFileOutputStream.wrap(file);
    }

    @ModifyArg(
        method = {
            "writeCompressed(Lnet/minecraft/nbt/CompoundTag;Ljava/nio/file/Path;)V",
            "write(Lnet/minecraft/nbt/CompoundTag;Ljava/nio/file/Path;)V"
        },
        at = @At(
            value = "INVOKE",
            target = "Ljava/nio/file/Files;newOutputStream(Ljava/nio/file/Path;[Ljava/nio/file/OpenOption;)Ljava/io/OutputStream;"
        ),
        index = 1
    )
    private static OpenOption[] dungeontrain$noTruncateOfEmptyFile(Path file, OpenOption[] options) {
        return SaveFileOpenOptions.forWrite(file, options);
    }
}
