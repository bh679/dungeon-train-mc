package games.brennan.dungeontrain.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Registers a block entity's model data as soon as the client has the block entity, so the first mesh
 * built from its chunk already has it. Without this, Fast Paintings' block paintings on the train were
 * drawn without their master cell: a 1x2 showed its bottom half, a 1x1 nothing at all.
 *
 * <p>NeoForge asks for the data from {@code BlockEntity.onLoad}, which waits for the next client tick, and
 * does not mark the section for a rebuild afterwards. Sable marks a carriage's sections dirty while the
 * chunk packet is still being handled, so any frame drawn before that tick meshes the carriage with no
 * model data, and nothing meshes it again. Only the master cell relies on that data; the other cells read
 * the master's block entity directly.</p>
 *
 * <p>The request only notes the position. The data itself is read when a mesh is built, by which time the
 * packet's tag has been loaded into the block entity. {@code onLoad} still makes its own request later, as
 * before. Client thread and live level only: {@code ModelDataManager} refuses any other.</p>
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkModelDataMixin {

    @Shadow @Final Level level;

    @Inject(method = "addAndRegisterBlockEntity", at = @At("TAIL"))
    private void dungeontrain$requestModelDataNow(BlockEntity blockEntity, CallbackInfo ci) {
        if (!level.isClientSide) return;
        Minecraft mc = Minecraft.getInstance();
        if (level != mc.level || !mc.isSameThread() || blockEntity.isRemoved()) return;
        blockEntity.requestModelDataUpdate();
    }
}
