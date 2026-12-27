package games.brennan.dungeontrain.mixin.tradeeverything;

import games.brennan.dungeontrain.compat.DirectEmeraldPayout;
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
 * Pays emeralds outright when the villager would buy the quoted goods straight back
 * ({@link DirectEmeraldPayout}). The slot, the held-item preview and the cycling icons all quote
 * through {@code quote}, so they agree.
 */
@Mixin(value = OfferQuoter.class, remap = false)
public abstract class OfferQuoterDirectEmeraldMixin {

    @Inject(method = "quote", at = @At("RETURN"), cancellable = true)
    private static void dungeontrain$payDirectly(AbstractVillager villager, ItemStack input, MerchantOffers offers,
                                                 CallbackInfoReturnable<Optional<MerchantOffer>> cir) {
        Optional<MerchantOffer> quoted = cir.getReturnValue();
        if (quoted == null || quoted.isEmpty()) return;
        MerchantOffer direct = DirectEmeraldPayout.apply(quoted.get(), offers);
        if (direct != quoted.get()) cir.setReturnValue(Optional.of(direct));
    }
}
