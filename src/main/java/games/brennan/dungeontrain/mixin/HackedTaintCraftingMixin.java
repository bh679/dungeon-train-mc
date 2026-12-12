package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import games.brennan.dungeontrain.provenance.HackedItem;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * A hacked item's flag carries into a crafting result made from it ({@link HackedItem#taint}): a
 * repair of two hacked tools builds a fresh stack, and copy recipes are new stacks too. Runs on the
 * result before it is set and sent, for the crafting table and the inventory's 2x2 grid alike.
 */
@Mixin(CraftingMenu.class)
public abstract class HackedTaintCraftingMixin {

    @ModifyArg(method = "slotChangedCraftingGrid",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/ResultContainer;setItem(ILnet/minecraft/world/item/ItemStack;)V"),
        index = 1)
    private static ItemStack dungeontrain$taintResult(ItemStack result,
                                                      @Local(argsOnly = true) CraftingContainer craftSlots) {
        if (!result.isEmpty()) HackedItem.taint(result, craftSlots.getItems());
        return result;
    }
}
