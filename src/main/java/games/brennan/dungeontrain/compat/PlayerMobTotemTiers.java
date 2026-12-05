package games.brennan.dungeontrain.compat;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which totem a player mob would rather hold, by item id: tier 1 is best. Brennan's ranking of how
 * bad each totem's curse is (2026-11-29). Within a tier the mob holds the kind it carries most of
 * ({@code TotemOffhandPolicy} in PlayerMob). An id that is not here is not a totem to it.
 */
public final class PlayerMobTotemTiers {

    /** The Totem of Breathlessness: held only while the mob has air ({@link PlayerMobTotemBridge}). */
    public static final String BREATHLESSNESS = "dungeontotems:breathlessness_totem";

    private static final Map<String, Integer> TIERS = build();

    private PlayerMobTotemTiers() {}

    /** {@code itemId}'s tier, 1 (best) to 5; 0 when it is not a totem. */
    public static int tierOf(String itemId) {
        return TIERS.getOrDefault(itemId, 0);
    }

    /** Every ranked id with its tier, in tier order. */
    public static Map<String, Integer> all() {
        return TIERS;
    }

    private static Map<String, Integer> build() {
        Map<String, Integer> tiers = new LinkedHashMap<>();
        tiers.put("minecraft:totem_of_undying", 1);
        for (String name : new String[] {"hunger", "melon_diet", "restraint", "blindness", "morphing", "zombification"}) {
            tiers.put(dungeonTotem(name), 2);
        }
        for (String name : new String[] {"void", "feather", "boom", "fire", "slowness", "pacifism"}) {
            tiers.put(dungeonTotem(name), 3);
        }
        for (String name : new String[] {"loneliness", "heartbreak", "rage", "weakness", "fatigue", "insomnia"}) {
            tiers.put(dungeonTotem(name), 4);
        }
        tiers.put(BREATHLESSNESS, 5);
        return java.util.Collections.unmodifiableMap(tiers);
    }

    private static String dungeonTotem(String name) {
        return "dungeontotems:" + name + "_totem";
    }
}
