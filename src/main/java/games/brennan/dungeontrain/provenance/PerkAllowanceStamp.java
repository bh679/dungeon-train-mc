package games.brennan.dungeontrain.provenance;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.perks.effects.crafter.CrafterPerks;
import games.brennan.dungeontrain.perks.effects.crafter.CrafterRank;
import games.brennan.dungeontrain.perks.effects.crafter.EnchantGroups;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes the {@link PerkEnchantAllowance} on an item the enchanting table or the anvil just made,
 * from the maker's Enchant Max rank and the inputs' own allowances. Server side, no-throw: a
 * failure leaves the item without an allowance (so an over-max level on it would read as hacked).
 */
public final class PerkAllowanceStamp {

    private static final Logger LOGGER = LogUtils.getLogger();

    private PerkAllowanceStamp() {}

    /**
     * @param result the item just made, written in place
     * @param maker  the player at the table or anvil
     * @param inputs the items it was made from (the anvil's two inputs; none for the table)
     */
    public static void stamp(ItemStack result, Player maker, List<ItemStack> inputs) {
        try {
            if (result.isEmpty() || maker.level().isClientSide()) return;
            HackCheck.Levels levels = HackCheck.levelsOf(result);
            int rank = CrafterRank.enchantMax(maker);
            Map<String, Integer> bonus = new HashMap<>();
            for (String id : levels.levels().keySet()) {
                ResourceLocation loc = ResourceLocation.tryParse(id);
                int group = loc == null ? -1 : EnchantGroups.indexOf(maker.registryAccess(), loc);
                bonus.put(id, rank > 0 && group >= 0 ? CrafterPerks.groupBonus(rank, group) : 0);
            }
            List<Map<String, Integer>> fromInputs = new ArrayList<>();
            for (ItemStack input : inputs) {
                if (!input.isEmpty()) fromInputs.add(PerkEnchantAllowance.read(input));
            }
            Map<String, Integer> granted = PerkEnchantAllowance.granted(levels.levels(), levels.max(), bonus, fromInputs);
            PerkEnchantAllowance.write(result, granted, levels.max());
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] perk enchant allowance failed: {}", t.toString());
        }
    }
}
