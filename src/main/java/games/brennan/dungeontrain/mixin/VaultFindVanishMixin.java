package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.loot.VaultFindFates;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Tells {@link VaultFindFates} whose item vanished with its curse when they died. */
@Mixin(Player.class)
public abstract class VaultFindVanishMixin {

    @WrapOperation(method = "destroyVanishingCursedItems", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/player/Inventory;removeItemNoUpdate(I)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack dungeontrain$findVanished(Inventory inventory, int slot, Operation<ItemStack> original) {
        ItemStack gone = original.call(inventory, slot);
        VaultFindFates.onBroken((Player) (Object) this, gone);
        return gone;
    }
}
