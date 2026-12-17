package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which chords go solid: only the first way between two active perks, and for good. */
class PerkSolidLinksTest {

    // solid: root - health - armour, root - speed - haste. dashed: speed ~ health, armour ~ haste, haste ~> totem,
    // armour ~ totem, speed ~ gate, root ~ gate (listed last)
    private static final PerkTree TREE = PerkTreeLoader.parse(new StringReader("""
        {"v":1,
         "classes":[{"id":"c7","name":"Tank","color":"#e8956a"},{"id":"c8","name":"Speedster","color":"#7fb4f0"}],
         "perks":[
          {"id":"root","cls":null,"name":"The Engine","desc":"","x":400,"y":400},
          {"id":"health","cls":"c7","name":"Health","desc":"","tier":1,"x":460,"y":486},
          {"id":"armour","cls":"c7","name":"Armour","desc":"","tier":2,"x":479,"y":599},
          {"id":"speed","cls":"c8","name":"Speed","desc":"","tier":1,"x":336,"y":483},
          {"id":"haste","cls":"c8","name":"Haste","desc":"","tier":2,"x":313,"y":566},
          {"id":"totem","cls":"c7","name":"Totem","desc":"","tier":3,"x":541,"y":639},
          {"id":"gate","cls":"c7","name":"Gate","desc":"","tier":1,"x":300,"y":400}],
         "links":[
          {"a":"root","b":"health","kind":"req"},
          {"a":"root","b":"speed","kind":"req"},
          {"a":"health","b":"armour","kind":"req"},
          {"a":"speed","b":"haste","kind":"req"},
          {"a":"speed","b":"health","kind":"cross"},
          {"a":"armour","b":"haste","kind":"cross"},
          {"a":"haste","b":"totem","kind":"cross","oneWay":true},
          {"a":"armour","b":"totem","kind":"cross"},
          {"a":"speed","b":"gate","kind":"cross"},
          {"a":"root","b":"gate","kind":"cross"}]}
        """));

    private static Set<String> solid(String... order) {
        return PerkSolidLinks.of(TREE, List.of(order)).stream().map(l -> l.a() + "~" + l.b()).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("perks already joined by solid links leave their dashed link dashed")
    void solidWayFirst() {
        assertEquals(Set.of(), solid("health", "speed"));
        assertEquals(Set.of(), solid("health", "armour", "speed", "haste"));
    }

    @Test
    @DisplayName("a perk reached only over a dashed link turns it solid")
    void onlyWay() {
        assertEquals(Set.of("armour~haste"), solid("health", "armour", "haste"));
        assertEquals(Set.of("armour~haste", "haste~totem"), solid("health", "armour", "haste", "totem"));
    }

    @Test
    @DisplayName("a solid way opening later leaves the dashed link solid")
    void staysSolid() {
        assertEquals(Set.of("armour~haste"), solid("health", "armour", "haste", "speed"));
    }

    @Test
    @DisplayName("two dashed ways at once: one goes solid, the Engine's first")
    void oneOfTwo() {
        assertEquals(Set.of("haste~totem"), solid("health", "armour", "speed", "haste", "totem"));
        assertEquals(Set.of("root~gate"), solid("speed", "gate"));
    }

    @Test
    @DisplayName("nothing active, or only unknown perks, turns nothing solid")
    void nothing() {
        assertEquals(Set.of(), solid());
        assertEquals(Set.of(), solid("gone"));
    }
}
