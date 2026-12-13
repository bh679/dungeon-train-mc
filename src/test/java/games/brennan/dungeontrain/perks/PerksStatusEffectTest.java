package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerksStatusEffectTest {

    private static final String FIXTURE = """
        {"v":1,
         "classes":[{"id":"c7","name":"Tank","color":"#e8956a"},{"id":"c8","name":"Speedster","color":"#7fb4f0"}],
         "perks":[
          {"id":"root","cls":null,"name":"The Engine","desc":"","x":400,"y":400},
          {"id":"armour","cls":"c7","name":"Armour","desc":"","tier":2,"x":479,"y":599},
          {"id":"health","cls":"c7","name":"Health","desc":"","tier":1,"x":460,"y":486},
          {"id":"speed","cls":"c8","name":"Speed","desc":"","tier":1,"x":336,"y":483},
          {"id":"haste","cls":"c8","name":"Haste","desc":"","tier":2,"x":313,"y":566}],
         "links":[
          {"a":"root","b":"health","kind":"req","oneWay":false},
          {"a":"root","b":"speed","kind":"req","oneWay":false},
          {"a":"health","b":"armour","kind":"req","oneWay":false},
          {"a":"speed","b":"haste","kind":"req","oneWay":false}]}
        """;

    private static final PerkTree TREE = PerkTreeLoader.parse(new StringReader(FIXTURE));

    /** Health has a stat from rank 1; Speed's stat only shows from rank 3; the rest have none. */
    private static List<PerkStats.Stat> stats(String perkId) {
        return switch (perkId) {
            case "health" -> List.of(new PerkStats.Stat("hp", n -> n > 0 ? PerkStats.num(n, PerkStats.Unit.PLAIN) : null));
            case "speed" -> List.of(new PerkStats.Stat("spd", n -> n >= 3 ? PerkStats.num(n, PerkStats.Unit.PLAIN) : null));
            case "root" -> List.of(new PerkStats.Stat("r", n -> PerkStats.num(1, PerkStats.Unit.PLAIN)));
            default -> List.of();
        };
    }

    private static boolean shows(PerkState state) {
        return PerksStatusEffect.showsAny(TREE, state, PerksStatusEffectTest::stats);
    }

    @Test
    @DisplayName("shown only while a held perk has something to show")
    void showsAny() {
        assertFalse(shows(PerkState.EMPTY));
        assertFalse(shows(PerkState.of(Map.of("health", 3), Map.of())));
        assertFalse(shows(PerkState.of(Map.of(), Map.of("health", 2))));
        assertTrue(shows(PerkState.of(Map.of("health", 3), Map.of("health", 1))));
        // held, but nothing in its panel
        assertFalse(shows(PerkState.of(Map.of("armour", 2), Map.of("armour", 2))));
        assertFalse(shows(PerkState.of(Map.of("speed", 2), Map.of("speed", 2))));
        assertTrue(shows(PerkState.of(Map.of("speed", 3), Map.of("speed", 3))));
        // not in the tree, or the root
        assertFalse(shows(PerkState.of(Map.of("gone", 2), Map.of("gone", 2))));
        assertFalse(shows(PerkState.of(Map.of("root", 1), Map.of("root", 1))));
    }

    @Test
    @DisplayName("adds, keeps, re-levels, replaces a timed copy, removes")
    void decide() {
        assertEquals(PerksStatusEffect.Action.ADD, PerksStatusEffect.decide(false, false, -1, 1));
        assertEquals(PerksStatusEffect.Action.NONE, PerksStatusEffect.decide(true, true, 0, 1));
        assertEquals(PerksStatusEffect.Action.NONE, PerksStatusEffect.decide(true, true, 2, 3));
        assertEquals(PerksStatusEffect.Action.ADD, PerksStatusEffect.decide(true, true, 1, 3));
        assertEquals(PerksStatusEffect.Action.ADD, PerksStatusEffect.decide(true, false, 0, 1));
        assertEquals(PerksStatusEffect.Action.REMOVE, PerksStatusEffect.decide(true, true, 0, 0));
        assertEquals(PerksStatusEffect.Action.NONE, PerksStatusEffect.decide(false, false, -1, 0));
    }

    @Test
    @DisplayName("a rank shows as its level, capped where the level byte would wrap")
    void amplifier() {
        assertEquals(0, PerksStatusEffect.amplifier(1));
        assertEquals(4, PerksStatusEffect.amplifier(5));
        assertEquals(PerksStatusEffect.MAX_LEVEL - 1, PerksStatusEffect.amplifier(500));
    }

    @Test
    @DisplayName("lines go by class, nearest the Engine first, held perks only")
    void lineOrder() {
        PerkState state = PerkState.of(Map.of("armour", 2, "health", 3, "haste", 1, "speed", 1),
            Map.of("armour", 2, "health", 3, "haste", 1));
        PerksEffectLines.Listing listing = PerksEffectLines.of(TREE, state, 12);
        assertEquals(List.of("health:3", "armour:2", "haste:1"),
            listing.lines().stream().map(l -> l.perk().id() + ":" + l.rank()).toList());
        assertEquals(0, listing.more());
    }

    @Test
    @DisplayName("a long list is cut and the rest counted")
    void cutOff() {
        Map<String, Integer> all = Map.of("armour", 1, "health", 1, "haste", 1, "speed", 1);
        PerksEffectLines.Listing listing = PerksEffectLines.of(TREE, PerkState.of(all, all), 3);
        assertEquals(2, listing.lines().size());
        assertEquals(2, listing.more());
        assertEquals(4, PerksEffectLines.of(TREE, PerkState.of(all, all), 4).lines().size());
    }
}
