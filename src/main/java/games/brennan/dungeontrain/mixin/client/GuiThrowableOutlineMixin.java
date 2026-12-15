package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.perks.ThrowableOutline;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The Throwables outline in the hotbar and offhand slot, drawn first so the item sits on top ({@link ThrowableOutline}). */
@Mixin(Gui.class)
public abstract class GuiThrowableOutlineMixin {

    @Inject(method = "renderSlot", at = @At("HEAD"))
    private void dungeontrain$outlineThrowable(GuiGraphics g, int x, int y, DeltaTracker delta, Player player,
                                               ItemStack stack, int seed, CallbackInfo ci) {
        ThrowableOutline.draw(g, stack, x, y);
    }
}
