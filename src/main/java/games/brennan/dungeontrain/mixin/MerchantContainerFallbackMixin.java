package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.trader.TradeFallback;
import net.minecraft.world.inventory.MerchantContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** When the clicked trade can't use what is in the boxes, looks through every trade instead ({@link TradeFallback}). */
@Mixin(MerchantContainer.class)
public abstract class MerchantContainerFallbackMixin {

    /** Both lookups: the boxes as they are, then swapped. */
    @WrapOperation(method = "updateSellItem", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/trading/MerchantOffers;getRecipeFor(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;I)Lnet/minecraft/world/item/trading/MerchantOffer;"))
    private MerchantOffer dungeontrain$matchAnyTrade(MerchantOffers offers, ItemStack first, ItemStack second,
                                                     int selected, Operation<MerchantOffer> original) {
        MerchantOffer offer = original.call(offers, first, second, selected);
        if (offer != null || !TradeFallback.applies(offers, first, second, selected)) return offer;
        return original.call(offers, first, second, 0);
    }
}
