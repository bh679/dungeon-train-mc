package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.provenance.HackSweep;
import net.minecraft.world.entity.vehicle.AbstractMinecartContainer;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@link HopperPassingItemMixin} for a minecart with a hopper. Its slots live in the class it shares with the
 * minecart with a chest, which is left alone.
 */
@Mixin(AbstractMinecartContainer.class)
public abstract class MinecartHopperPassingItemMixin {

    @Inject(method = "setItem", at = @At("HEAD"))
    private void dungeontrain$checkEntering(int slot, ItemStack stack, CallbackInfo ci) {
        dungeontrain$check(stack);
    }

    @Inject(method = "removeItem", at = @At("HEAD"))
    private void dungeontrain$checkLeaving(int slot, int count, CallbackInfoReturnable<ItemStack> cir) {
        if ((Object) this instanceof MinecartHopper cart) dungeontrain$check(cart.getItem(slot));
    }

    @Unique
    private void dungeontrain$check(ItemStack stack) {
        if ((Object) this instanceof MinecartHopper cart) HackSweep.checkPassing(cart.level(), cart::position, stack);
    }
}
