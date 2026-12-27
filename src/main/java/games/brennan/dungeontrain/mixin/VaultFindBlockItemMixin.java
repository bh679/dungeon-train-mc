package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.loot.VaultFindFates;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Tells {@link VaultFindFates} who placed a Heavy Core: the block does not keep its number. */
@Mixin(BlockItem.class)
public abstract class VaultFindBlockItemMixin {

    @WrapOperation(method = "place", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V"))
    private void dungeontrain$findPlaced(ItemStack stack, int count, LivingEntity user, Operation<Void> original) {
        VaultFindFates.onUsed(user, stack);
        original.call(stack, count, user);
    }
}
