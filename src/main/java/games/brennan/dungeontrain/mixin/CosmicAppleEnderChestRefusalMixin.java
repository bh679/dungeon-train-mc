package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.item.CosmicAppleEnderChestRefusal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Watches menu clicks for an attempt to put a Cosmic Apple in an Ender Chest slot and has
 * {@link CosmicAppleEnderChestRefusal} say why it didn't go in. The refusal is mostly
 * Dungeon Perks' {@code EnderChestSlotCosmicAppleMixin}; the one path that skips it, an apple clicked onto a bundle
 * already in the Ender Chest, is cancelled here (on the server, which re-syncs the client's slots).
 */
@Mixin(AbstractContainerMenu.class)
public abstract class CosmicAppleEnderChestRefusalMixin {

    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$sayWhyNotInEnderChest(int slotId, int button, ClickType clickType, Player player,
                                                    CallbackInfo ci) {
        AbstractContainerMenu menu = (AbstractContainerMenu) (Object) this;
        CosmicAppleEnderChestRefusal.onClick(menu, slotId, button, clickType, player);
        games.brennan.dungeontrain.item.CosmicAppleDriftNotice.onClick(menu, slotId, button, clickType, player);
        if (CosmicAppleEnderChestRefusal.blocksStuffing(menu, slotId, clickType)) {
            ci.cancel();
        }
    }
}
