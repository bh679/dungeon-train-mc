package games.brennan.dungeontrain.command;

import games.brennan.tradeeverything.trade.RecipeValues;
import games.brennan.tradeeverything.trade.SyntheticOfferFactory;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerType;
import net.minecraft.world.inventory.MerchantContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Puts an item in a real villager's trade slot and reads what comes out: the Trade Anything row as a player
 * would get it, for {@link HackCheckDebug}. The villager is never added to the world.
 */
final class HackTradeDebug {

    private HackTradeDebug() {}

    /** What an armorer pays for {@code stack}, as {@code "<count> <item>"}, or {@code "refused"}. */
    static String offered(ServerLevel level, ItemStack stack) {
        RecipeValues.ensureIndexed(level.getServer());
        Villager villager = new Villager(EntityType.VILLAGER, level);
        villager.setVillagerData(new VillagerData(VillagerType.PLAINS, VillagerProfession.ARMORER, 1));
        villager.getOffers().removeIf(SyntheticOfferFactory::isSynthetic);
        villager.getOffers().add(0, SyntheticOfferFactory.placeholder(Items.EMERALD));
        MerchantContainer slots = new MerchantContainer(villager);
        slots.setItem(0, stack.copy());
        slots.updateSellItem();
        ItemStack paid = slots.getItem(2);
        return paid.isEmpty() ? "refused" : paid.getCount() + " " + paid.getItem();
    }
}
