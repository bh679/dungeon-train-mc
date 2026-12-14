package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perks.effects.trader.VillageHero;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Village Hero ({@link VillageHero}): after vanilla sets a villager's special prices for the player
 * starting to trade (gossip and Hero of the Village), the perk's discount goes on top. Vanilla resets
 * them when trading stops.
 */
@Mixin(Villager.class)
public abstract class VillagerVillageHeroMixin extends AbstractVillager {

    private VillagerVillageHeroMixin(EntityType<? extends AbstractVillager> type, Level level) {
        super(type, level);
    }

    @Inject(method = "updateSpecialPrices", at = @At("TAIL"))
    private void dungeontrain$villageHero(Player player, CallbackInfo ci) {
        if (this.level().isClientSide) return;
        VillageHero.apply(player, this.getOffers());
    }
}
