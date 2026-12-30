package games.brennan.dungeontrain.mixin.vista;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import games.brennan.dungeontrain.compat.vista.TvItems;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Shift-clicking a stack of TVs with a bare head wears one ({@link LivingEntityTvHeadMixin}) and leaves
 * the rest in their slot. Vanilla repeats a shift-click until nothing moves, so the second pass, with the
 * head now covered, sent the rest to the hotbar. An empty result ends that repeat; nothing else reads it.
 *
 * <p>Wraps the whole method, so it also sees the result when Edible Backpacks answers the click.</p>
 */
@Mixin(InventoryMenu.class)
public abstract class InventoryMenuTvHeadMixin {

    @WrapMethod(method = "quickMoveStack")
    private ItemStack dungeontrain$wearOneTv(Player player, int index, Operation<ItemStack> original) {
        boolean tv = TvItems.isTv(((InventoryMenu) (Object) this).getSlot(index).getItem());
        boolean headWasEmpty = player.getItemBySlot(EquipmentSlot.HEAD).isEmpty();
        ItemStack moved = original.call(player, index);
        boolean headNowFilled = !player.getItemBySlot(EquipmentSlot.HEAD).isEmpty();
        return TvItems.stopsAfterWearing(tv, headWasEmpty, headNowFilled) ? ItemStack.EMPTY : moved;
    }
}
