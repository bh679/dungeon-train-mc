package games.brennan.dungeontrain.mixin.client.sodium;

import games.brennan.dungeontrain.client.portal.ClientPortalRoomHide;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * What Sodium's chunk mesher reads in a hidden dimensional room: the land beside it. The counterpart of
 * {@code RenderChunkRegionRoomHideMixin}; see {@link ClientPortalRoomHide}. Sodium's other readers
 * ({@code getBlockState(BlockPos)}, {@code getFluidState}) go through the one hooked here.
 */
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.LevelSlice", remap = false)
public abstract class LevelSliceRoomHideMixin {

    @Inject(method = "getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("RETURN"),
        cancellable = true, remap = false)
    private void dungeontrain$landForHiddenRoom(int x, int y, int z, CallbackInfoReturnable<BlockState> cir) {
        BlockState actual = cir.getReturnValue();
        BlockState drawn = ClientPortalRoomHide.stateFor(actual, x, y, z);
        if (drawn != actual) cir.setReturnValue(drawn);
    }

    @Inject(method = "getBrightness", at = @At("RETURN"), cancellable = true, remap = false)
    private void dungeontrain$lightForHiddenRoom(LightLayer layer, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        int actual = cir.getReturnValue();
        int drawn = ClientPortalRoomHide.lightFor(actual, layer, pos.getX(), pos.getY(), pos.getZ());
        if (drawn != actual) cir.setReturnValue(drawn);
    }
}
