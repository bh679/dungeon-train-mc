package games.brennan.dungeontrain.mixin.client.nemo;

import games.brennan.dungeontrain.client.VisibleSlots;
import net.minecraft.core.NonNullList;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;

/**
 * Nemo's Inventory Sorting's chest search paints over every slot in the menu, shown or not, so typing in it drew
 * a grey square for each locked or closed backpack slot beside the chest. Leaves hidden slots out of its result.
 * {@code require = 0}: a Nemo build that changes this keeps its search as shipped.
 */
@Pseudo
@Mixin(targets = "com.nemonotfound.nemos.inventory.sorting.client.gui.components.ContainerFilterBox", remap = false)
public abstract class NemoSearchSkipsHiddenSlotsMixin {

    @Inject(method = "filterSlots", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private void dungeontrain$skipHiddenSlots(NonNullList<Slot> slots, String filter,
                                              CallbackInfoReturnable<Map<Boolean, List<Slot>>> cir) {
        cir.setReturnValue(VisibleSlots.only(cir.getReturnValue()));
    }
}
