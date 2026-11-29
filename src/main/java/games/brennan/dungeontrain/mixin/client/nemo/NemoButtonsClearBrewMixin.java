package games.brennan.dungeontrain.mixin.client.nemo;

import games.brennan.dungeontrain.client.perks.PocketBrewButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Nemo's Inventory Sorting puts its Drop All button at x 127, y 65 of the survival inventory, right under
 * Standless Brewing's Brew button ({@link PocketBrewButton}), which drew over it and the left edge of Sort
 * A-Z. While the Brew button shows, this lays the three out evenly right of it: the two sort buttons in a row,
 * Drop All just above the first.
 *
 * <p>Nemo places each button again at the top of every {@code renderWidget}, so the move happens there,
 * after Nemo's placement and before it draws; clicks then land where the button is drawn. A button away from
 * Nemo's own spot (another Nemo config, a chest screen) is left alone. {@code require = 0}:
 * a Nemo build that changes this keeps its buttons as shipped. Gated on Nemo by {@code NemoMixinPlugin}.</p>
 */
@Pseudo
@Mixin(targets = "com.nemonotfound.nemos.inventory.sorting.client.gui.components.AbstractSortButton", remap = false)
public abstract class NemoButtonsClearBrewMixin {

    private static final String PACKAGE = "com.nemonotfound.nemos.inventory.sorting.client.gui.components.";

    @Inject(method = "renderWidget",
            at = @At(value = "INVOKE", target = "isHovered()Z", remap = false),
            require = 0, remap = false)
    private void dungeontrain$clearBrewButton(GuiGraphics graphics, int mouseX, int mouseY, float partialTick,
                                              CallbackInfo ci) {
        PocketBrewButton.NemoButton kind = switch (getClass().getName().replace(PACKAGE, "")) {
            case "DropAllButton" -> PocketBrewButton.NemoButton.DROP_ALL;
            case "SortAlphabeticallyButton" -> PocketBrewButton.NemoButton.SORT;
            case "SortAlphabeticallyDescendingButton" -> PocketBrewButton.NemoButton.SORT_DESC;
            default -> null;
        };
        if (kind == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof InventoryScreen screen)) return;
        AbstractWidget self = (AbstractWidget) (Object) this;
        int[] spot = PocketBrewButton.nemoSpot(screen, mc.player, kind, self.getX(), self.getY());
        if (spot != null) self.setPosition(spot[0], spot[1]);
    }
}
