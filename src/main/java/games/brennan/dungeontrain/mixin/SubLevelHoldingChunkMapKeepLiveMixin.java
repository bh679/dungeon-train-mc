package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import net.minecraft.world.level.ChunkPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps a chunk's holding record in memory when a save has just filed a live sub-level in it.
 *
 * <p><b>The bug this closes</b> ("Failed to load sub-level", {@code Plot already exists}). A chunk
 * whose terrain unloaded waits in {@code queuedUnloads}, and {@code saveAll} drops every waiting
 * chunk's record at its end. A carriage group woken from holding can jump into such a chunk. If a
 * save runs before that chunk loads again, the save files the live group there and then drops the
 * record. The next read of the chunk comes from disk, which lists the group as held, and Sable
 * tries to load a second copy of it.</p>
 *
 * <p>{@code saveAll} already calls {@code markKeepLoaded()} on that chunk, but the drop at the end
 * does not look at the flag. {@code processLoad} pairs the flag with taking the chunk off
 * {@code queuedUnloads}; this adds the missing half here. Once the group has moved on, an empty
 * record is queued and dropped by the next save as usual.</p>
 *
 * <p>Bytecode-verified against {@code sable-2.0.6+mc1.21.1}: {@code saveAll} makes this call once.
 * Pinned by {@code SableKeepLiveChunkTargetsTest}. <b>Re-verify on any {@code sable_version}
 * bump.</b> Left {@code required}: a silent no-op would bring the second copies back.
 * {@code remap = false}: Sable's own names.</p>
 */
@Mixin(value = SubLevelHoldingChunkMap.class, remap = false)
public abstract class SubLevelHoldingChunkMapKeepLiveMixin {

    @Unique
    private static final Logger DUNGEONTRAIN$KEEP_LOGGER = LoggerFactory.getLogger("DungeonTrain/SableSave");

    @Shadow
    @Final
    private ObjectSet<ChunkPos> queuedUnloads;

    @WrapOperation(method = "saveAll", at = @At(value = "INVOKE",
        target = "Ldev/ryanhcode/sable/sublevel/storage/holding/SubLevelHoldingChunk;markKeepLoaded()V"))
    private void dungeontrain$keepRecordOfLiveSubLevel(SubLevelHoldingChunk chunk, Operation<Void> original) {
        original.call(chunk);
        if (queuedUnloads.remove(chunk.getChunkPos())) {
            DUNGEONTRAIN$KEEP_LOGGER.debug("[DT-SableSave] kept the record of chunk {}: a live sub-level was just saved there",
                chunk.getChunkPos());
        }
    }
}
