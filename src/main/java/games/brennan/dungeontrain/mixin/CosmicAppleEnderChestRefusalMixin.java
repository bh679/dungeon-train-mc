package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.item.CosmicAppleEnderChestRefusal;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Watches server-side menu clicks for an attempt to put a Cosmic Apple in an Ender Chest slot and has
 * {@link CosmicAppleEnderChestRefusal} say why it didn't go in. Observes only: the refusal is
 * {@link EnderChestSlotCosmicAppleMixin}.
 */
@Mixin(AbstractContainerMenu.class)
public abstract class CosmicAppleEnderChestRefusalMixin {

    @Inject(method = "clicked", at = @At("HEAD"))
    private void dungeontrain$sayWhyNotInEnderChest(int slotId, int button, ClickType clickType, Player player,
                                                    CallbackInfo ci) {
        if (player instanceof ServerPlayer sp) {
            CosmicAppleEnderChestRefusal.onClick((AbstractContainerMenu) (Object) this, slotId, button, clickType, sp);
        }
    }
}
