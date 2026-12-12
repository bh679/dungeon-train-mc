package games.brennan.dungeontrain.provenance;

import games.brennan.dungeontrain.compat.DisabledModContent;
import games.brennan.dungeontrain.difficulty.EnchantLevelCap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads an {@link ItemStack} into {@link HackRule}: its worn and stored enchants with their max
 * levels, its unbreakable flag, whether DT has taken it out of the game ({@link DisabledModContent}) and its
 * {@link PerkEnchantAllowance}.
 */
public final class HackCheck {

    /** The enchants on one stack, id to level, and each one's max. */
    public record Levels(Map<String, Integer> levels, Map<String, Integer> max) {
        public boolean isEmpty() {
            return levels.isEmpty();
        }
    }

    private HackCheck() {}

    /** Cheap pre-check: whether the stack could be hacked at all (enchanted, unbreakable or disabled). */
    public static boolean worthChecking(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stack.has(DataComponents.UNBREAKABLE)
            || !stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty()
            || !stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty()
            || notInGame(stack);
    }

    /**
     * Disabled items DT itself still hands out, so holding one proves nothing: Polaroid's instant slides, which
     * sit loaded with photos on the bookshelves of bundled portal library rooms ({@code largerlibrary},
     * {@code tas_readingnook}, …).
     */
    static final Set<String> PLACED_BY_DT = Set.of(
        "exposure_polaroid:instant_color_slide",
        "exposure_polaroid:instant_black_and_white_slide",
        "exposure_polaroid:high_sensitivity_instant_color_slide",
        "exposure_polaroid:high_sensitivity_instant_black_and_white_slide");

    /**
     * An item DT has taken out of the game ({@link DisabledModContent#isDisabledItem(ItemStack)}), with two
     * exceptions: {@link #PLACED_BY_DT}, and books (a book is disabled by the mod enchants it stores, judged by
     * namespace, so an approved third-party mod's enchant would count).
     */
    public static boolean notInGame(ItemStack stack) {
        if (stack.isEmpty() || stack.is(Items.ENCHANTED_BOOK)) return false;
        if (PLACED_BY_DT.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) return false;
        return DisabledModContent.isDisabledItem(stack);
    }

    /** The verdict for {@code stack}; empty when it is clean. */
    public static Optional<HackRule.Verdict> verdict(ItemStack stack) {
        if (!worthChecking(stack)) return Optional.empty();
        Levels levels = levelsOf(stack);
        return HackRule.verdict(levels.levels(), stack.has(DataComponents.UNBREAKABLE),
            notInGame(stack), PerkEnchantAllowance.read(stack), id -> levels.max().getOrDefault(id, Integer.MAX_VALUE));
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
