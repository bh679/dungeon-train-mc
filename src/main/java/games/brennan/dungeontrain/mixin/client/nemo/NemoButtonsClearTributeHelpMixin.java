package games.brennan.dungeontrain.mixin.client.nemo;

import games.brennan.dungeontrain.client.TributeChestHelpEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * On the Tribute Chest screen, closes Nemo's Inventory Sorting's five title-row buttons up to make room for
 * the "?" at the end of the row, which covered Sort Z-A ({@link TributeChestHelpEvents#nemoX}). Hooks in where
 * Dungeon Perks' {@code NemoButtonsClearBrewMixin} does, for the same reason: Nemo places each button again every frame.
 * {@code require = 0}: a Nemo build that changes this keeps its buttons as shipped.
 */
@Pseudo
@Mixin(targets = "com.nemonotfound.nemos.inventory.sorting.client.gui.components.AbstractSortButton", remap = false)
public abstract class NemoButtonsClearTributeHelpMixin {

    @Inject(method = "renderWidget",
            at = @At(value = "INVOKE", target = "isHovered()Z", remap = false),
            require = 0, remap = false)
    private void dungeontrain$clearTributeHelp(GuiGraphics graphics, int mouseX, int mouseY, float partialTick,
                                               CallbackInfo ci) {
        AbstractWidget self = (AbstractWidget) (Object) this;
        self.setX(TributeChestHelpEvents.nemoX(Minecraft.getInstance().screen, getClass().getSimpleName(),
            self.getX(), self.getY()));
    }
}
