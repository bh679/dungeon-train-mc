package games.brennan.dungeontrain.provenance;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The content of an item that makes it hacked, as one canonical string and its hash ({@link HackedItem}).
 *
 * <p>The canonical string is {@code v1|<item id>|e:<enchants>|s:<stored enchants>|u:<0|1>}, enchant lists
 * being {@code ns:id=level} sorted and joined with commas. The fingerprint is the first 32 hex characters of
 * its SHA-256. <b>These inputs are frozen</b>: the echo drop ledger and the relay registry are keyed on the
 * fingerprint, and the relay ({@code hacked-items.js}) recomputes it from the same fields. Change nothing
 * here without changing both of those.</p>
 */
public final class HackedFingerprint {

    static final String VERSION = "v1";
    private static final int HEX_CHARS = 32;

    /** Vanilla 1.21.1 max levels: Apothic Enchanting raises the registry's, so vanilla ids are judged by these. */
    static final Map<String, Integer> VANILLA_MAX = Map.ofEntries(
        Map.entry("minecraft:protection", 4), Map.entry("minecraft:fire_protection", 4),
        Map.entry("minecraft:feather_falling", 4), Map.entry("minecraft:blast_protection", 4),
        Map.entry("minecraft:projectile_protection", 4), Map.entry("minecraft:respiration", 3),
        Map.entry("minecraft:aqua_affinity", 1), Map.entry("minecraft:thorns", 3),
        Map.entry("minecraft:depth_strider", 3), Map.entry("minecraft:frost_walker", 2),
        Map.entry("minecraft:binding_curse", 1), Map.entry("minecraft:soul_speed", 3),
        Map.entry("minecraft:swift_sneak", 3), Map.entry("minecraft:sharpness", 5),
        Map.entry("minecraft:smite", 5), Map.entry("minecraft:bane_of_arthropods", 5),
        Map.entry("minecraft:knockback", 2), Map.entry("minecraft:fire_aspect", 2),
        Map.entry("minecraft:looting", 3), Map.entry("minecraft:sweeping_edge", 3),
        Map.entry("minecraft:efficiency", 5), Map.entry("minecraft:silk_touch", 1),
        Map.entry("minecraft:unbreaking", 3), Map.entry("minecraft:fortune", 3),
        Map.entry("minecraft:power", 5), Map.entry("minecraft:punch", 2),
        Map.entry("minecraft:flame", 1), Map.entry("minecraft:infinity", 1),
        Map.entry("minecraft:luck_of_the_sea", 3), Map.entry("minecraft:lure", 3),
        Map.entry("minecraft:loyalty", 3), Map.entry("minecraft:impaling", 5),
        Map.entry("minecraft:riptide", 3), Map.entry("minecraft:channeling", 1),
        Map.entry("minecraft:multishot", 1), Map.entry("minecraft:quick_charge", 3),
        Map.entry("minecraft:piercing", 4), Map.entry("minecraft:density", 5),
        Map.entry("minecraft:breach", 4), Map.entry("minecraft:wind_burst", 3),
        Map.entry("minecraft:mending", 1), Map.entry("minecraft:vanishing_curse", 1));

    /** One enchantment on an item: its id, its level and the max it is judged against. */
    record Level(String id, int level, int max) {
        boolean over() {
            return level > max;
        }

        String wire() {
            return id + "=" + level;
        }
    }

    /** What the fingerprint is made of, also the body of a registry report. */
    record Content(String itemId, List<Level> enchants, List<Level> stored, boolean unbreakable) {
        boolean hasSignal() {
            return unbreakable || enchants.stream().anyMatch(Level::over) || stored.stream().anyMatch(Level::over);
        }

        String canonical() {
            return VERSION + "|" + itemId + "|e:" + join(enchants) + "|s:" + join(stored) + "|u:" + (unbreakable ? 1 : 0);
        }
    }

    private HackedFingerprint() {}

    /** The content of {@code stack}; an empty stack reads as {@code minecraft:air} with nothing on it. */
    static Content contentOf(ItemStack stack) {
        String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return new Content(item,
            levels(stack.get(DataComponents.ENCHANTMENTS)),
            levels(stack.get(DataComponents.STORED_ENCHANTMENTS)),
            stack.has(DataComponents.UNBREAKABLE));
    }

    /** Enchant levels a perk can add over the max (Enchant Max, +4): only beyond this is a registry match trusted. */
    static final int PERK_HEADROOM = 4;

    /** True when an enchant is above its max, or the item is unbreakable. */
    static boolean hasSignal(ItemStack stack) {
        return mayHaveSignal(stack) && contentOf(stack).hasSignal();
    }

    /**
     * A signal no perk can explain: an enchant more than {@link #PERK_HEADROOM} over its max, or
     * unbreakable. A registry match re-flags only this, so a perk-earned level is never labelled by a
     * fingerprint someone else reported.
     */
    static boolean hasStrongSignal(ItemStack stack) {
        if (!mayHaveSignal(stack)) return false;
        Content c = contentOf(stack);
        return c.unbreakable()
            || c.enchants().stream().anyMatch(l -> l.level() > l.max() + PERK_HEADROOM)
            || c.stored().stream().anyMatch(l -> l.level() > l.max() + PERK_HEADROOM);
    }

    /** Cheap check before any string is built: a plain stack has no enchants and is not unbreakable. */
    static boolean mayHaveSignal(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.has(DataComponents.UNBREAKABLE)) return true;
        ItemEnchantments e = stack.get(DataComponents.ENCHANTMENTS);
        ItemEnchantments s = stack.get(DataComponents.STORED_ENCHANTMENTS);
        return (e != null && !e.isEmpty()) || (s != null && !s.isEmpty());
    }

    /** The fingerprint, only for a stack with a signal. */
    static Optional<String> fingerprint(ItemStack stack) {
        if (!mayHaveSignal(stack)) return Optional.empty();
        Content c = contentOf(stack);
        return c.hasSignal() ? Optional.of(hash(c.canonical())) : Optional.empty();
    }

    /** The content id: the fingerprint's string plus the first holder, so two separate hacked items differ. */
    static String contentId(ItemStack stack, Optional<UUID> firstHolder) {
        return hash(contentOf(stack).canonical() + "|h:" + firstHolder.map(UUID::toString).orElse(""));
    }

    static String hash(String canonical) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, HEX_CHARS);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 missing", e);
        }
    }

    private static List<Level> levels(ItemEnchantments enchantments) {
        List<Level> out = new ArrayList<>();
        if (enchantments == null) return out;
        for (Object2IntMap.Entry<Holder<Enchantment>> e : enchantments.entrySet()) {
            Holder<Enchantment> holder = e.getKey();
            String id = holder.unwrapKey().map(k -> k.location().toString()).orElse("unknown:unknown");
            int max = VANILLA_MAX.getOrDefault(id, holder.value().getMaxLevel());
            out.add(new Level(id, e.getIntValue(), max));
        }
        out.sort((a, b) -> a.wire().compareTo(b.wire()));
        return out;
    }

    private static String join(List<Level> levels) {
        StringBuilder sb = new StringBuilder();
        for (Level l : levels) {
            if (!sb.isEmpty()) sb.append(',');
            sb.append(l.wire());
        }
        return sb.toString();
    }
}
