package games.brennan.dungeontrain.provenance;

import java.util.Map;
import java.util.Optional;
import java.util.function.ToIntFunction;

/**
 * What makes an item hacked. Pure: it reads enchant levels and flags handed to it, so it can be
 * tested without a game.
 *
 * <ul>
 *   <li>{@code minecraft:unbreakable}: Dungeon Train never grants it, so it is always a hack.</li>
 *   <li>An enchant above its max: hacked unless the item records that an Enchant Max perk raised it
 *       that far ({@link PerkEnchantAllowance}). The allowance is judged by whoever enchanted the
 *       item, not whoever holds it, so a perk sword stays clean when it changes hands.</li>
 *   <li>{@link #ABSURD_LEVEL} or more on any enchant: hacked, and marked absurd (the developer is
 *       pinged), whatever an allowance says.</li>
 * </ul>
 *
 * <p>The max is the real vanilla max for a {@code minecraft:} enchant (a hardcoded table a datapack
 * can't raise) and the enchant's own registered max for a modded one.</p>
 */
public final class HackRule {

    /** The most DT's Enchant Max perk can raise an enchant over its max. */
    public static final int PERK_CEILING = 4;

    /** At or above this an enchant level is absurd on any item. */
    public static final int ABSURD_LEVEL = 20;

    /** Why an item is hacked; the code is internal and never shown to players. */
    public enum Reason {
        UNBREAKABLE("unbreakable"),
        ENCHANT_OVER_MAX("enchant_over_max");

        private final String code;

        Reason(String code) {
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    /**
     * A hacked verdict.
     *
     * @param reason the first reason found (unbreakable wins)
     * @param absurd unbreakable, or a level of {@link #ABSURD_LEVEL}+
     * @param detail a short internal summary for the operator, e.g. {@code minecraft:protection 120}
     */
    public record Verdict(Reason reason, boolean absurd, String detail) {}

    private HackRule() {}

    /**
     * @param levels      every enchant on the item, worn and stored (a book's), id to level
     * @param unbreakable whether the item carries {@code minecraft:unbreakable}
     * @param allowance   levels an Enchant Max perk granted, id to level ({@link PerkEnchantAllowance})
     * @param maxOf       the max level of an enchant id
     * @return the verdict when the item is hacked, empty when it is clean
     */
    public static Optional<Verdict> verdict(Map<String, Integer> levels, boolean unbreakable,
                                            Map<String, Integer> allowance, ToIntFunction<String> maxOf) {
        StringBuilder detail = new StringBuilder();
        boolean absurd = unbreakable;
        boolean overMax = false;
        if (unbreakable) detail.append("unbreakable");
        for (Map.Entry<String, Integer> e : levels.entrySet()) {
            int level = e.getValue();
            if (level >= ABSURD_LEVEL) {
                absurd = true;
                overMax = true;
            } else if (level <= maxOf.applyAsInt(e.getKey()) || allowed(e.getKey(), level, allowance, maxOf)) {
                continue;
            } else {
                overMax = true;
            }
            if (!detail.isEmpty()) detail.append("; ");
            detail.append(e.getKey()).append(' ').append(level);
        }
        if (!unbreakable && !overMax) return Optional.empty();
        return Optional.of(new Verdict(unbreakable ? Reason.UNBREAKABLE : Reason.ENCHANT_OVER_MAX,
            absurd, detail.toString()));
    }

    /** An allowance covers a level up to what it records, and never past the perk ceiling. */
    static boolean allowed(String id, int level, Map<String, Integer> allowance, ToIntFunction<String> maxOf) {
        Integer granted = allowance.get(id);
        return granted != null && level <= granted && level <= maxOf.applyAsInt(id) + PERK_CEILING;
    }
}
