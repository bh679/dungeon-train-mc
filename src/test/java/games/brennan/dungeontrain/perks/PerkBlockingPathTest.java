package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerkBlockingPathTest {

    // root - health - armour, root - speed - haste (solid); armour ~ haste, haste ~> totem (dashed)
    private static final String FIXTURE = """
        {"v":1,
         "classes":[{"id":"c7","name":"Tank","color":"#e8956a"},{"id":"c8","name":"Speedster","color":"#7fb4f0"}],
         "perks":[
          {"id":"root","cls":null,"name":"The Engine","desc":"","x":400,"y":400},
          {"id":"health","cls":"c7","name":"Health","desc":"","tier":1,"x":460,"y":486},
          {"id":"armour","cls":"c7","name":"Armour","desc":"","tier":2,"x":479,"y":599},
          {"id":"speed","cls":"c8","name":"Speed","desc":"","tier":1,"x":336,"y":483},
          {"id":"haste","cls":"c8","name":"Haste","desc":"","tier":2,"x":313,"y":566},
          {"id":"totem","cls":"c7","name":"Totem","desc":"","tier":3,"x":541,"y":639}],
         "links":[
          {"a":"root","b":"health","kind":"req","oneWay":false},
          {"a":"root","b":"speed","kind":"req","oneWay":false},
          {"a":"health","b":"armour","kind":"req","oneWay":false},
          {"a":"speed","b":"haste","kind":"req","oneWay":false},
          {"a":"armour","b":"haste","kind":"cross","oneWay":false},
          {"a":"haste","b":"totem","kind":"cross","oneWay":true}]}
        """;

    private static final PerkTree TREE = PerkTreeLoader.parse(new StringReader(FIXTURE));
    private static final Predicate<String> NONE = Set.<String>of()::contains;

    private static Predicate<String> of(String... ids) {
        return Set.of(ids)::contains;
    }

    @Test
    @DisplayName("unlock: the locked parent is the one blocker, the path runs back to the Engine")
    void directParent() {
        PerkBlockingPath b = PerkBlockingPath.forUnlock(TREE, "armour", NONE, NONE);
        assertEquals(List.of("armour", "health", "root"), b.path());
        assertEquals(List.of("health"), b.blockers());
        assertTrue(b.hasLink("health", "armour"));
        assertTrue(b.hasLink("root", "health"));
        assertFalse(b.hasLink("speed", "haste"));
    }

    @Test
    @DisplayName("an open path has nothing to show")
    void openPath() {
        assertTrue(PerkBlockingPath.forUnlock(TREE, "armour", of("health"), NONE).isEmpty());
        assertTrue(PerkBlockingPath.forUnlock(TREE, "health", NONE, NONE).isEmpty());
        assertTrue(PerkBlockingPath.forUnlock(TREE, "root", NONE, NONE).isEmpty());
        assertTrue(PerkBlockingPath.forUnlock(TREE, "nope", NONE, NONE).isEmpty());
    }

    @Test
    @DisplayName("unlock never crosses a dashed line; with no solid way through there is nothing to show")
    void unlockIgnoresDashes() {
        PerkBlockingPath b = PerkBlockingPath.forUnlock(TREE, "haste", of("health", "armour"), NONE);
        assertEquals(List.of("haste", "speed", "root"), b.path(), "not over the dashed line from armour");
        assertEquals(List.of("speed"), b.blockers());
        assertTrue(PerkBlockingPath.forUnlock(TREE, "totem", NONE, NONE).isEmpty());
    }

    @Test
    @DisplayName("active: dashed lines count, a chain two deep shows both blockers")
    void activeChain() {
        PerkBlockingPath b = PerkBlockingPath.forActive(TREE, "totem", NONE, NONE);
        assertEquals(List.of("totem", "haste", "speed", "root"), b.path(), "the shortest way in");
        assertEquals(List.of("haste", "speed"), b.blockers());
        assertTrue(PerkBlockingPath.forActive(TREE, "haste", of("health", "armour"), NONE).isEmpty(),
            "the dashed line from armour carries active points");
    }

    @Test
    @DisplayName("active: the path ends on the nearest star already holding points")
    void endsOnNearestOpen() {
        PerkBlockingPath b = PerkBlockingPath.forActive(TREE, "totem", of("health", "armour"), NONE);
        assertEquals(List.of("totem", "haste", "armour"), b.path());
        assertEquals(List.of("haste"), b.blockers());
    }

    @Test
    @DisplayName("a Coming soon star is crossed but never flagged")
    void passThrough() {
        assertTrue(PerkBlockingPath.forActive(TREE, "totem", NONE, of("haste")).isEmpty(),
            "a dashed line touching a Coming soon star carries nothing, so there is no way through");
        PerkBlockingPath through = PerkBlockingPath.forActive(TREE, "totem", NONE, of("speed"));
        assertFalse(through.path().contains("speed"), "a Coming soon tier 1 star is routed round, never through");
        assertEquals(List.of("totem", "haste", "armour", "health", "root"), through.path());
    }

    @Test
    @DisplayName("the bundled tree's Luck hint names Chest Sense and Bigger Backpacks, not the unbuilt Builder stars")
    void luckHint() {
        PerkTree t = PerkTreeLoader.get();
        PerkRegistry.bootstrap();
        PerkBlockingPath b = PerkBlockingPath.forActive(t, "luck", NONE, id -> !PerkRegistry.isBuilt(id));
        assertEquals(List.of("luck", "chest-sense", "bigger-backpacks", "root"), b.path());
        assertEquals(List.of("chest-sense", "bigger-backpacks"), b.blockers());
    }
}
