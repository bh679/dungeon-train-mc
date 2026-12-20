package games.brennan.dungeontrain.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.client.dungeonchest.TributeStashScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vanilla closes every container screen while the player is dead. {@link TributeStashScreen} is asked from the
 * death screen, so it alone stays open.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class StashScreenWhileDeadMixin {

    @WrapOperation(method = "tick()V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isAlive()Z"))
    private boolean dungeontrain$stashWhileDead(LocalPlayer player, Operation<Boolean> original) {
        return (Object) this instanceof TributeStashScreen || original.call(player);
    }

    @WrapOperation(method = "tick()V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isRemoved()Z"))
    private boolean dungeontrain$stashOnceRemoved(LocalPlayer player, Operation<Boolean> original) {
        return !((Object) this instanceof TributeStashScreen) && original.call(player);
    }
}
