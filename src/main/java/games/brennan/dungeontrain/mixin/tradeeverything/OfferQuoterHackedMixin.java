package games.brennan.dungeontrain.mixin.tradeeverything;

import games.brennan.dungeontrain.market.HackedTradeCheck;
import games.brennan.tradeeverything.trade.OfferQuoter;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * Villagers follow the market's rule ({@link HackedTradeCheck}) on what they buy.
 *
 * <p>A price can't say no: Trade Everything lifts a value of 0 to its smallest payout, and an empty one falls
 * through to its other prices. Every quote goes through {@code quote}, so no offer here means no trade, and
 * the slot keeps its normal "Trade Anything" row.</p>
 */
@Mixin(value = OfferQuoter.class, remap = false)
public abstract class OfferQuoterHackedMixin {

    @Inject(method = "quote", at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$refuse(AbstractVillager villager, ItemStack input, MerchantOffers offers,
                                            CallbackInfoReturnable<Optional<MerchantOffer>> cir) {
        if (HackedTradeCheck.holdsUnverifiedHack(input)) cir.setReturnValue(Optional.empty());
    }
}
