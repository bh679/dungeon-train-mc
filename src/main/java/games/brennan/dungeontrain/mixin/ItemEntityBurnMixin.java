package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.advancement.EmeraldAdvancements;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Counts emeralds a player threw into a fire, at the moment the dropped stack is destroyed: no event says
 * what destroyed an item. The rules are in {@link EmeraldAdvancements#onDestroyed}.
 */
@Mixin(ItemEntity.class)
public abstract class ItemEntityBurnMixin {

    @Inject(method = "hurt",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/item/ItemEntity;discard()V"))
    private void dungeontrain$countBurned(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        ItemEntity self = (ItemEntity) (Object) this;
        if (self.isRemoved()) return;
        if (self.getOwner() instanceof ServerPlayer thrower) {
            EmeraldAdvancements.onDestroyed(thrower, self.getItem(), source);
        }
    }
}
