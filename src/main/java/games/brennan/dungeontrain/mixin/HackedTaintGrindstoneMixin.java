package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.provenance.HackedItem;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * A hacked item's flag carries through the grindstone ({@link HackedItem#taint}): merging two items
 * keeps only the top one's data, so a hacked bottom item would otherwise come out clean.
 */
@Mixin(GrindstoneMenu.class)
public abstract class HackedTaintGrindstoneMixin {

    @Shadow @Final Container repairSlots;
    @Shadow @Final private Container resultSlots;

    @Inject(method = "createResult", at = @At("RETURN"))
    private void dungeontrain$taintResult(CallbackInfo ci) {
        ItemStack result = resultSlots.getItem(0);
        if (result.isEmpty()) return;
        HackedItem.taint(result, List.of(repairSlots.getItem(0), repairSlots.getItem(1)));
    }
}
