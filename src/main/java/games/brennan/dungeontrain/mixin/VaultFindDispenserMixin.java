package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.loot.VaultFindFates;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DispenserBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Tells {@link VaultFindFates} when a dispenser used up a spawn egg. */
@Mixin(DispenserBlock.class)
public abstract class VaultFindDispenserMixin {

    @WrapOperation(method = "dispenseFrom", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/core/dispenser/DispenseItemBehavior;dispense(Lnet/minecraft/core/dispenser/BlockSource;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack dungeontrain$findDispensed(DispenseItemBehavior behavior, BlockSource source, ItemStack stack,
                                                 Operation<ItemStack> original) {
        ItemStack before = stack.copy();
        ItemStack after = original.call(behavior, source, stack);
        VaultFindFates.onDispensed(source.level(), before, after);
        return after;
    }
}
