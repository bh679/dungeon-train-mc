package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile;
import games.brennan.dungeontrain.ship.sable.SableFileCloser;
import games.brennan.dungeontrain.ship.sable.SableStorageSync;
import games.brennan.dungeontrain.ship.sable.SableWrites;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * An autosave's writes to Sable's storage files happen on a background thread.
 *
 * <p>With {@code DSYNC} gone ({@link SubLevelStorageFileNoDsyncMixin}) a write only goes to the OS cache,
 * but on a slow disk that call still blocked the server thread for seconds
 * ({@code FileDispatcherImpl.pwrite0} under {@code SubLevelRegionFile.trySave} and
 * {@code SubLevelStorage.attemptSaveSubLevel} in player stall dumps of 16 to 24 Dec 2026). The rule and
 * what a kill can lose are on {@link SableWrites}.</p>
 *
 * <ul>
 *   <li><b>Queued on an autosave:</b> the header write, the two data writes, and the delete of a
 *       sub-level's old external file.</li>
 *   <li><b>Wait for the whole queue, then run in place:</b> those same writes on any other save, and
 *       moving an external file into place (it is written to a temp file of its own first).</li>
 *   <li><b>Wait for that file's queued work, then run in place:</b> reading a sub-level, opening a
 *       storage file, the pad/truncate, {@code close()}, {@code delete()} and a real {@code flush()}.</li>
 * </ul>
 *
 * <p>Every handler is {@code require = 0} and none is trusted on its own:
 * {@link games.brennan.dungeontrain.ship.sable.SableWriteShape} checks the loaded Sable's storage file
 * against the list these handlers were written for, and nothing is queued unless it matches.
 * Bytecode-verified against {@code sable-2.0.6+mc1.21.1}. <b>Re-verify on any {@code sable_version}
 * bump</b> ({@code SableWriteShapeTest} fails until you do).</p>
 */
@Mixin(value = SubLevelStorageFile.class, remap = false)
public abstract class SubLevelStorageFileAsyncWriteMixin {

    @Shadow
    @Final
    private Path path;

    @WrapOperation(
        method = {"writeHeader", "write(ILjava/nio/ByteBuffer;)V"},
        require = 0,
        at = @At(value = "INVOKE", target = "Ljava/nio/channels/FileChannel;write(Ljava/nio/ByteBuffer;J)I")
    )
    private int dungeontrain$queueWrite(FileChannel channel, ByteBuffer source, long position,
                                        Operation<Integer> original) throws IOException {
        if (SableWrites.queueing()) {
            return SableWrites.queue(SableFileCloser.shared(), path.toString(), channel, source, position);
        }
        SableWrites.settleAll();
        SableWrites.devDelay();
        return original.call(channel, source, position);
    }

    /** Both callers ignore the answer. */
    @WrapOperation(
        method = {"write(ILjava/nio/ByteBuffer;)V", "clear"},
        require = 0,
        at = @At(value = "INVOKE", target = "Ljava/nio/file/Files;deleteIfExists(Ljava/nio/file/Path;)Z")
    )
    private boolean dungeontrain$queueDelete(Path external, Operation<Boolean> original) {
        // Queued under the storage file's own path, so waiting for that file waits for this too.
        if (SableWrites.queueing()
            && SableFileCloser.shared().submitWrite(path.toString(), 0, () -> Files.deleteIfExists(external))) {
            return false;
        }
        SableWrites.settleAll();
        return original.call(external);
    }

    @WrapOperation(
        method = "write(ILjava/nio/ByteBuffer;)V",
        require = 0,
        at = @At(value = "INVOKE",
            target = "Ljava/nio/file/Files;move(Ljava/nio/file/Path;Ljava/nio/file/Path;[Ljava/nio/file/CopyOption;)Ljava/nio/file/Path;")
    )
    private Path dungeontrain$settleBeforeMove(Path from, Path to, CopyOption[] options, Operation<Path> original) {
        SableWrites.settleAll();
        return original.call(from, to, options);
    }

    @ModifyArg(
        method = "<init>(Ljava/nio/file/Path;Ljava/nio/file/Path;I)V",
        require = 0,
        at = @At(value = "INVOKE",
            target = "Ljava/nio/channels/FileChannel;open(Ljava/nio/file/Path;[Ljava/nio/file/OpenOption;)Ljava/nio/channels/FileChannel;"),
        index = 0
    )
    private Path dungeontrain$settleBeforeOpen(Path opening) {
        // "path" is not set yet; this is the same path.
        SableWrites.settle(opening.toString());
        return opening;
    }

    @Inject(method = "getSubLevelDataInputStream", require = 0, at = @At("HEAD"))
    private void dungeontrain$settleBeforeRead(int index, CallbackInfoReturnable<DataInputStream> cir) {
        SableWrites.settle(path.toString());
    }

    /** On the queue's own thread (a background close) this returns at once. */
    @Inject(method = "padOrTruncateToFullSector", require = 0, at = @At("HEAD"))
    private void dungeontrain$settleBeforePad(CallbackInfo ci) {
        SableWrites.settle(path.toString());
    }

    @Inject(method = "close", require = 0, at = @At("HEAD"))
    private void dungeontrain$settleBeforeClose(CallbackInfo ci) {
        SableWrites.settle(path.toString());
    }

    @Inject(method = "delete", require = 0, at = @At("HEAD"))
    private void dungeontrain$settleBeforeDelete(CallbackInfo ci) {
        SableWrites.settle(path.toString());
    }

    /** An autosave's {@code flush()} syncs nothing, so it has nothing to wait for. */
    @Inject(method = "flush", require = 0, at = @At("HEAD"))
    private void dungeontrain$settleBeforeSync(CallbackInfo ci) {
        if (SableStorageSync.shouldForce()) SableWrites.settle(path.toString());
    }
}
