package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.provenance.HackSweep;
import games.brennan.dungeontrain.ship.PlotWorldPositions;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Checks every item that enters or leaves a hopper ({@link HackSweep#checkPassing}). Leaving is checked too, on
 * the stack still inside, for items that were in the hopper before they could be checked on the way in.
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperPassingItemMixin {

    @Inject(method = "setItem", at = @At("HEAD"))
    private void dungeontrain$checkEntering(int slot, ItemStack stack, CallbackInfo ci) {
        dungeontrain$check(stack);
    }

    @Inject(method = "removeItem", at = @At("HEAD"))
    private void dungeontrain$checkLeaving(int slot, int count, CallbackInfoReturnable<ItemStack> cir) {
        HopperBlockEntity hopper = (HopperBlockEntity) (Object) this;
        if (dungeontrain$check(hopper.getItem(slot))) hopper.setChanged();
    }

    @Unique
    private boolean dungeontrain$check(ItemStack stack) {
        HopperBlockEntity hopper = (HopperBlockEntity) (Object) this;
        return HackSweep.checkPassing(hopper.getLevel(),
            () -> PlotWorldPositions.worldCenter(hopper.getLevel(), hopper.getBlockPos()), stack);
    }
}
