package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.trader.RenamedItems;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks an anvil result with the player who typed its new name ({@link RenamedItems}). Runs on both
 * sides on every result update, so the preview and the item taken carry the same mark.
 */
@Mixin(AnvilMenu.class)
public abstract class AnvilRenamedByMixin extends ItemCombinerMenu {

    private AnvilRenamedByMixin() {
        super(null, 0, null, null);
    }

    @Inject(method = "createResult", at = @At("RETURN"))
    private void dungeontrain$markRenamer(CallbackInfo ci) {
        ItemStack result = this.resultSlots.getItem(0);
        if (result.isEmpty()) return;
        RenamedItems.markAnvilResult(result, this.inputSlots.getItem(0), this.player.getUUID());
    }
}
