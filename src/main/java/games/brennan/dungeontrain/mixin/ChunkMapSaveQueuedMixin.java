package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.world.WorldStorageSave;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tells {@link WorldStorageSave} each time a chunk write is queued, whoever asked for it. A queued chunk no
 * longer counts as changed while its bytes may still be on their way to the disk, so a block with an open
 * screen in it has to be waited for by the next player save all the same.
 *
 * <p>Required on purpose (no {@code require = 0}): missed, that save would skip the wait and an item could
 * be on disk twice. Observes only.</p>
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapSaveQueuedMixin {

    @Shadow @Final ServerLevel level;

    @Inject(method = "save", at = @At("RETURN"))
    private void dungeontrain$noteQueuedWrite(ChunkAccess chunk, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) WorldStorageSave.chunkQueued(this.level, chunk.getPos());
    }
}
