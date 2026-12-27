package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.loot.VaultFindFates;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Tells {@link VaultFindFates} who used a spawn egg: on a block or spawner, on water, or on a mob for its young. */
@Mixin(SpawnEggItem.class)
public abstract class VaultFindSpawnEggMixin {

    @WrapOperation(method = "useOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"))
    private void dungeontrain$findUsedOnBlock(ItemStack stack, int count, Operation<Void> original, UseOnContext context) {
        VaultFindFates.onUsed(context.getPlayer(), stack);
        original.call(stack, count);
    }

    @WrapOperation(method = {"use", "spawnOffspringFromSpawnEgg"}, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V"))
    private void dungeontrain$findUsed(ItemStack stack, int count, LivingEntity user, Operation<Void> original) {
        VaultFindFates.onUsed(user, stack);
        original.call(stack, count, user);
    }
}
