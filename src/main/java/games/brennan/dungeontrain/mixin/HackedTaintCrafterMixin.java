package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import games.brennan.dungeontrain.provenance.HackedItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * {@link HackedTaintCraftingMixin} for the Crafter block: its result is assembled from the block's own grid
 * and dispensed, never passing through a crafting menu, so the flag is carried here, on the assembled stack.
 */
@Mixin(CrafterBlock.class)
public abstract class HackedTaintCrafterMixin {

    @ModifyExpressionValue(method = "dispenseFrom",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/crafting/CraftingRecipe;assemble(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack dungeontrain$taintCrafterResult(ItemStack result, BlockState state, ServerLevel level, BlockPos pos) {
        if (result != null && !result.isEmpty() && level.getBlockEntity(pos) instanceof CrafterBlockEntity crafter) {
            HackedItem.taint(result, crafter.getItems());
        }
        return result;
    }
}
