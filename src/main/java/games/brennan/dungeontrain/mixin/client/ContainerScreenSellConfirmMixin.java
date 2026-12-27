package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.trade.RenamedSellPrompt;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The trade screen's half of {@link RenamedSellPrompt} that lives on {@code AbstractContainerScreen}
 * (these methods are declared there, not on {@code MerchantScreen}): taking the trade result with a
 * renamed item in the payment is held back and asks first, whatever the click (plain, shift, number
 * key, Q); while asking, mouse releases do nothing and keys go to the prompt.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class ContainerScreenSellConfirmMixin {

    @Inject(method = "slotClicked", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$askBeforeSelling(Slot slot, int slotId, int button, ClickType type, CallbackInfo ci) {
        if (!((Object) this instanceof MerchantScreen screen)) return;
        if (RenamedSellPrompt.intercept(screen, slot, slotId, button, type)) ci.cancel();
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$promptRelease(double x, double y, int button, CallbackInfoReturnable<Boolean> cir) {
        if (RenamedSellPrompt.on(this) != null) cir.setReturnValue(true);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$promptKey(int keyCode, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        RenamedSellPrompt p = RenamedSellPrompt.on(this);
        if (p != null) cir.setReturnValue(p.keyPressed(keyCode, scanCode));
    }
}
