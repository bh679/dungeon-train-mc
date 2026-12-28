package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.event.FlowerTributeEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PlaceOnWaterBlockItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tells {@link FlowerTributeEvents} of a plant put on open water. NeoForge fires its place event from
 * {@code ItemStack.useOn}, and these items place from {@code use} instead, so no event ever comes. Watches only.
 */
@Mixin(PlaceOnWaterBlockItem.class)
public abstract class WaterPlantPlacedMixin {

    @Inject(method = "use", at = @At("RETURN"))
    private void dungeontrain$placedOnWater(Level level, Player player, InteractionHand hand,
                                            CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
        if (player instanceof ServerPlayer planter && cir.getReturnValue().getResult().consumesAction()) {
            FlowerTributeEvents.onPlacedOnWater(planter, ((BlockItem) (Object) this).getBlock());
        }
    }
}
