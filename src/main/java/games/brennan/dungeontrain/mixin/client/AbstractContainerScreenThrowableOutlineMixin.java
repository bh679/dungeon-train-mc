package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.perks.ThrowableOutline;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The Throwables outline in inventory slots, drawn first so the item sits on top ({@link ThrowableOutline}). */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenThrowableOutlineMixin {

    @Inject(method = "renderSlot", at = @At("HEAD"))
    private void dungeontrain$outlineThrowable(GuiGraphics g, Slot slot, CallbackInfo ci) {
        ThrowableOutline.draw(g, slot.getItem(), slot.x, slot.y);
    }
}
