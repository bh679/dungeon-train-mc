package games.brennan.dungeontrain.perks;

import games.brennan.dungeonperks.perks.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerkTreeTest {

    private static final String FIXTURE = """
        {"v":1,
         "classes":[{"id":"c7","name":"Tank","color":"#e8956a"},{"id":"c8","name":"Speedster","color":"#7fb4f0"}],
         "perks":[
          {"id":"root","cls":null,"name":"The Engine","desc":"","x":400,"y":400},
          {"id":"health","cls":"c7","name":"Health","desc":"More max health.","tier":1,"x":460,"y":486},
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

    private static PerkTree tree() {
        return PerkTreeLoader.parse(new StringReader(FIXTURE));
    }

    @Test
    @DisplayName("Engine-linked perks are reachable from nothing")
    void engineLinked() {
        PerkTree t = tree();
        assertTrue(t.reachable("health", Set.of()::contains));
        assertTrue(t.reachable("speed", Set.of()::contains));
        assertFalse(t.reachable("armour", Set.of()::contains));
        assertFalse(t.reachable("root", Set.of()::contains));
    }

    @Test
    @DisplayName("a requirement neighbour unlocked opens the next star")
    void requirement() {
        PerkTree t = tree();
        assertTrue(t.reachable("armour", Set.of("health")::contains));
        assertFalse(t.reachable("armour", Set.of("speed")::contains));
    }

    @Test
    @DisplayName("dashed lines (chords) open nothing, whichever way they point")
    void chords() {
        PerkTree t = tree();
        assertFalse(t.reachable("haste", Set.of("armour")::contains));
        assertFalse(t.reachable("armour", Set.of("haste")::contains));
        assertFalse(t.reachable("totem", Set.of("haste")::contains));
        assertTrue(t.reachable("haste", Set.of("speed")::contains), "a solid line still opens it");
    }

    @Test
    @DisplayName("a Coming soon perk is crossed on the way to the perks behind it")
    void passThrough() {
        PerkTree t = tree();
        assertFalse(t.reachable("armour", Set.of()::contains));
        assertTrue(t.reachable("armour", Set.of()::contains, Set.of("health")::contains), "through Coming soon health");
        assertFalse(t.reachable("armour", Set.of()::contains, Set.of("haste")::contains), "a chord is never crossed");
        assertFalse(t.reachable("totem", Set.of()::contains, Set.of("health", "armour")::contains),
            "only solid lines carry the path");
    }

    private static final Predicate<String> NONE = Set.<String>of()::contains;

    @Test
    @DisplayName("unlock path: solid lines from the Engine, through perks holding points, all the way")
    void unlockPathMustReachEngine() {
        PerkTree t = tree();
        assertTrue(t.pathOpen("health", NONE, NONE, false), "beside the Engine");
        assertTrue(t.pathOpen("armour", Set.of("health")::contains, NONE, false));
        assertFalse(t.pathOpen("armour", NONE, NONE, false));
        assertTrue(t.pathOpen("armour", Set.of("armour", "health")::contains, NONE, false), "repeat unlock");
        assertFalse(t.pathOpen("armour", Set.of("armour", "haste")::contains, NONE, false),
            "a held neighbour cut off from the Engine opens nothing");
        assertFalse(t.pathOpen("armour", Set.of("speed", "haste")::contains, NONE, false), "dashes never carry an unlock");
        assertFalse(t.pathOpen("armour", NONE, Set.of("health")::contains, false), "a Coming soon tier 1 star counts for nothing");
        assertFalse(t.pathOpen("root", NONE, NONE, false));
        assertFalse(t.pathOpen("nope", NONE, NONE, false));
    }

    @Test
    @DisplayName("active path: solid or dashed lines from the Engine through perks with active points")
    void activePathTakesDashes() {
        PerkTree t = tree();
        assertTrue(t.pathOpen("armour", Set.of("speed", "haste")::contains, NONE, true), "speed, haste, then a dash");
        assertTrue(t.pathOpen("totem", Set.of("speed", "haste")::contains, NONE, true), "a one-way dash counts too");
        assertFalse(t.pathOpen("totem", Set.of("haste")::contains, NONE, true), "haste is cut off without speed");
        assertFalse(t.pathOpen("totem", Set.of("haste")::contains, Set.of("speed")::contains, true), "not through Coming soon tier 1");
        assertFalse(t.pathOpen("armour", NONE, NONE, true));
        assertTrue(t.pathOpen("speed", NONE, NONE, true));
    }

    @Test
    @DisplayName("Drift Gift Repaid hangs off Bonus Blocks: not reachable until Builder is revealed")
    void bundledLockedBuilderEntry() {
        PerkTree t = PerkTreeLoader.get();
        assertTrue(PerkRegistry.isBuilt("drift-chance"), "Drift Chance is live");
        assertFalse(PerkRegistry.isBuilt("own-carriage-return"), "Own Carriage Return is locked");
        assertTrue(t.linksOf("drift-gift-repaid").stream().anyMatch(l -> l.touches("bonus-blocks")), "it hangs off Bonus Blocks");
        assertFalse(t.reachable("drift-gift-repaid", Set.of()::contains));
        assertFalse(t.reachableNow("drift-gift-repaid", Set.of()::contains), "Builder is hidden until revealed");
        assertFalse(t.reachableNow("drift-gift-repaid", Set.of("speed")::contains), "Builder stays hidden behind Speed alone");
        assertTrue(t.reachableNow("drift-gift-repaid", Set.of("see-trade-values")::contains));
    }

    private static final String GATED = """
        {"v":1,
         "classes":[{"id":"ct","name":"Tank","color":"#e8956a"},{"id":"cw","name":"Warlock","color":"#7f7fe0"},
                    {"id":"ca","name":"Alchemist","color":"#5fc8e0"},{"id":"ck","name":"Knight","color":"#d9534f"}],
         "perks":[
          {"id":"root","cls":null,"name":"The Engine","desc":"","x":400,"y":400},
          {"id":"health","cls":"ct","name":"Health","desc":"","tier":1,"x":460,"y":486},
          {"id":"damage","cls":"ck","name":"Damage","desc":"","tier":1,"x":500,"y":420},
          {"id":"throw","cls":"cw","name":"Throwables","desc":"","tier":1,"x":500,"y":380},
          {"id":"pot","cls":"ca","name":"Stack Potions","desc":"","tier":1,"x":480,"y":340},
          {"id":"kill","cls":"cw","name":"Kill Buff","desc":"","tier":2,"x":580,"y":380}],
         "links":[
          {"a":"root","b":"health","kind":"req","oneWay":false},
          {"a":"root","b":"damage","kind":"req","oneWay":false},
          {"a":"root","b":"throw","kind":"cross","oneWay":false},
          {"a":"root","b":"pot","kind":"cross","oneWay":false},
          {"a":"damage","b":"throw","kind":"cross","oneWay":false},
          {"a":"throw","b":"pot","kind":"cross","oneWay":false},
          {"a":"throw","b":"kill","kind":"req","oneWay":false}]}
        """;

    @Test
    @DisplayName("a dashed Engine line hides a class until a tier 1 joined to it is unlocked, then carries unlocks")
    void gatedClassRevealedByNeighbour() {
        PerkTree t = PerkTreeLoader.parse(new StringReader(GATED));
        assertTrue(t.gatedT1(t.perk("throw").orElseThrow()));
        assertTrue(t.gatedT1(t.perk("pot").orElseThrow()));
        assertFalse(t.gatedT1(t.perk("health").orElseThrow()));
        assertFalse(t.gatedT1(t.perk("kill").orElseThrow()), "only tier 1 perks are gated");

        Predicate<String> none = Set.<String>of()::contains;
        assertFalse(t.classRevealed("cw", none));
        assertTrue(t.classRevealed("ct", none), "a class off a solid line always shows");
        assertFalse(t.reachableNow("throw", none));
        assertFalse(t.reachableNow("kill", none));

        assertFalse(t.classRevealed("cw", Set.of("health")::contains), "Tank is not joined to Warlock");
        Predicate<String> knight = Set.of("damage")::contains;
        assertTrue(t.classRevealed("cw", knight));
        assertTrue(t.reachableNow("throw", knight), "the dashed Engine line carries once revealed");
        assertFalse(t.classRevealed("ca", knight), "Alchemist waits for Warlock");

        Predicate<String> chain = Set.of("damage", "throw")::contains;
        assertTrue(t.classRevealed("ca", chain));
        assertTrue(t.reachableNow("pot", chain));
        assertTrue(t.reachableNow("kill", chain));

        PerkTree.Link engineToThrow = t.linksOf("throw").stream().filter(l -> l.touches(PerkTree.ROOT)).findFirst().orElseThrow();
        PerkTree.Link damageToThrow = t.linksOf("throw").stream().filter(l -> l.touches("damage")).findFirst().orElseThrow();
        assertFalse(t.carriesUnlock(engineToThrow, none), "hidden class: its dashed Engine line carries nothing");
        assertTrue(t.carriesUnlock(engineToThrow, knight), "revealed: its dashed Engine line carries unlocks");
        assertFalse(t.carriesUnlock(damageToThrow, knight), "other dashed lines never carry unlocks");
    }

    @Test
    @DisplayName("the bundled tree hides Crafter, Builder, Warlock and Alchemist behind their neighbours")
    void bundledGatedClasses() {
        PerkTree t = PerkTreeLoader.get();
        Set<String> gated = new java.util.TreeSet<>();
        for (PerkTree.Perk p : t.perks()) if (t.gatedT1(p)) gated.add(p.id());
        assertEquals(Set.of("craft-level-stats", "bonus-blocks", "throwables", "stack-potions"), gated);
        assertFalse(t.reachableNow("craft-level-stats", Set.<String>of()::contains));
        assertTrue(t.reachableNow("craft-level-stats", Set.of("health")::contains), "Tank reveals Crafter");
        assertTrue(t.reachableNow("stack-potions", Set.of("friendliness")::contains), "Lover reveals Alchemist");
    }

    @Test
    @DisplayName("Eating Speed sits on Sprint Hunger's old star: Speedster tier 2, opened by Speed, leading to both sprint perks")
    void bundledEatingSpeed() {
        PerkTree t = PerkTreeLoader.get();
        PerkRegistry.bootstrap();
        assertFalse(PerkRegistry.isKnown("sprint-hunger"));
        assertTrue(PerkRegistry.isBuilt("cooking-time"));
        PerkTree.Perk eating = t.perk("cooking-time").orElseThrow();
        assertEquals("c8", eating.cls());
        assertEquals(2, eating.tier());
        assertTrue(t.reachableNow("cooking-time", Set.of("speed")::contains));
        assertTrue(t.reachableNow("sprint-speed", Set.of("speed", "cooking-time")::contains));
        assertTrue(t.reachableNow("sprint-jump", Set.of("speed", "cooking-time")::contains));
    }

    @Test
    @DisplayName("Cooking Time is built and opens from Healing or Craft Level Stats along a solid line, not from Eating Speed")
    void bundledCookingTime() {
        PerkTree t = PerkTreeLoader.get();
        PerkRegistry.bootstrap();
        assertTrue(PerkRegistry.isBuilt("cook-time"));
        assertTrue(t.reachableNow("cook-time", id -> !id.equals("cook-time") && !id.equals("craft-level-stats")),
            "Healing's solid line opens it");
        assertFalse(t.reachableNow("cook-time", id -> !Set.of("cook-time", "craft-level-stats", "healing").contains(id)),
            "Eating Speed's line is dashed");
        assertTrue(t.reachableNow("cook-time", Set.of("health", "craft-level-stats")::contains));
        assertFalse(t.reachableNow("cook-time", Set.of("health")::contains), "a dashed line alone does not open it");
    }

    @Test
    @DisplayName("with every built perk holding points, every built perk in the bundled tree can take more")
    void bundledTreeHasNoUnfillablePerk() {
        PerkTree t = PerkTreeLoader.get();
        PerkRegistry.bootstrap();
        Predicate<String> all = id -> true;
        for (PerkTree.Perk p : t.perks()) {
            if (p.isRoot() || !PerkRegistry.isBuilt(p.id())) continue;
            assertTrue(t.reachableNow(p.id(), all), p.id() + " has no solid path");
            assertTrue(t.activeReachable(p.id(), all), p.id() + " has no path");
        }
    }

    @Test
    @DisplayName("with only built perks holding points (Coming soon stars empty), every built perk can still take more")
    void bundledTreeStrandsNothingBehindComingSoon() {
        PerkTree t = PerkTreeLoader.get();
        PerkRegistry.bootstrap();
        Predicate<String> built = PerkRegistry::isBuilt;
        for (PerkTree.Perk p : t.perks()) {
            if (p.isRoot() || !built.test(p.id())) continue;
            assertTrue(t.reachableNow(p.id(), built), p.id() + " has no solid path");
            assertTrue(t.activeReachable(p.id(), built), p.id() + " has no path");
        }
    }

    @Test
    @DisplayName("with nothing held, active points reach only the Engine's own stars (no Coming soon shortcut to Luck)")
    void bundledActiveStartsAtTheEngine() {
        PerkTree t = PerkTreeLoader.get();
        PerkRegistry.bootstrap();
        Set<String> engineStars = new java.util.TreeSet<>();
        for (PerkTree.Link l : t.linksOf(PerkTree.ROOT)) engineStars.add(l.other(PerkTree.ROOT));
        Set<String> open = new java.util.TreeSet<>();
        for (PerkTree.Perk p : t.perks()) {
            if (!p.isRoot() && PerkRegistry.isBuilt(p.id()) && t.activeReachable(p.id(), id -> false)) open.add(p.id());
        }
        assertTrue(engineStars.containsAll(open), "opened off the Engine: " + open);
        assertFalse(open.contains("luck"));
        assertFalse(open.contains("drift-gift-repaid"));
    }

    @Test
    @DisplayName("Luck takes active points only once Chest Sense and Bigger Backpacks hold some")
    void luckNeedsItsPathHeld() {
        PerkTree t = PerkTreeLoader.get();
        PerkRegistry.bootstrap();
        assertFalse(t.activeReachable("luck", Set.of("chest-sense")::contains));
        assertFalse(t.activeReachable("luck", Set.of("bigger-backpacks")::contains));
        assertTrue(t.activeReachable("luck", Set.of("bigger-backpacks", "chest-sense")::contains));
    }

    @Test
    @DisplayName("a dashed line touching a Coming soon star carries no active point")
    void dashedLineSkipsComingSoon() {
        PerkTree t = tree(); // root ── speed ── haste ┄ armour ── health ── root
        Predicate<String> armourUnbuilt = "armour"::equals;
        // haste is reached from speed over a solid line; armour (Coming soon) does not open it over the dash
        assertFalse(t.pathOpen("haste", Set.<String>of()::contains, armourUnbuilt, true));
        assertTrue(t.pathOpen("haste", Set.of("speed")::contains, armourUnbuilt, true));
        // a Coming soon star still passes points along solid lines
        assertTrue(t.pathOpen("health", Set.<String>of()::contains, armourUnbuilt, true));
    }

    @Test
    @DisplayName("a Coming soon tier 1 star never stands in for held points")
    void comingSoonTierOneNeverCounts() {
        PerkTree t = tree(); // root ── speed(t1) ── haste(t2); root ── health(t1) ── armour(t2)
        Predicate<String> none = Set.<String>of()::contains;
        assertFalse(t.pathOpen("haste", none, "speed"::equals, false), "unbuilt tier 1 Speed opens nothing");
        assertFalse(t.pathOpen("haste", none, "speed"::equals, true));
        assertTrue(t.pathOpen("haste", Set.of("speed")::contains, "speed"::equals, false), "held, it counts like any star");
        assertTrue(t.reachableNow("armour", Set.of("health")::contains));
        assertTrue(PerkBlockingPath.forUnlock(t, "haste", none, "speed"::equals).path().isEmpty(),
            "the hint never runs through a Coming soon tier 1 star");
    }

    @Test
    @DisplayName("bundled tree: Bonus Blocks is Builder's tier 1 and Drift Chance (live) its tier 2; Drift Gift Repaid needs a real neighbour; Persuade Enemy is built, so it no longer passes points for free")
    void bundledDriftChanceIsBuilderTierTwo() {
        PerkTree t = PerkTreeLoader.get();
        PerkRegistry.bootstrap();
        Predicate<String> none = Set.<String>of()::contains;
        assertTrue(PerkRegistry.isBuilt("drift-chance"));
        assertEquals(2, t.perk("drift-chance").orElseThrow().tier());
        assertTrue(PerkRegistry.isBuilt("bonus-blocks"));
        assertEquals(1, t.perk("bonus-blocks").orElseThrow().tier());
        assertFalse(t.reachableNow("drift-gift-repaid", none));
        assertFalse(t.activeReachable("drift-gift-repaid", none));
        assertTrue(t.reachableNow("drift-gift-repaid", Set.of("see-trade-values")::contains));
        assertTrue(t.activeReachable("drift-gift-repaid", Set.of("bigger-backpacks")::contains));
        // Persuade Enemy is built, so the way past it needs points in it (or in Village Hero)
        assertTrue(PerkRegistry.isBuilt("persuade-enemy"));
        assertFalse(t.activeReachable("restock-villager", Set.of("see-trade-values")::contains));
        assertTrue(t.activeReachable("restock-villager", Set.of("see-trade-values", "persuade-enemy")::contains));
        assertTrue(t.activeReachable("restock-villager", Set.of("see-trade-values", "reduced-reduction")::contains));
    }

    @Test
    @DisplayName("a perk removed from the tree (Gift Live Eye) is gone, and a saved unlock of it costs nothing")
    void removedPerkIsHarmless() {
        PerkTree t = PerkTreeLoader.get();
        assertTrue(t.perk("gift-live-eye").isEmpty());
        assertEquals(t.unlockCostOf(java.util.Map.of("vote-weight", 1)),
            t.unlockCostOf(java.util.Map.of("vote-weight", 1, "gift-live-eye", 2)));
        assertFalse(t.reachableNow("gift-live-eye", Set.of()::contains));
    }

    @Test
    @DisplayName("costs follow the tier and sum over the unlocked set")
    void costs() {
        PerkTree t = tree();
        assertEquals(1, t.perk("health").orElseThrow().unlockCost());
        assertEquals(2, t.perk("armour").orElseThrow().unlockCost());
        assertEquals(3, t.perk("totem").orElseThrow().unlockCost());
        assertEquals(6, t.unlockCostOf(Set.of("health", "armour", "totem", "not-a-perk")));
    }

    @Test
    @DisplayName("the class title hangs off the Engine-linked perk")
    void firstPerk() {
        assertEquals("health", tree().firstPerkOf("c7").orElseThrow().id());
    }

    @Test
    @DisplayName("a floating star, a bad id or a moved root is refused")
    void validation() {
        assertThrows(IllegalArgumentException.class, () -> PerkTreeLoader.parse(new StringReader(FIXTURE.replace("\"x\":400,\"y\":400", "\"x\":10,\"y\":400"))));
        assertThrows(IllegalArgumentException.class, () -> PerkTreeLoader.parse(new StringReader(FIXTURE.replace("\"id\":\"haste\"", "\"id\":\"Haste\""))));
        String floating = FIXTURE.replace("{\"a\":\"root\",\"b\":\"speed\",\"kind\":\"req\",\"oneWay\":false},", "")
            .replace("{\"a\":\"speed\",\"b\":\"haste\",\"kind\":\"req\",\"oneWay\":false},", "");
        assertThrows(IllegalArgumentException.class, () -> PerkTreeLoader.parse(new StringReader(floating)));
    }

    @Test
    @DisplayName("the bundled tree parses, sits on the Engine, and knows every registered perk")
    void bundled() {
        PerkTree t = PerkTreeLoader.get();
        assertTrue(t.perks().size() > 10, "bundled tree loaded");
        assertEquals(PerkTree.CENTRE, t.root().x());
        PerkRegistry.bootstrap();
        for (String id : PerkRegistry.ids()) {
            if (id.startsWith("perk-registry-test")) continue; // PerkRegistryTest's own fixtures
            assertTrue(t.perk(id).isPresent(), "registered perk missing from tree.json: " + id);
        }
        for (PerkTree.Perk p : t.perks()) {
            if (!p.isRoot()) assertTrue(p.cls() != null && t.perkClass(p.cls()).isPresent(), p.id() + " has a class");
        }
    }

    @Test
    @DisplayName("a perk's Engine Star lift is optional (0 when absent), and the root or a wild value is refused")
    void lift() {
        assertEquals(0.0, tree().perk("health").orElseThrow().lift());
        String lifted = FIXTURE.replace("\"name\":\"Health\",", "\"name\":\"Health\",\"lift\":-37.5,");
        assertEquals(-37.5, PerkTreeLoader.parse(new StringReader(lifted)).perk("health").orElseThrow().lift());
        String rootLifted = FIXTURE.replace("\"name\":\"The Engine\",", "\"name\":\"The Engine\",\"lift\":5,");
        assertThrows(IllegalArgumentException.class, () -> PerkTreeLoader.parse(new StringReader(rootLifted)));
        String wild = FIXTURE.replace("\"name\":\"Health\",", "\"name\":\"Health\",\"lift\":401,");
        assertThrows(IllegalArgumentException.class, () -> PerkTreeLoader.parse(new StringReader(wild)));
        PerkTree moved = PerkTreeLoader.parse(new StringReader(lifted)).withPositions(java.util.Map.of("health", new double[] {1, 2}));
        assertEquals(-37.5, moved.perk("health").orElseThrow().lift(), "withPositions keeps the lift");
    }

    @Test
    @DisplayName("a perk's own 3D place is optional, three numbers in range, never on the root")
    void at3d() {
        assertTrue(tree().perk("health").orElseThrow().at3d() == null);
        String placed = FIXTURE.replace("\"name\":\"Health\",", "\"name\":\"Health\",\"at3d\":[10.5,-20,30],");
        assertEquals(new PerkTree.Point3d(10.5, -20, 30), PerkTreeLoader.parse(new StringReader(placed)).perk("health").orElseThrow().at3d());
        for (String bad : new String[] {"[1,2]", "[1,2,401]", "\"x\""}) {
            String json = FIXTURE.replace("\"name\":\"Health\",", "\"name\":\"Health\",\"at3d\":" + bad + ",");
            assertThrows(IllegalArgumentException.class, () -> PerkTreeLoader.parse(new StringReader(json)), bad);
        }
        String root = FIXTURE.replace("\"name\":\"The Engine\",", "\"name\":\"The Engine\",\"at3d\":[1,2,3],");
        assertThrows(IllegalArgumentException.class, () -> PerkTreeLoader.parse(new StringReader(root)));
        PerkTree moved = PerkTreeLoader.parse(new StringReader(placed)).withPositions(java.util.Map.of("health", new double[] {1, 2}));
        assertEquals(new PerkTree.Point3d(10.5, -20, 30), moved.perk("health").orElseThrow().at3d(), "withPositions keeps at3d");
    }
}
