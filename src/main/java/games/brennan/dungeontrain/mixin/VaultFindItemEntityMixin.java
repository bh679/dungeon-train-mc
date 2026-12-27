package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.loot.VaultFindFates;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tells {@link VaultFindFates} what destroyed a dropped item, while the item is still in the entity. */
@Mixin(ItemEntity.class)
public abstract class VaultFindItemEntityMixin {

    @Inject(method = "hurt", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/ItemStack;onDestroyed(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/damagesource/DamageSource;)V"))
    private void dungeontrain$findDestroyed(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        VaultFindFates.onItemDestroyed((ItemEntity) (Object) this, source);
    }
}
