package games.brennan.dungeontrain.difficulty;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The vanilla enchantments DT overrides in {@code data/minecraft/enchantment/} so no effect maxes out:
 * levels I to the vanilla max give exactly vanilla's numbers, and every level after that is strictly
 * better than the one before, staying short of its limit where the curve has one.
 */
final class EnchantmentOverrideJsonTest {

    private static final double EPS = 1e-6;
    private static final int TOP = 500;

    private static JsonObject load(String name) throws IOException {
        Path file = RepoPaths.root().resolve("src/main/resources/data/minecraft/enchantment/" + name + ".json");
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    /** Evaluates the LevelBasedValue types the overrides use, the way vanilla does. */
    static double eval(JsonElement value, int level) {
        if (value.isJsonPrimitive()) return value.getAsDouble();
        JsonObject o = value.getAsJsonObject();
        String type = o.get("type").getAsString();
        switch (type) {
            case "minecraft:linear":
                return o.get("base").getAsDouble() + o.get("per_level_above_first").getAsDouble() * (level - 1);
            case "minecraft:fraction":
                return eval(o.get("numerator"), level) / eval(o.get("denominator"), level);
            case "minecraft:lookup": {
                var values = o.getAsJsonArray("values");
                return level <= values.size() ? values.get(level - 1).getAsDouble() : eval(o.get("fallback"), level);
            }
            default:
                fail("unexpected level-based value type " + type);
                return 0;
        }
    }

    private static JsonObject effects(String name) throws IOException {
        return load(name).getAsJsonObject("effects");
    }

    private static int maxLevel(String name) throws IOException {
        return load(name).get("max_level").getAsInt();
    }

    /** Vanilla linear values for levels 1..max, then strictly rising (or falling) toward a limit it never reaches. */
    private static void check(String label, JsonElement value, int vanillaMax, double vanillaBase, double vanillaPer,
                              double limit) {
        for (int level = 1; level <= vanillaMax; level++) {
            assertEquals(vanillaBase + vanillaPer * (level - 1), eval(value, level), EPS, label + " level " + level);
        }
        double sign = Math.signum(limit - eval(value, vanillaMax));
        double previous = eval(value, vanillaMax);
        for (int level = vanillaMax + 1; level <= TOP; level++) {
            double v = eval(value, level);
            assertTrue((v - previous) * sign > 0, label + " not better at level " + level);
            assertTrue((limit - v) * sign > 0, label + " reached its limit at level " + level);
            previous = v;
        }
    }

    private static JsonElement attributeAmount(String name, String attribute) throws IOException {
        for (JsonElement e : effects(name).getAsJsonArray("minecraft:attributes")) {
            JsonObject o = e.getAsJsonObject();
            if (o.get("attribute").getAsString().equals(attribute)) return o.get("amount");
        }
        fail(name + " has no " + attribute + " modifier");
        return null;
    }

    @Test
    @DisplayName("Swift Sneak: sneak speed climbs toward walking speed, never reaching it")
    void swiftSneak() throws IOException {
        // Sneaking speed base 0.3 + amount; limit 1.0 total.
        check("swift_sneak", attributeAmount("swift_sneak", "minecraft:player.sneaking_speed"),
            maxLevel("swift_sneak"), 0.15, 0.15, 0.7);
    }

    @Test
    @DisplayName("Depth Strider: vanilla efficiency kept; past III swim speed climbs toward 2x")
    void depthStrider() throws IOException {
        JsonElement efficiency = attributeAmount("depth_strider", "minecraft:generic.water_movement_efficiency");
        assertEquals(1.0, eval(efficiency, 3), 1e-6);
        JsonElement swim = attributeAmount("depth_strider", "neoforge:swim_speed");
        check("depth_strider swim", swim, maxLevel("depth_strider"), 0.0, 0.0, 1.0);
    }

    @Test
    @DisplayName("Thorns: chance climbs toward 100%, damage keeps rising")
    void thorns() throws IOException {
        JsonObject attack = effects("thorns").getAsJsonArray("minecraft:post_attack").get(0).getAsJsonObject();
        JsonElement chance = attack.getAsJsonObject("requirements").getAsJsonObject("chance").get("amount");
        check("thorns chance", chance, maxLevel("thorns"), 0.15, 0.15, 1.0);
        JsonElement maxDamage = attack.getAsJsonObject("effect").getAsJsonArray("effects").get(0)
            .getAsJsonObject().get("max_damage");
        check("thorns damage", maxDamage, maxLevel("thorns"), 5.0, 0.0, Double.POSITIVE_INFINITY);
    }

    /** Share of a hit still blocked by armour that blocks {@code armour} of it, after Breach {@code level}. */
    private static double breachBlocked(double armour, int level) throws IOException {
        double blocked = armour;
        for (JsonElement e : effects("breach").getAsJsonArray("minecraft:armor_effectiveness")) {
            JsonObject effect = e.getAsJsonObject().getAsJsonObject("effect");
            String type = effect.get("type").getAsString();
            switch (type) {
                case "minecraft:add" -> blocked += eval(effect.get("value"), level);
                case "minecraft:multiply" -> blocked *= eval(effect.get("factor"), level);
                default -> fail("unexpected effect type " + type);
            }
        }
        return Math.max(0.0, Math.min(1.0, blocked));
    }

    @Test
    @DisplayName("Breach: vanilla to IV, then heavy armour blocks ever less but never nothing")
    void breach() throws IOException {
        int vanillaMax = maxLevel("breach");
        for (double armour : new double[] {0.3, 0.6, 0.8, 0.89}) {
            for (int level = 1; level <= TOP; level++) {
                double vanilla = Math.max(0.0, armour - 0.15 * level);
                double blocked = breachBlocked(armour, level);
                String label = "breach " + level + " against " + armour;
                if (level <= vanillaMax) assertEquals(vanilla, blocked, EPS, label);
                else assertTrue(blocked >= vanilla - EPS, label + " beats vanilla's line");
            }
        }
        for (int level = vanillaMax + 1; level <= TOP; level++) {
            double blocked = breachBlocked(0.8, level);
            assertTrue(blocked > 0.0, "breach " + level + " ignores all of 80% armour");
            assertTrue(blocked < breachBlocked(0.8, level - 1), "breach not better at level " + level);
        }
    }

    @Test
    @DisplayName("Breach: the authored curve, share of a hit getting through 80% armour")
    void breachAuthoredCurve() throws IOException {
        double[] throughFromFive = {87.9, 92.8, 95.1, 96.3, 97.0, 97.5, 97.8, 98.1, 98.3, 98.4, 98.5, 98.6, 98.7,
            98.7, 98.8, 98.8};
        for (int i = 0; i < throughFromFive.length; i++) {
            int level = i + 5;
            assertEquals(throughFromFive[i], 100.0 * (1.0 - breachBlocked(0.8, level)), 0.06, "breach " + level);
        }
    }

    @Test
    @DisplayName("Fire Protection burn time and Blast Protection knockback climb toward 100%")
    void protections() throws IOException {
        check("fire_protection", attributeAmount("fire_protection", "minecraft:generic.burning_time"),
            maxLevel("fire_protection"), -0.15, -0.15, -1.0);
        check("blast_protection", attributeAmount("blast_protection", "minecraft:generic.explosion_knockback_resistance"),
            maxLevel("blast_protection"), 0.15, 0.15, 1.0);
    }

    @Test
    @DisplayName("Quick Charge: charge time falls toward 0 s, never reaching it")
    void quickCharge() throws IOException {
        JsonElement value = effects("quick_charge").getAsJsonObject("minecraft:crossbow_charge_time").get("value");
        // Added to the crossbow's 1.25 s; limit -1.25 = instant.
        check("quick_charge", value, maxLevel("quick_charge"), -0.25, -0.25, -1.25);
    }

    @Test
    @DisplayName("Frost Walker: radius climbs toward 16, never reaching it")
    void frostWalker() throws IOException {
        JsonElement radius = effects("frost_walker").getAsJsonArray("minecraft:location_changed").get(0)
            .getAsJsonObject().getAsJsonObject("effect").get("radius");
        check("frost_walker", radius, maxLevel("frost_walker"), 3.0, 1.0, 16.0);
    }

    @Test
    @DisplayName("Unbreaking armour: vanilla to III, then each level adds less than the last, toward 80%")
    void unbreakingArmour() throws IOException {
        JsonObject armour = effects("unbreaking").getAsJsonArray("minecraft:item_damage").get(0).getAsJsonObject();
        assertEquals("#minecraft:enchantable/armor",
            armour.getAsJsonObject("requirements").getAsJsonObject("predicate").get("items").getAsString());
        JsonElement chance = armour.getAsJsonObject("effect").get("chance");
        for (int level = 1; level <= 3; level++) {
            assertEquals(0.4 * level / (level + 1), eval(chance, level), EPS, "vanilla level " + level);
        }
        double previousStep = eval(chance, 3) - eval(chance, 2);
        for (int level = 4; level <= TOP; level++) {
            double v = eval(chance, level);
            double step = v - eval(chance, level - 1);
            assertTrue(step > 0, "not better at level " + level);
            assertTrue(step < previousStep, "level " + level + " adds as much as the level before");
            assertTrue(v < EnchantSoftCurves.UNBREAKING_ARMOUR_LIMIT, "reached 80% at level " + level);
            assertEquals(EnchantSoftCurves.unbreakingArmourSkip(level), v, EPS, "EnchantSoftCurves at level " + level);
            previousStep = step;
        }
    }

    @Test
    @DisplayName("Unbreaking tools and weapons stay vanilla: skip level/(level+1)")
    void unbreakingToolsVanilla() throws IOException {
        JsonObject tools = effects("unbreaking").getAsJsonArray("minecraft:item_damage").get(1).getAsJsonObject();
        assertEquals("minecraft:inverted", tools.getAsJsonObject("requirements").get("condition").getAsString());
        JsonElement chance = tools.getAsJsonObject("effect").get("chance");
        for (int level = 1; level <= TOP; level++) {
            assertEquals((double) level / (level + 1), eval(chance, level), EPS, "tool level " + level);
        }
    }

    @Test
    @DisplayName("each override keeps vanilla's max level")
    void maxLevelsAreVanilla() throws IOException {
        assertEquals(3, maxLevel("swift_sneak"));
        assertEquals(3, maxLevel("depth_strider"));
        assertEquals(3, maxLevel("thorns"));
        assertEquals(4, maxLevel("breach"));
        assertEquals(4, maxLevel("fire_protection"));
        assertEquals(4, maxLevel("blast_protection"));
        assertEquals(3, maxLevel("quick_charge"));
        assertEquals(2, maxLevel("frost_walker"));
        assertEquals(3, maxLevel("unbreaking"));
    }
}
