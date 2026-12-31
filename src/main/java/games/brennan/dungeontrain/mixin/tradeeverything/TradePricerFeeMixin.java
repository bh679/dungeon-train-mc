package games.brennan.dungeontrain.mixin.tradeeverything;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import games.brennan.dungeontrain.compat.VillagerFee;
import games.brennan.tradeeverything.trade.TradePricer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Takes a bigger cut on dearer items ({@link VillagerFee}).
 *
 * <p>These three methods read the value of the item being sold: two pick the currency (goods, emeralds
 * or emerald blocks) and {@code quote} works out the amount, so all of them must see the same number.
 * {@code quote} is the overload with the demand fraction, which the other one calls.</p>
 */
@Mixin(value = TradePricer.class, remap = false)
public abstract class TradePricerFeeMixin {

    @ModifyExpressionValue(
        method = {
            "payoutFor",
            "payoutForDemand",
            "quote(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/Item;ILgames/brennan/tradeeverything/config/TradeEverythingConfig;D)Ljava/util/Optional;"
        },
        at = @At(value = "INVOKE",
            target = "Lgames/brennan/tradeeverything/trade/ItemValuation;valueUnits(Lnet/minecraft/world/item/ItemStack;)I"),
        require = 3)
    private static int dungeontrain$biggerCutOnDearItems(int valueUnits) {
        return VillagerFee.countedUnits(valueUnits);
    }
}
