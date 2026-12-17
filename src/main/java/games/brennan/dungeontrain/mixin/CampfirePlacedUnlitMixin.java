package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.event.SoulCampfirePlacement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Soul campfires placed by players start unlit, while that rule is on (see {@link SoulCampfirePlacement}). Done where the state is
 * chosen, on both sides, so the fire never shows or heals for a moment before going out.
 */
@Mixin(CampfireBlock.class)
public abstract class CampfirePlacedUnlitMixin {

    @Inject(method = "getStateForPlacement", at = @At("RETURN"), cancellable = true)
    private void dungeontrain$placeSoulCampfireUnlit(BlockPlaceContext context, CallbackInfoReturnable<BlockState> cir) {
        if (!SoulCampfirePlacement.STARTS_UNLIT) return;
        BlockState vanilla = cir.getReturnValue();
        if (vanilla == null) return;
        Player player = context.getPlayer();
        cir.setReturnValue(SoulCampfirePlacement.placedState(vanilla, player != null && !player.isCreative()));
    }
}
