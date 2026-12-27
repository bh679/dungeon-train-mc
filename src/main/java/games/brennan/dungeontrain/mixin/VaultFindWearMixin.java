package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.loot.VaultFindFates;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

/** Tells {@link VaultFindFates} whose mace or trident wore out, just before the stack is taken away. */
@Mixin(ItemStack.class)
public abstract class VaultFindWearMixin {

    @Inject(method = "hurtAndBreak(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"))
    private void dungeontrain$findWornOut(int damage, ServerLevel level, LivingEntity user, Consumer<Item> onBreak,
                                          CallbackInfo ci) {
        VaultFindFates.onBroken(user, (ItemStack) (Object) this);
    }
}
