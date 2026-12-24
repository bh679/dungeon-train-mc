package games.brennan.dungeontrain.mixin;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.trader.WanderingTraderBandGate;
import games.brennan.dungeontrain.trader.WanderingTraderStock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.trading.MerchantOffer;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

/**
 * Tops a wandering trader's list with its one Dungeon Train item ({@link WanderingTraderStock}). NeoForge's
 * {@code WandererTradesEvent} only adds to the pools vanilla rolls from, which can't promise an offer on
 * every trader. {@code updateTrades} runs once, when the trader's stock is first generated; saved offers
 * load without it, so a reload never adds a second.
 *
 * <p>It also hands {@code updateTrades} its generic and rare pools gated by {@link WanderingTraderBandGate},
 * so a trader only sells blocks from bands the train has reached where it stands.</p>
 *
 * <p>Each time the trades are opened, a Live Eye on offer is sold out if someone has one by then.</p>
 */
@Mixin(WanderingTrader.class)
public abstract class WanderingTraderStockMixin {

    @Unique
    private static final Logger dungeontrain$LOGGER = LogUtils.getLogger();

    @ModifyVariable(method = "updateTrades", at = @At("STORE"), ordinal = 0)
    private VillagerTrades.ItemListing[] dungeontrain$gateGenericPool(VillagerTrades.ItemListing[] pool) {
        Predicate<MerchantOffer> allowed = dungeontrain$bandFilter();
        return allowed == null ? pool : WanderingTraderBandGate.gateGeneric(pool, allowed);
    }

    @ModifyVariable(method = "updateTrades", at = @At("STORE"), ordinal = 1)
    private VillagerTrades.ItemListing[] dungeontrain$gateRarePool(VillagerTrades.ItemListing[] pool) {
        Predicate<MerchantOffer> allowed = dungeontrain$bandFilter();
        return allowed == null ? pool : WanderingTraderBandGate.gateRare(pool, allowed);
    }

    /** The band filter for this trader, or {@code null} (vanilla pools) when it can't be worked out. */
    @Unique
    private Predicate<MerchantOffer> dungeontrain$bandFilter() {
        try {
            return WanderingTraderBandGate.offerFilter(WanderingTraderBandGate.reachedAt((WanderingTrader) (Object) this));
        } catch (RuntimeException e) {
            dungeontrain$LOGGER.warn("[DungeonTrain] wandering trader band gate failed; ungated pools", e);
            return null;
        }
    }

    @Inject(method = "updateTrades", at = @At("TAIL"))
    private void dungeontrain$stockDungeonTrainItem(CallbackInfo ci) {
        WanderingTrader self = (WanderingTrader) (Object) this;
        try {
            MinecraftServer server = self.getServer();
            boolean liveEyeTaken = server != null && WanderingTraderStock.isLiveEyeTaken(server);
            WanderingTraderStock.createOffer(self.getRandom(), liveEyeTaken)
                .ifPresent(offer -> self.getOffers().add(0, offer));
        } catch (RuntimeException e) {
            // Vanilla stock only — never propagate into getOffers, which opens the trade screen.
            dungeontrain$LOGGER.warn("[DungeonTrain] wandering trader stock failed; vanilla trades only", e);
        }
    }

    @Inject(method = "mobInteract",
            at = @At(value = "INVOKE",
                     target = "Lnet/minecraft/world/entity/npc/WanderingTrader;openTradingScreen(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/network/chat/Component;I)V"))
    private void dungeontrain$sellOutTakenLiveEye(Player player, InteractionHand hand,
                                                  CallbackInfoReturnable<InteractionResult> cir) {
        MinecraftServer server = player.getServer();
        if (server == null || !WanderingTraderStock.isLiveEyeTaken(server)) return;
        WanderingTraderStock.sellOutLiveEyes(((WanderingTrader) (Object) this).getOffers());
    }
}
