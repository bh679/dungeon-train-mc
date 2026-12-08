package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.provenance.HackedItem;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * A hacked item's flag carries into what the anvil or smithing table makes from it
 * ({@link HackedItem#taint}): vanilla's anvil copies only the left input, so a hacked book on the right
 * would otherwise give a clean-looking result. Runs on the result before the player can take it.
 */
@Mixin({AnvilMenu.class, SmithingMenu.class})
public abstract class HackedTaintCombinerMixin extends ItemCombinerMenu {

    private HackedTaintCombinerMixin() {
        super(null, 0, null, null);
    }

    @Inject(method = "createResult", at = @At("RETURN"))
    private void dungeontrain$taintResult(CallbackInfo ci) {
        ItemStack result = this.resultSlots.getItem(0);
        if (result.isEmpty()) return;
        List<ItemStack> inputs = new ArrayList<>();
        for (int i = 0; i < this.inputSlots.getContainerSize(); i++) inputs.add(this.inputSlots.getItem(i));
        HackedItem.taint(result, inputs);
    }
}
