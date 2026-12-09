package games.brennan.dungeontrain.provenance;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.HashMap;
import java.util.Map;

/**
 * The enchant levels an Enchant Max perk raised past their max on this item, written where the perk
 * does it (the enchanting table and the anvil), so {@link HackRule} can tell perk gear from hacked
 * gear whoever holds it later.
 *
 * <p>Kept in {@code CUSTOM_DATA} under {@link #TAG} as {@code {enchantId: level}}. A recorded level
 * never covers more than the perk ceiling ({@link HackRule#PERK_CEILING}) over max, so a forged entry
 * gains nothing a perk couldn't.</p>
 */
public final class PerkEnchantAllowance {

    /** {@code CUSTOM_DATA} key holding the compound. */
    public static final String TAG = "dungeontrain_perk_enchants";

    private PerkEnchantAllowance() {}

    /** The recorded levels, id to level; empty when there are none. */
    public static Map<String, Integer> read(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(TAG)) return Map.of();
        CompoundTag tag = data.copyTag().getCompound(TAG);
        Map<String, Integer> out = new HashMap<>();
        for (String key : tag.getAllKeys()) {
            if (tag.contains(key, Tag.TAG_INT)) out.put(key, tag.getInt(key));
        }
        return Map.copyOf(out);
    }

    /**
     * Replace the recorded levels with {@code levels}, each capped at its max + the perk ceiling;
     * removes the record when nothing is left.
     *
     * @param max the max level of each id in {@code levels}
     */
    public static void write(ItemStack stack, Map<String, Integer> levels, Map<String, Integer> max) {
        CompoundTag tag = new CompoundTag();
        for (Map.Entry<String, Integer> e : levels.entrySet()) {
            Integer cap = max.get(e.getKey());
            if (cap == null) continue;
            tag.putInt(e.getKey(), Math.min(e.getValue(), cap + HackRule.PERK_CEILING));
        }
        if (tag.isEmpty() && read(stack).isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            if (tag.isEmpty()) {
                root.remove(TAG);
            } else {
                root.put(TAG, tag);
            }
        });
    }

    /**
     * The allowance a newly made item gets: each level above its max that the maker's own perk
     * bonus reaches, or that an input already recorded at that level or higher. A level only an
     * over-max input explains (a hacked book on an anvil) gets nothing.
     *
     * @param levels      the result's levels, id to level
     * @param max         the max level of each id
     * @param makerBonus  the maker's perk bonus for each id (0 without the perk)
     * @param inputs      the allowances on the inputs (empty for the enchanting table)
     */
    public static Map<String, Integer> granted(Map<String, Integer> levels, Map<String, Integer> max,
                                               Map<String, Integer> makerBonus,
                                               Iterable<Map<String, Integer>> inputs) {
        Map<String, Integer> out = new HashMap<>();
        for (Map.Entry<String, Integer> e : levels.entrySet()) {
            String id = e.getKey();
            int level = e.getValue();
            Integer cap = max.get(id);
            if (cap == null || level <= cap || level > cap + HackRule.PERK_CEILING) continue;
            boolean byMaker = level <= cap + makerBonus.getOrDefault(id, 0);
            boolean byInput = false;
            for (Map<String, Integer> input : inputs) {
                if (input.getOrDefault(id, 0) >= level) byInput = true;
            }
            if (byMaker || byInput) out.put(id, level);
        }
        return Map.copyOf(out);
    }
}
