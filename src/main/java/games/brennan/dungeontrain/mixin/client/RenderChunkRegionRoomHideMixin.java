package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.portal.ClientPortalRoomHide;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * What the vanilla chunk mesher reads in a hidden dimensional room: the land beside it. See
 * {@link ClientPortalRoomHide}; Sodium's half is {@code mixin.client.sodium.LevelSliceRoomHideMixin}.
 */
@Mixin(RenderChunkRegion.class)
public abstract class RenderChunkRegionRoomHideMixin implements BlockAndTintGetter {

    @Inject(method = "getBlockState", at = @At("RETURN"), cancellable = true)
    private void dungeontrain$landForHiddenRoom(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        BlockState actual = cir.getReturnValue();
        BlockState drawn = ClientPortalRoomHide.stateFor(actual, pos.getX(), pos.getY(), pos.getZ());
        if (drawn != actual) cir.setReturnValue(drawn);
    }

    @Inject(method = "getFluidState", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$fluidForHiddenRoom(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        if (!ClientPortalRoomHide.hides(pos.getX(), pos.getY(), pos.getZ())) return;
        cir.setReturnValue(this.getBlockState(pos).getFluidState());
    }

    @Override
    public int getBrightness(LightLayer layer, BlockPos pos) {
        return ClientPortalRoomHide.lightFor(BlockAndTintGetter.super.getBrightness(layer, pos), layer,
            pos.getX(), pos.getY(), pos.getZ());
    }
}
