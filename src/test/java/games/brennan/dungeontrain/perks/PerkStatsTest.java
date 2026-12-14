package games.brennan.dungeontrain.perks;

import games.brennan.dungeontrain.perks.PerkStats.Num;
import games.brennan.dungeontrain.perks.PerkStats.Unit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerkStatsTest {

    private static double at(String perk, String stat, int points) {
        PerkStats.Stat s = PerkStats.of(perk).stream().filter(x -> x.id().equals(stat)).findFirst().orElseThrow();
        return ((Num) s.valueAt(points)).value();
    }

    @Test
    @DisplayName("every perk with stats is built and in the tree")
    void statsBelongToBuiltTreePerks() throws Exception {
        try (var tin = PerkTreeLoader.class.getResourceAsStream(PerkTreeLoader.RESOURCE)) {
            PerkTree tree = PerkTreeLoader.parse(new InputStreamReader(tin, StandardCharsets.UTF_8));
            for (String id : PerkStats.perkIds()) {
                if (id.startsWith("test-")) continue;
                assertTrue(tree.perk(id).isPresent(), "stats for perk not in the tree: " + id);
                assertTrue(BuiltPerks.isBuilt(id), "stats for a perk that is not built: " + id);
            }
        }
    }

    @Test
    @DisplayName("icon chips: crafter enchant perks list their items in order; a perk without a list has none")
    void iconLists() {
        assertEquals(List.of("minecraft:enchanting_table", "minecraft:anvil"),
            PerkStats.icons("enchant-max").stream().map(Object::toString).toList());
        assertEquals(PerkStats.icons("enchant-max"), PerkStats.icons("enchant-cost"));
        List<String> bonus = PerkStats.icons("enchant-bonus").stream().map(Object::toString).toList();
        assertEquals(9, bonus.size());
        assertEquals("minecraft:diamond_helmet", bonus.get(0));
        assertTrue(bonus.contains("minecraft:diamond_hoe"));
        assertEquals(List.of("minecraft:snowball", "minecraft:egg", "minecraft:wind_charge", "minecraft:slime_ball",
                "minecraft:fire_charge", "minecraft:magma_cream"),
            PerkStats.icons("throwables").stream().map(Object::toString).toList());
        assertTrue(PerkStats.icons("test-no-such-perk").isEmpty());
    }

    @Test
    @DisplayName("Live Eye Safe Duration starts both windows at the relay's 10 minutes")
    void liveEyeWindowsHaveBase() {
        assertEquals(10.0, at("live-eye-safe-duration", "protected", 0), 1e-9);
        assertEquals(10.0, at("live-eye-safe-duration", "community_vote", 0), 1e-9);
        assertEquals(12.5, at("live-eye-safe-duration", "protected", 1), 1e-9);
        assertEquals(12.5, at("live-eye-safe-duration", "community_vote", 1), 1e-9);
    }

    @Test
    @DisplayName("chips read the effect code's own numbers")
    void chipsMatchEffects() {
        assertEquals(1.0, at("vote-weight", "vote_weight", 0), 1e-9);
        assertEquals(3.0, at("vote-weight", "vote_weight", 2), 1e-9);
        assertEquals(100.0, at("cooking-time", "eat_time", 0), 1e-9);
        assertEquals(80.0, at("cooking-time", "eat_time", 1), 1e-9);
        assertEquals(1.0, at("pet-health", "pet_health", 1), 1e-9);
        assertEquals(1.0, at("restock-villager", "restocks", 1), 1e-9);
        assertEquals(1.0, at("good-gifter", "gift_strength", 0), 1e-9);
    }

    @Test
    @DisplayName("Tank, Speedster and Builder chips read their effects' numbers")
    void lastFourClassChips() {
        assertEquals(2.0, at("armour", "armour", 1), 1e-9);
        assertEquals(3.0, at("hunger", "stack", 1), 1e-9);
        assertEquals(5.0, at("hunger", "stack", 2), 1e-9);
        assertEquals(60.0, at("healing", "heals_every", 1), 1e-9);
        assertEquals(5.0, at("healing", "heals_every", 10), 1e-9);
        assertEquals(1.0, at("healing", "heals_every", 20), 1e-9);
        assertEquals(2.0, at("healing", "heals", 30), 1e-9);
        assertEquals(0.9, at("healing", "every", 30), 0.05);
        assertEquals(27.9, at("totem", "cooldown", 1), 1e-9);
        assertEquals(1.2, at("haste", "mining", 1), 1e-9);
        assertEquals(-10.0, at("sprint-hunger", "sprint_hunger", 1), 1e-9);
        assertEquals(-19.0, at("sprint-hunger", "sprint_hunger", 2), 1e-9);
        assertEquals(5.0, at("sprint-speed", "sprint_speed", 1), 1e-9);
        assertEquals(0.1, at("sprint-jump", "jump_distance", 1), 1e-9);
        assertEquals(-19.0, at("wind-resistance", "wind_push", 2), 1e-9);
        assertEquals(35.0, at("drift-gift-repaid", "repaid", 1), 1e-9);
        assertEquals(40.0, at("drift-gift-repaid", "repaid", 2), 1e-9);
        assertEquals(11.8, at("drift-chance", "drift_groups", 1), 1e-9);
        assertEquals(13.564, at("drift-chance", "drift_groups", 2), 1e-9);
    }

    @Test
    @DisplayName("every stat id has an English label")
    void everyStatHasALabel() throws Exception {
        try (var in = PerkStatsTest.class.getResourceAsStream("/assets/dungeontrain/lang/en_us.json")) {
            var lang = com.google.gson.JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (String id : PerkStats.perkIds()) {
                if (id.startsWith("test-")) continue;
                for (PerkStats.Stat s : PerkStats.of(id)) {
                    assertTrue(lang.has("gui.dungeontrain.perks.stat." + s.id()), "no label for stat " + s.id() + " of " + id);
                }
            }
        }
    }

    @Test
    @DisplayName("heart stats are in hit points and drawn as icons")
    void heartsAreIcons() {
        Num n = (Num) PerkStats.of("pet-health").get(0).valueAt(1);
        assertEquals(Unit.HEARTS, n.unit());
        assertTrue(n.unit().isIcon());
        assertFalse(Unit.PERCENT.isIcon());
    }

    @Test
    @DisplayName("registering a stat id again replaces it, and bad ids are refused")
    void registerReplacesAndValidates() {
        PerkStats.register("test-perk", "a", r -> PerkStats.num(r, Unit.PLAIN));
        PerkStats.register("test-perk", "a", r -> PerkStats.num(r * 2, Unit.PLAIN));
        List<PerkStats.Stat> s = PerkStats.of("test-perk");
        assertEquals(1, s.size());
        assertEquals(6.0, ((Num) s.get(0).valueAt(3)).value(), 1e-9);
        assertEquals(0.0, ((Num) s.get(0).valueAt(-4)).value(), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> PerkStats.register("test-perk", "Bad Id", r -> PerkStats.num(0, Unit.PLAIN)));
    }
}
