package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.compat.GearValueFormula.Reference;
import games.brennan.dungeontrain.compat.GearValueFormula.Slot;
import games.brennan.dungeontrain.compat.GearValueFormula.Stats;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.AbstractMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link GearValueFormula} against the figures on the comparison page it was tuned on, using
 * vanilla 1.21.1 stats. Iron prices are Trade Everything's recipe values today.
 */
final class GearValueFormulaTest {

    private static final double TOLERANCE = 0.15;

    /** Iron sword: 2 iron ingots (8/16 each) + a stick (0.125/16). */
    private static final double IRON_SWORD_EMERALDS = 16.125 / 16;
    private static final double IRON_PICKAXE_EMERALDS = 24.25 / 16;
    private static final double IRON_CHESTPLATE_EMERALDS = 64.0 / 16;

    private static Stats sword(String material, double damage, double durability, boolean fire) {
        return new Stats(Slot.SWORD, material, damage, 1.6, 0, 0, 0, 0, 0, durability, durability, fire);
    }

    private static Stats pickaxe(String material, double damage, double speed, int tier, double durability, boolean fire) {
        return new Stats(Slot.PICKAXE, material, damage, 1.2, speed, tier, 0, 0, 0, durability, durability, fire);
    }

    private static Stats chestplate(String material, double armor, double toughness, double kb, double durability, boolean fire) {
        return new Stats(Slot.CHESTPLATE, material, 0, 0, 0, 0, armor, toughness, kb, durability, durability, fire);
    }

    private static final Stats IRON_SWORD = sword("iron", 6, 250, false);
    private static final Stats DIAMOND_SWORD = sword("diamond", 7, 1561, false);
    private static final Stats NETHERITE_SWORD = sword("netherite", 8, 2031, true);
    private static final Reference SWORDS = new Reference(IRON_SWORD, DIAMOND_SWORD, IRON_SWORD_EMERALDS);

    private static final Stats IRON_PICKAXE = pickaxe("iron", 4, 6, 2, 250, false);
    private static final Stats DIAMOND_PICKAXE = pickaxe("diamond", 5, 8, 3, 1561, false);
    private static final Stats NETHERITE_PICKAXE = pickaxe("netherite", 6, 9, 3, 2031, true);
    private static final Reference PICKAXES = new Reference(IRON_PICKAXE, DIAMOND_PICKAXE, IRON_PICKAXE_EMERALDS);

    private static final Stats IRON_CHESTPLATE = chestplate("iron", 6, 0, 0, 240, false);
    private static final Stats DIAMOND_CHESTPLATE = chestplate("diamond", 8, 2, 0, 528, false);
    private static final Stats NETHERITE_CHESTPLATE = chestplate("netherite", 8, 3, 0.1, 592, true);
    private static final Reference CHESTPLATES = new Reference(IRON_CHESTPLATE, DIAMOND_CHESTPLATE, IRON_CHESTPLATE_EMERALDS);

    @Test
    @DisplayName("iron keeps today's price; diamond and netherite are priced by their stats")
    void materialLadder() {
        assertEquals(IRON_SWORD_EMERALDS, GearValueFormula.statEmeralds(IRON_SWORD, SWORDS), 1e-9);
        assertEquals(5.4, GearValueFormula.statEmeralds(DIAMOND_SWORD, SWORDS), TOLERANCE);
        assertEquals(11.7, GearValueFormula.statEmeralds(NETHERITE_SWORD, SWORDS), TOLERANCE);
        assertEquals(4.0, GearValueFormula.statEmeralds(IRON_CHESTPLATE, CHESTPLATES), 1e-9);
        assertEquals(13.7, GearValueFormula.statEmeralds(DIAMOND_CHESTPLATE, CHESTPLATES), TOLERANCE);
    }

    @Test
    @DisplayName("netherite sells for about 2x diamond, not 13x")
    void netheriteNoLongerDominates() {
        double ratio = GearValueFormula.statEmeralds(NETHERITE_SWORD, SWORDS)
            / GearValueFormula.statEmeralds(DIAMOND_SWORD, SWORDS);
        assertTrue(ratio > 1.5 && ratio < 3, "ratio " + ratio);
    }

    @Test
    @DisplayName("better stat rolls sell for more, and past diamond the curve grows linearly")
    void statsMatter() {
        double plain = GearValueFormula.statEmeralds(DIAMOND_SWORD, SWORDS);
        double rolled = GearValueFormula.statEmeralds(sword("diamond", 8.4, 1561, false), SWORDS);
        double deep = GearValueFormula.statEmeralds(sword("diamond", 28, 1561, false), SWORDS);
        assertEquals(10.8, rolled, TOLERANCE);
        assertEquals(87.1, deep, TOLERANCE);
        assertTrue(rolled > 1.9 * plain);
    }

    @Test
    @DisplayName("wear lowers the price by the square root of durability left")
    void wear() {
        Stats half = new Stats(Slot.SWORD, "diamond", 7, 1.6, 0, 0, 0, 0, 0, 1561 / 2.0, 1561, false);
        assertEquals(Math.sqrt(0.5), GearValueFormula.statEmeralds(half, SWORDS)
            / GearValueFormula.statEmeralds(DIAMOND_SWORD, SWORDS), 1e-9);
    }

    private static double rolledDurability(Stats plain, Reference ref, double times, Map<String, Integer> enchants) {
        double max = GearValueFormula.pricedMaxDurability(plain.maxDurability(), times * plain.maxDurability());
        return GearValueFormula.emeralds(plain.withDurability(max, max), ref, enchants);
    }

    @Test
    @DisplayName("max durability above normal adds a quarter of what it would, and more is still worth more")
    void extraDurability() {
        assertEquals(1561, GearValueFormula.pricedMaxDurability(1561, 1561), 1e-9);
        assertEquals(1000, GearValueFormula.pricedMaxDurability(1561, 1000), 1e-9);
        assertEquals(500, GearValueFormula.pricedMaxDurability(0, 500), 1e-9);
        assertEquals(7.6, rolledDurability(DIAMOND_SWORD, SWORDS, 7, Map.of()), TOLERANCE);
        assertEquals(83.1, rolledDurability(DIAMOND_SWORD, SWORDS, 7, Map.of("mending", 1)), 0.5);
        assertEquals(22.6, rolledDurability(DIAMOND_CHESTPLATE, CHESTPLATES, 13, Map.of()), TOLERANCE);
        assertEquals(5.8, rolledDurability(PLAIN_SHIELD, SHIELDS, 13, Map.of()), TOLERANCE);
        double previous = 0;
        for (double times = 1; times <= 13; times += 0.5) {
            double price = rolledDurability(DIAMOND_SWORD, SWORDS, times, Map.of());
            assertTrue(price > previous, times + "x durability not worth more");
            previous = price;
        }
    }

    @Test
    @DisplayName("stat enchantments are priced as the stat they add")
    void statEnchantments() {
        double plain = GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of());
        assertEquals(11.7, GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of("sharpness", 5)) - plain, TOLERANCE);
        assertEquals(5.4, GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of("unbreaking", 3)) - plain, TOLERANCE);
    }

    @Test
    @DisplayName("Unbreaking armour past III is priced on the longer-lasting curve, and keeps rising")
    void unbreakingArmourPastThree() {
        // Vanilla's own armour formula up to III, unchanged.
        for (int level = 1; level <= 3; level++) {
            assertEquals(1 / (0.6 + 0.4 / (level + 1)), GearValueFormula.unbreakingMultiplier(level, true), 1e-9);
        }
        // X skips 39% of wear: lasts 1 / 0.61 times as long.
        assertEquals(1 / (1 - (0.8 - 16.0 / 39)), GearValueFormula.unbreakingMultiplier(10, true), 1e-9);
        double previous = GearValueFormula.emeralds(DIAMOND_CHESTPLATE, CHESTPLATES, Map.of("unbreaking", 3));
        // Prices stop rising at MAX_PRICED_LEVEL, as for every enchantment.
        for (int level = 4; level <= GearValueFormula.MAX_PRICED_LEVEL; level++) {
            double price = GearValueFormula.emeralds(DIAMOND_CHESTPLATE, CHESTPLATES, Map.of("unbreaking", level));
            assertTrue(price > previous, "Unbreaking " + level + " armour not worth more than " + (level - 1));
            previous = price;
        }
        // Tools keep vanilla's level + 1.
        assertEquals(11, GearValueFormula.unbreakingMultiplier(10, false), 1e-9);
    }

    @Test
    @DisplayName("set-price enchantments scale with the material")
    void flatEnchantments() {
        double iron = GearValueFormula.emeralds(IRON_PICKAXE, PICKAXES, Map.of("silk_touch", 1))
            - GearValueFormula.emeralds(IRON_PICKAXE, PICKAXES, Map.of());
        double netherite = GearValueFormula.emeralds(NETHERITE_PICKAXE, PICKAXES, Map.of("silk_touch", 1))
            - GearValueFormula.emeralds(NETHERITE_PICKAXE, PICKAXES, Map.of());
        assertEquals(24, iron, 1e-9);
        assertEquals(72, netherite, 1e-9);
        double knockback = GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of("knockback", 2))
            - GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of());
        assertEquals(5, knockback, 1e-9);
    }

    @Test
    @DisplayName("Mending is 10x the durability worth, counting stat enchantments")
    void mending() {
        double plain = GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of());
        double mending = GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of("mending", 1)) - plain;
        assertEquals(53.1, mending, 0.3);
        double sharp = GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of("sharpness", 5));
        double sharpMending = GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of("sharpness", 5, "mending", 1)) - sharp;
        assertEquals(166.7, sharpMending, 0.5);
    }

    @Test
    @DisplayName("curses take a share off; unknown enchantments add nothing")
    void cursesAndUnknown() {
        double plain = GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of());
        assertEquals(plain * 0.85, GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of("vanishing_curse", 1)), 1e-9);
        assertEquals(plain, GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of("somemod_lifesteal", 3)), 1e-9);
    }

    @Test
    @DisplayName("absurd levels stay finite")
    void absurdLevels() {
        double v = GearValueFormula.emeralds(DIAMOND_SWORD, SWORDS, Map.of("sharpness", 255, "fire_aspect", 255));
        assertTrue(Double.isFinite(v) && v > 0);
    }

    @Test
    @DisplayName("a book is worth what its enchantment adds to the best netherite item")
    void books() {
        Map<Slot, Map.Entry<Stats, Reference>> netherite = Map.of(
            Slot.SWORD, new AbstractMap.SimpleEntry<>(NETHERITE_SWORD, SWORDS),
            Slot.PICKAXE, new AbstractMap.SimpleEntry<>(NETHERITE_PICKAXE, PICKAXES),
            Slot.CHESTPLATE, new AbstractMap.SimpleEntry<>(NETHERITE_CHESTPLATE, CHESTPLATES));
        double silk = GearValueFormula.bookEmeralds(Map.of("silk_touch", 1), netherite::get);
        assertEquals(72.5, silk, 1e-9);
        double mending = GearValueFormula.bookEmeralds(Map.of("mending", 1), netherite::get);
        assertTrue(mending > 150, "mending book " + mending);
    }

    private static Stats special(Slot slot, double damage, double rate, double durability) {
        return new Stats(slot, "", damage, rate, 0, 0, 0, 0, 0, durability, durability, false);
    }

    private static Reference plain(Stats plain, double emeralds) {
        return new Reference(IRON_SWORD, DIAMOND_SWORD, IRON_SWORD_EMERALDS, plain, emeralds);
    }

    private static final double BOW_EMERALDS = 2.0 / 16;
    private static final double SHIELD_EMERALDS = 10.0 / 16;
    private static final Stats PLAIN_BOW = special(Slot.BOW, 6, 1, 384);
    private static final Reference BOWS = plain(PLAIN_BOW, BOW_EMERALDS);
    private static final Stats PLAIN_CROSSBOW = special(Slot.CROSSBOW, 7, 0.8, 465);
    private static final Reference CROSSBOWS = plain(PLAIN_CROSSBOW, 14.0 / 16);
    private static final Stats PLAIN_SHIELD = special(Slot.SHIELD, 1, 4, 336);
    private static final Reference SHIELDS = plain(PLAIN_SHIELD, SHIELD_EMERALDS);

    @Test
    @DisplayName("a plain bow, crossbow or shield keeps Trade Everything's price, and wear lowers it")
    void plainSpecialGear() {
        assertEquals(BOW_EMERALDS, GearValueFormula.emeralds(PLAIN_BOW, BOWS, Map.of()), 1e-9);
        assertEquals(14.0 / 16, GearValueFormula.emeralds(PLAIN_CROSSBOW, CROSSBOWS, Map.of()), 1e-9);
        assertEquals(SHIELD_EMERALDS, GearValueFormula.emeralds(PLAIN_SHIELD, SHIELDS, Map.of()), 1e-9);
        assertEquals(SHIELD_EMERALDS / 2,
            GearValueFormula.emeralds(PLAIN_SHIELD.withDurability(84, 336), SHIELDS, Map.of()), 1e-9);
    }

    @Test
    @DisplayName("a level-300 bow or crossbow is worth what its damage adds on the sword curve")
    void strongRangedGear() {
        assertEquals(65.2, GearValueFormula.emeralds(special(Slot.BOW, 36, 1, 1536), BOWS, Map.of()), TOLERANCE);
        assertEquals(55.5, GearValueFormula.emeralds(special(Slot.CROSSBOW, 37, 0.8, 1860), CROSSBOWS, Map.of()), TOLERANCE);
        double weak = GearValueFormula.emeralds(special(Slot.BOW, 4, 1, 384), BOWS, Map.of());
        assertEquals(BOW_EMERALDS, weak, 1e-9, "a poor roll is never worth less than plain");
    }

    @Test
    @DisplayName("a shield gains by durability, and a plain one pays out less than its ingot")
    void shields() {
        assertEquals(SHIELD_EMERALDS + GearValueFormula.SHIELD_DURABILITY_EMERALDS,
            GearValueFormula.emeralds(special(Slot.SHIELD, 1, 4, 4 * 336), SHIELDS, Map.of()), 1e-9);
        assertTrue(GearValueFormula.emeralds(PLAIN_SHIELD, SHIELDS, Map.of()) * 0.75 < 0.5);
    }

    @Test
    @DisplayName("bow, crossbow, trident and mace enchantments all add value, and more at higher levels")
    void specialEnchantments() {
        Stats trident = special(Slot.TRIDENT, 9, 1.1, 250);
        Stats mace = special(Slot.MACE, 6, 0.6, 500);
        Map<String, Map.Entry<Stats, Reference>> cases = Map.ofEntries(
            Map.entry("power", Map.entry(PLAIN_BOW, BOWS)), Map.entry("punch", Map.entry(PLAIN_BOW, BOWS)),
            Map.entry("flame", Map.entry(PLAIN_BOW, BOWS)), Map.entry("infinity", Map.entry(PLAIN_BOW, BOWS)),
            Map.entry("quick_charge", Map.entry(PLAIN_CROSSBOW, CROSSBOWS)),
            Map.entry("multishot", Map.entry(PLAIN_CROSSBOW, CROSSBOWS)),
            Map.entry("piercing", Map.entry(PLAIN_CROSSBOW, CROSSBOWS)),
            Map.entry("impaling", Map.entry(trident, plain(trident, 8))), Map.entry("loyalty", Map.entry(trident, plain(trident, 8))),
            Map.entry("riptide", Map.entry(trident, plain(trident, 8))), Map.entry("channeling", Map.entry(trident, plain(trident, 8))),
            Map.entry("density", Map.entry(mace, plain(mace, 17))), Map.entry("breach", Map.entry(mace, plain(mace, 17))),
            Map.entry("wind_burst", Map.entry(mace, plain(mace, 17))), Map.entry("smite", Map.entry(mace, plain(mace, 17))),
            Map.entry("unbreaking", Map.entry(PLAIN_SHIELD, SHIELDS)), Map.entry("mending", Map.entry(PLAIN_SHIELD, SHIELDS)));
        cases.forEach((id, on) -> {
            double none = GearValueFormula.emeralds(on.getKey(), on.getValue(), Map.of());
            double one = GearValueFormula.emeralds(on.getKey(), on.getValue(), Map.of(id, 1));
            double two = GearValueFormula.emeralds(on.getKey(), on.getValue(), Map.of(id, 2));
            assertTrue(one > none, id + " adds nothing");
            assertTrue(id.equals("mending") ? two == one : two > one, id + " II is no better than I");
        });
        double power = GearValueFormula.emeralds(PLAIN_BOW, BOWS, Map.of("power", 5));
        double sharpOnly = GearValueFormula.emeralds(PLAIN_BOW, BOWS, Map.of("sharpness", 5));
        assertTrue(power > 5 && power < 15, "Power V bow " + power);
        assertEquals(BOW_EMERALDS, sharpOnly, 1e-9, "an enchantment for another weapon adds nothing");
    }

    @Test
    @DisplayName("a spear is scored against the iron spear, so stronger ones are worth more")
    void spears() {
        Stats iron = new Stats(Slot.SPEAR, "iron", 3, 1.05, 0, 0, 0, 0, 0, 250, 250, false);
        Stats diamond = new Stats(Slot.SPEAR, "diamond", 4, 0.95, 0, 0, 0, 0, 0, 1561, 1561, false);
        Reference spears = new Reference(iron, diamond, 8.25 / 16);
        double plain = GearValueFormula.emeralds(diamond, spears, Map.of());
        assertEquals(8.25 / 16, GearValueFormula.emeralds(iron, spears, Map.of()), 1e-9);
        assertTrue(GearValueFormula.emeralds(diamond.withDamage(14), spears, Map.of()) > 5 * plain);
        assertEquals(plain + 10, GearValueFormula.emeralds(diamond, spears, Map.of("lunge", 3)), 1e-9);
    }

    @Test
    @DisplayName("Quick Charge speeds a crossbow up, and an absurd level stays finite")
    void quickCharge() {
        assertEquals(2.5, GearValueFormula.quickChargeRate(3), 1e-9);
        assertEquals(5, GearValueFormula.quickChargeRate(255), 1e-9);
    }

    @Test
    @DisplayName("a Power book is worth what it adds to a plain bow")
    void powerBook() {
        double book = GearValueFormula.bookEmeralds(Map.of("power", 5),
            slot -> slot == Slot.BOW ? Map.entry(PLAIN_BOW, BOWS) : null);
        double bow = GearValueFormula.emeralds(PLAIN_BOW, BOWS, Map.of("power", 5));
        assertEquals(GearValueFormula.ENCHANTED_BOOK_EMERALDS + bow - BOW_EMERALDS, book, 1e-9);
    }

    private static Stats elytra(double durability) {
        return new Stats(Slot.ELYTRA, "", 1, 4, 0, 0, 0, 0, 0, durability, 432, false);
    }

    @Test
    @DisplayName("an elytra is 40 emeralds, +4 a level of Unbreaking, +50 emerald blocks for Mending")
    void elytras() {
        Stats fresh = elytra(432);
        assertEquals(40, GearValueFormula.emeralds(fresh, null, Map.of()), 1e-9);
        assertEquals(44, GearValueFormula.emeralds(fresh, null, Map.of("unbreaking", 1)), 1e-9);
        assertEquals(52, GearValueFormula.emeralds(fresh, null, Map.of("unbreaking", 3)), 1e-9);
        assertEquals(490, GearValueFormula.emeralds(fresh, null, Map.of("mending", 1)), 1e-9);
        assertEquals(502, GearValueFormula.emeralds(fresh, null, Map.of("unbreaking", 3, "mending", 1)), 1e-9);
        assertEquals(502 * 0.85, GearValueFormula.emeralds(fresh, null,
            Map.of("unbreaking", 3, "mending", 1, "vanishing_curse", 1)), 1e-9);
        assertEquals(40 * 0.75, GearValueFormula.emeralds(fresh, null, Map.of("binding_curse", 1)), 1e-9);
        // wear lowers the base only; the enchant bonuses stay whole
        assertEquals(20 + 450, GearValueFormula.emeralds(elytra(108), null, Map.of("mending", 1)), 1e-9);
    }

    @Test
    @DisplayName("Mending and Unbreaking books ignore the elytra's set prices")
    void elytraLeftOutOfBooks() {
        double mending = GearValueFormula.bookEmeralds(Map.of("mending", 1),
            slot -> slot == Slot.ELYTRA ? Map.entry(elytra(432), BOWS) : null);
        assertEquals(GearValueFormula.ENCHANTED_BOOK_EMERALDS, mending, 1e-9);
    }
}
