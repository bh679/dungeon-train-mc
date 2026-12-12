package games.brennan.dungeontrain.perks;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Each perk's own effect ({@code registry/effect/SinglePerkEffect}, shown when the player picks one effect
 * per perk) and the existing item drawn as its icon: nothing new is drawn for these. Plain data, no
 * Minecraft classes, so registration and tests can both read it. Every perk in {@code tree.json} needs an
 * entry ({@code PerkEffectIconsTest}).
 */
public final class PerkEffectIcons {

    private static final Map<String, String> ICONS = build();

    private PerkEffectIcons() {}

    private static Map<String, String> build() {
        Map<String, String> m = new LinkedHashMap<>();
        // Tank
        m.put("health", "minecraft:golden_apple");
        m.put("armour", "minecraft:iron_chestplate");
        m.put("totem", "minecraft:totem_of_undying");
        m.put("hunger", "minecraft:mushroom_stew");
        m.put("healing", "minecraft:glistering_melon_slice");
        // Speedster
        m.put("speed", "minecraft:sugar");
        m.put("sprint-speed", "minecraft:leather_boots");
        m.put("sprint-jump", "minecraft:feather");
        m.put("sprint-hunger", "minecraft:cooked_beef");
        m.put("wind-resistance", "minecraft:wind_charge");
        m.put("haste", "minecraft:golden_pickaxe");
        // Knight
        m.put("damage", "minecraft:iron_sword");
        m.put("debuff-aura", "minecraft:fermented_spider_eye");
        m.put("crits", "minecraft:diamond_sword");
        m.put("kill-buff", "minecraft:blaze_powder");
        m.put("vampirism", "minecraft:redstone");
        // Hoarder
        m.put("chest-sense", "minecraft:chest");
        m.put("bigger-backpacks", "minecraft:bundle");
        m.put("luck", "minecraft:rabbit_foot");
        m.put("looting", "minecraft:golden_sword");
        // Lover
        m.put("pet-health", "minecraft:bone");
        m.put("good-gifter", "minecraft:wheat");
        m.put("friendliness", "minecraft:cookie");
        m.put("share-hearts", "minecraft:cake");
        m.put("spare-enemies", "minecraft:white_banner");
        m.put("save-ally", "minecraft:poppy");
        m.put("aura", "minecraft:beacon");
        // Trader
        m.put("see-trade-values", "minecraft:emerald");
        m.put("persuade-enemy", "minecraft:gold_ingot");
        m.put("restock-villager", "minecraft:barrel");
        m.put("reroll-trades", "minecraft:lectern");
        m.put("reduced-reduction", "minecraft:gold_nugget");
        // Crafter
        m.put("craft-level-stats", "minecraft:crafting_table");
        m.put("enchant-cost", "minecraft:experience_bottle");
        m.put("re-enchant", "minecraft:enchanted_book");
        m.put("enchant-max", "minecraft:enchanting_table");
        m.put("enchant-bonus", "minecraft:lapis_lazuli");
        m.put("cooking-time", "minecraft:furnace");
        // Archivist
        m.put("stackable-book-quill", "minecraft:writable_book");
        m.put("extra-cam-shots", "dungeontrain:found_photograph");
        m.put("live-eye-safe-duration", "minecraft:clock");
        m.put("vote-weight", "minecraft:bell");
        m.put("live-eye-armour", "dungeontrain:live_headpiece");
        m.put("fav-author", "minecraft:written_book");
        m.put("extra-journal", "minecraft:book");
        // Builder
        m.put("drift-chance", "minecraft:minecart");
        m.put("own-carriage-return", "minecraft:compass");
        m.put("bonus-blocks", "minecraft:bricks");
        m.put("drift-reach", "minecraft:recovery_compass");
        m.put("keep-carriage", "minecraft:lead");
        m.put("drift-gift-repaid", "minecraft:hopper");
        // Warlock
        m.put("throwables", "minecraft:snowball");
        m.put("teleport-player", "minecraft:ender_pearl");
        m.put("summon-lightning", "minecraft:lightning_rod");
        m.put("convert-mob", "minecraft:creeper_head");
        // Alchemist
        m.put("stack-potions", "minecraft:potion");
        m.put("standless-brewing", "minecraft:brewing_stand");
        m.put("brewmaster", "minecraft:glowstone_dust");
        return Map.copyOf(m);
    }

    /** Every perk with its own effect, by perk id, to its icon's item id. */
    public static Map<String, String> all() {
        return ICONS;
    }

    /** The item id drawn for {@code perkId}'s effect, if it has one. */
    public static Optional<String> icon(String perkId) {
        return Optional.ofNullable(ICONS.get(perkId));
    }

    /** The registry path of {@code perkId}'s effect: {@code perk_<id>}, dashes as underscores. */
    public static String effectPath(String perkId) {
        return "perk_" + perkId.toLowerCase(Locale.ROOT).replace('-', '_');
    }
}
