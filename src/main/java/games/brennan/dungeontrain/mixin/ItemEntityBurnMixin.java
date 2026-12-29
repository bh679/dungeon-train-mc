package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.advancement.EmeraldAdvancements;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.item.ItemEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/**
 * Counts emeralds a player threw into a fire, at the moment the dropped stack is destroyed: no event says
 * what destroyed an item. The rules are in {@link EmeraldAdvancements#onDestroyed}.
 */
@Mixin(ItemEntity.class)
public abstract class ItemEntityBurnMixin {

    @Shadow @Nullable private UUID thrower;

    @Inject(method = "hurt",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/item/ItemEntity;discard()V"))
    private void dungeontrain$countBurned(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        ItemEntity self = (ItemEntity) (Object) this;
        if (self.isRemoved() || thrower == null || self.getServer() == null) return;
        // Not getOwner(): it finds players in this level only, and one on the death screen leaves the level.
        ServerPlayer player = self.getServer().getPlayerList().getPlayer(thrower);
        if (player != null) EmeraldAdvancements.onDestroyed(player, self.getItem(), source);
    }
}
