package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.trade.RenamedSellPrompt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Draws {@link RenamedSellPrompt} over the trade screen and keeps the screen beneath still while it
 * is up: the screen draws with the mouse off screen (no hover, no tooltips) and gets no clicks,
 * drags or scrolls. The slot-click hold and the keys are in {@code ContainerScreenSellConfirmMixin}.
 */
@Mixin(MerchantScreen.class)
public abstract class MerchantScreenSellConfirmMixin {

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int dungeontrain$hideMouseX(int mouseX) {
        RenamedSellPrompt p = RenamedSellPrompt.on(this);
        if (p == null) return mouseX;
        p.trackMouse(mouseX, true);
        return -10_000;
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private int dungeontrain$hideMouseY(int mouseY) {
        RenamedSellPrompt p = RenamedSellPrompt.on(this);
        if (p == null) return mouseY;
        p.trackMouse(mouseY, false);
        return -10_000;
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void dungeontrain$drawPrompt(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        RenamedSellPrompt p = RenamedSellPrompt.on(this);
        if (p != null) p.render(g, partialTick);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$promptClick(double x, double y, int button, CallbackInfoReturnable<Boolean> cir) {
        RenamedSellPrompt p = RenamedSellPrompt.on(this);
        if (p != null) cir.setReturnValue(p.mouseClicked(x, y, button));
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$promptDrag(double x, double y, int button, double dx, double dy, CallbackInfoReturnable<Boolean> cir) {
        if (RenamedSellPrompt.on(this) != null) cir.setReturnValue(true);
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$promptScroll(double x, double y, double sx, double sy, CallbackInfoReturnable<Boolean> cir) {
        if (RenamedSellPrompt.on(this) != null) cir.setReturnValue(true);
    }
}
