package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.inventory.AnvilMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Repairing an item with its material (diamonds on a diamond pickaxe) doesn't make later anvil jobs
 * dearer, the way vanilla already treats a plain rename. Combining two items or adding an enchanted
 * book still does. The item keeps whatever penalty it had, and the repair itself still costs levels.
 *
 * <p>{@code repairItemCountCost} tells the two apart: {@code createResult} resets it to 0, then counts
 * materials only when repairing with one, a branch that can't also add enchantments.</p>
 *
 * <p>{@code require = 0}: if the call site moves, anvils go back to vanilla prices instead of the game
 * failing to start. {@code /dungeontrain debug hack-check} reports it.</p>
 */
@Mixin(AnvilMenu.class)
public abstract class AnvilMaterialRepairCostMixin {

    @Shadow public int repairItemCountCost;

    @WrapOperation(require = 0, method = "createResult", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/inventory/AnvilMenu;calculateIncreasedRepairCost(I)I"))
    private int dungeontrain$materialRepairKeepsCost(int oldRepairCost, Operation<Integer> original) {
        return this.repairItemCountCost > 0 ? oldRepairCost : original.call(oldRepairCost);
    }
}
