package games.brennan.dungeontrain.trainperks;

import games.brennan.dungeonperks.perks.PerkState;
import games.brennan.dungeonperks.perks.PerkTree;
import games.brennan.dungeonperks.perks.PerkTreeLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppleNeedTest {

    // Engine -> health -> armour, Engine -> speed -> haste (all solid lines).
    private static final String FIXTURE = """
        {"v":1,
         "classes":[{"id":"c7","name":"Tank","color":"#e8956a"},{"id":"c8","name":"Speedster","color":"#7fb4f0"}],
         "perks":[
          {"id":"root","cls":null,"name":"The Engine","desc":"","x":400,"y":400},
          {"id":"health","cls":"c7","name":"Health","desc":"","tier":1,"x":460,"y":486},
          {"id":"armour","cls":"c7","name":"Armour","desc":"","tier":2,"x":479,"y":599},
          {"id":"speed","cls":"c8","name":"Speed","desc":"","tier":1,"x":336,"y":483},
          {"id":"haste","cls":"c8","name":"Haste","desc":"","tier":2,"x":313,"y":566}],
         "links":[
          {"a":"root","b":"health","kind":"req","oneWay":false},
          {"a":"root","b":"speed","kind":"req","oneWay":false},
          {"a":"health","b":"armour","kind":"req","oneWay":false},
          {"a":"speed","b":"haste","kind":"req","oneWay":false}]}
        """;

    private static final PerkTree TREE = PerkTreeLoader.parse(new StringReader(FIXTURE));
    private static final Predicate<String> ALL_BUILT = id -> true;

    private static int open(Map<String, Integer> unlocks, Map<String, Integer> active) {
        return AppleNeed.openRanks(PerkState.of(unlocks, active), TREE, ALL_BUILT);
    }

    @Test
    @DisplayName("nothing unlocked: no ranks to buy")
    void nothingUnlocked() {
        assertEquals(0, open(Map.of(), Map.of()));
    }

    @Test
    @DisplayName("an unlocked perk's empty ranks are open, up to its unlock level")
    void unlockedEmpty() {
        assertEquals(3, open(Map.of("health", 3), Map.of()));
        assertEquals(1, open(Map.of("health", 3), Map.of("health", 2)));
    }

    @Test
    @DisplayName("every rank bought: nothing open")
    void allFull() {
        assertEquals(0, open(Map.of("health", 2, "armour", 1), Map.of("health", 2, "armour", 1)));
    }

    @Test
    @DisplayName("a star behind another fillable star counts")
    void behindFillable() {
        assertEquals(3, open(Map.of("health", 1, "armour", 2), Map.of()));
    }

    @Test
    @DisplayName("a star behind a locked perk does not count")
    void behindLocked() {
        assertEquals(0, open(Map.of("armour", 2), Map.of()));
        assertEquals(0, open(Map.of("haste", 4), Map.of()));
    }

    @Test
    @DisplayName("an unbuilt (Coming soon) perk takes no ranks; a tier 1 one lets no path through")
    void unbuilt() {
        Predicate<String> healthUnbuilt = id -> !"health".equals(id);
        PerkState s = PerkState.of(Map.of("health", 2, "armour", 2), Map.of());
        assertEquals(0, AppleNeed.openRanks(s, TREE, healthUnbuilt), "Coming soon tier 1 Health opens nothing behind it");
        assertEquals(0, AppleNeed.openRanks(s, TREE, id -> !Set.of("health", "armour").contains(id)));
    }

    @Test
    @DisplayName("remaining cost follows the rank price runs")
    void remainingCost() {
        assertEquals(0, AppleNeed.remainingCost(5, 0));
        assertEquals(3, AppleNeed.remainingCost(0, 3));
        // ranks 9 and 10 cost 1 each, ranks 11 and 12 cost 2 each
        assertEquals(1 + 1 + 2 + 2, AppleNeed.remainingCost(8, 4));
    }

    @Test
    @DisplayName("balance plus carried apples covering the rest counts as done")
    void covered() {
        assertTrue(AppleNeed.covered(6, 6, 0));
        assertTrue(AppleNeed.covered(6, 2, 4));
        assertFalse(AppleNeed.covered(6, 2, 3));
        assertTrue(AppleNeed.covered(0, 0, 0));
    }
}
