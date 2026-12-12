package games.brennan.dungeontrain.provenance;

import games.brennan.dungeontrain.difficulty.EnchantLevelCap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Reads an {@link ItemStack} into {@link HackRule}: its worn and stored enchants with their max
 * levels, its unbreakable flag and its {@link PerkEnchantAllowance}.
 */
public final class HackCheck {

    /** The enchants on one stack, id to level, and each one's max. */
    public record Levels(Map<String, Integer> levels, Map<String, Integer> max) {
        public boolean isEmpty() {
            return levels.isEmpty();
        }
    }

    private HackCheck() {}

    /** Cheap pre-check: whether the stack could be hacked at all (enchanted or unbreakable). */
    public static boolean worthChecking(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stack.has(DataComponents.UNBREAKABLE)
            || !stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty()
            || !stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty();
    }

    /** The verdict for {@code stack}; empty when it is clean. */
    public static Optional<HackRule.Verdict> verdict(ItemStack stack) {
        if (!worthChecking(stack)) return Optional.empty();
        Levels levels = levelsOf(stack);
        return HackRule.verdict(levels.levels(), stack.has(DataComponents.UNBREAKABLE),
            PerkEnchantAllowance.read(stack), id -> levels.max().getOrDefault(id, Integer.MAX_VALUE));
    }

    /** Worn and stored enchants together; where both carry one, the higher level counts. */
    public static Levels levelsOf(ItemStack stack) {
        Map<String, Integer> levels = new HashMap<>();
        Map<String, Integer> max = new HashMap<>();
        collect(stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY), levels, max);
        collect(stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY), levels, max);
        return new Levels(Map.copyOf(levels), Map.copyOf(max));
    }

    private static void collect(ItemEnchantments enchantments, Map<String, Integer> levels, Map<String, Integer> max) {
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet()) {
            Optional<ResourceLocation> id = entry.getKey().unwrapKey().map(ResourceKey::location);
            if (id.isEmpty()) continue;
            String key = id.get().toString();
            levels.merge(key, entry.getIntValue(), Math::max);
            max.put(key, maxLevel(id.get(), entry.getKey()));
        }
    }

    /** The vanilla table for {@code minecraft:} ids (a datapack can't raise it), else the registered max. */
    static int maxLevel(ResourceLocation id, Holder<Enchantment> holder) {
        return EnchantLevelCap.vanillaMax(id).orElseGet(() -> holder.value().getMaxLevel());
    }
}
