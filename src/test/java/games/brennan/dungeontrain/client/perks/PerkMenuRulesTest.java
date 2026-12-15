package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkRankCost;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web page's test-mode rules as the in-game menu runs them: class visibility, layout, the Engine clock. */
class PerkMenuRulesTest {

    /** Two classes either side of the Engine: Tank (health, armour) and Speedster (speed, haste), plus a chord. */
    private static final String FIXTURE = """
        {"v":1,
         "classes":[{"id":"tank","name":"Tank","color":"#e8956a"},{"id":"speed","name":"Speedster","color":"#7fb4f0"},
                    {"id":"lover","name":"Lover","color":"#f08aa8"}],
         "perks":[
          {"id":"root","cls":null,"name":"The Engine","desc":"","x":400,"y":400},
          {"id":"health","cls":"tank","name":"Health","desc":"","tier":1,"x":500,"y":400},
          {"id":"armour","cls":"tank","name":"Armour","desc":"","tier":2,"x":600,"y":420},
          {"id":"speed","cls":"speed","name":"Speed","desc":"","tier":1,"x":300,"y":400},
          {"id":"haste","cls":"speed","name":"Haste","desc":"","tier":2,"x":200,"y":380},
          {"id":"friend","cls":"lover","name":"Friend","desc":"","tier":1,"x":400,"y":300}],
         "links":[
          {"a":"root","b":"health","kind":"req","oneWay":false},
          {"a":"health","b":"armour","kind":"req","oneWay":false},
          {"a":"root","b":"speed","kind":"req","oneWay":false},
          {"a":"speed","b":"haste","kind":"req","oneWay":false},
          {"a":"root","b":"friend","kind":"req","oneWay":false},
          {"a":"armour","b":"haste","kind":"cross","oneWay":false}]}
        """;

    private static PerkTree tree() {
        return PerkTreeLoader.parse(new StringReader(FIXTURE));
    }

    private static ClassVisibility vis(Set<String> off, String preview, Map<String, Integer> unlocks, Map<String, Integer> active, int points) {
        return new ClassVisibility(tree(), off, preview, unlocks, active, points);
    }

    private static final Set<String> ALL_OFF = Set.of("tank", "speed", "lover");

    @Test
    @DisplayName("a fresh start with no Advancement Points draws only the Engine")
    void freshStartIsDark() {
        ClassVisibility v = vis(ALL_OFF, null, Map.of(), Map.of(), 0);
        PerkTree t = tree();
        t.perks().stream().filter(p -> !p.isRoot()).forEach(p -> assertTrue(v.hidden(p), p.id()));
        assertFalse(v.hidden(t.root()));
    }

    @Test
    @DisplayName("the Activate menu draws only unlocked perks; a class with none leaves the circle")
    void activateMenuDrawsOnlyUnlocked() {
        PerkTree t = tree();
        Map<String, Integer> unlocks = Map.of("health", 1);
        // every class shown, Speedster previewed, points held: none of it brings a locked perk back
        ClassVisibility v = new ClassVisibility(t, Set.of("speed"), "speed", unlocks, Map.of(), 3).activating();
        assertFalse(v.hidden(t.root()), "the Engine always shows");
        assertFalse(v.hidden(t.perk("health").orElseThrow()));
        assertTrue(v.hidden(t.perk("armour").orElseThrow()), "locked in a shown class");
        assertTrue(v.hidden(t.perk("speed").orElseThrow()), "locked in a previewed class");
        assertTrue(v.hidden(t.perk("friend").orElseThrow()));
        assertTrue(v.onCircle("tank"));
        assertTrue(v.anchored("tank"));
        assertFalse(v.onCircle("speed"));
        assertFalse(v.onCircle("lover"));
        assertFalse(v.titleShown("lover"));
        assertTrue(v.showing(java.util.List.of("armour")).hidden(t.perk("armour").orElseThrow()),
            "a refused path does not reveal a locked star");

        ClassVisibility unlocking = new ClassVisibility(t, Set.of(), null, unlocks, Map.of(), 0);
        assertFalse(unlocking.hidden(t.perk("armour").orElseThrow()), "the death screen still shows locked perks");
        assertTrue(unlocking.onCircle("lover"));
    }

    @Test
    @DisplayName("holding Advancement Points shows the perks a line joins to the Engine, nothing further")
    void pointsRevealTheNextRing() {
        ClassVisibility v = vis(ALL_OFF, null, Map.of(), Map.of(), 1);
        PerkTree t = tree();
        assertFalse(v.hidden(t.perk("health").orElseThrow()));
        assertFalse(v.hidden(t.perk("speed").orElseThrow()));
        assertTrue(v.hidden(t.perk("armour").orElseThrow()));
        assertFalse(v.titleShown("tank"), "a hidden class is not named until a perk in it is unlocked");
    }

    @Test
    @DisplayName("an unlocked perk stays drawn, opens its neighbours by solid lines only, and names its class")
    void unlockedPerkOpensNeighbours() {
        ClassVisibility v = vis(ALL_OFF, null, Map.of("health", 1), Map.of(), 1);
        PerkTree t = tree();
        assertFalse(v.hidden(t.perk("armour").orElseThrow()), "solid neighbour");
        assertTrue(v.titleShown("tank"));
        assertFalse(v.titleLit("tank", null), "muted until a point is in the class");
        ClassVisibility withPoint = vis(ALL_OFF, null, Map.of("health", 1, "armour", 1), Map.of("health", 1), 1);
        assertTrue(withPoint.titleLit("tank", null));
        assertTrue(withPoint.hidden(t.perk("haste").orElseThrow()), "a dashed line carries active points, not unlocks");
    }

    @Test
    @DisplayName("the Classes heading shows every listed class if any is hidden, else hides them all")
    void headingTogglesEveryClass() {
        assertEquals(Set.of(), ClassVisibility.toggleAll(Set.of("tank"), ALL_OFF), "some hidden: show all");
        assertEquals(Set.of(), ClassVisibility.toggleAll(ALL_OFF, ALL_OFF), "all hidden: show all");
        assertEquals(ALL_OFF, ClassVisibility.toggleAll(Set.of(), ALL_OFF), "all shown: hide all");
    }

    @Test
    @DisplayName("the Classes heading leaves a class not listed as it was, and does not count it as hidden")
    void headingIgnoresUnlistedClasses() {
        Set<String> listed = Set.of("tank", "speed");
        assertFalse(ClassVisibility.anyOff(Set.of("lover"), listed));
        assertEquals(ALL_OFF, ClassVisibility.toggleAll(Set.of("lover"), listed));
        assertEquals(Set.of("lover"), ClassVisibility.toggleAll(ALL_OFF, listed));
    }

    @Test
    @DisplayName("previewing a hidden class draws all of it")
    void previewShowsAll() {
        ClassVisibility v = vis(ALL_OFF, "speed", Map.of(), Map.of(), 0);
        assertFalse(v.hidden(tree().perk("haste").orElseThrow()));
        assertTrue(v.ghost(tree().perk("haste").orElseThrow()));
    }

    /** The fixture with Lover's Friend off a dashed Engine line, joined by a dashed line to Tank's Health. */
    private static PerkTree gatedTree() {
        String json = FIXTURE.replace("{\"a\":\"root\",\"b\":\"friend\",\"kind\":\"req\",\"oneWay\":false}",
            "{\"a\":\"root\",\"b\":\"friend\",\"kind\":\"cross\",\"oneWay\":false},"
                + "{\"a\":\"health\",\"b\":\"friend\",\"kind\":\"cross\",\"oneWay\":false}");
        return PerkTreeLoader.parse(new StringReader(json));
    }

    @Test
    @DisplayName("a class behind a dashed Engine line draws nothing, even previewed or with points, until a neighbouring T1 unlocks")
    void gatedClassHiddenUntilNeighbour() {
        PerkTree t = gatedTree();
        PerkTree.Perk friend = t.perk("friend").orElseThrow();
        ClassVisibility shownAll = new ClassVisibility(t, Set.of(), null, Map.of(), Map.of(), 5);
        assertTrue(shownAll.hidden(friend), "shown by the player, still not revealed");
        assertFalse(shownAll.onCircle("lover"));
        assertFalse(shownAll.titleShown("lover"));
        ClassVisibility previewed = new ClassVisibility(t, Set.of("lover"), "lover", Map.of(), Map.of(), 5);
        assertTrue(previewed.hidden(friend), "a preview cannot show it");
        assertEquals(java.util.List.of("speed", "tank"),
            ClassVisibility.revealedCircleOrder(t, Map.of()).stream().map(PerkTree.PerkClass::id).toList());

        ClassVisibility revealed = new ClassVisibility(t, Set.of(), null, Map.of("health", 1), Map.of(), 0);
        assertFalse(revealed.hidden(friend));
        assertTrue(revealed.onCircle("lover"));
        assertTrue(t.reachableNow("friend", Set.of("health")::contains));
        assertEquals(3, ClassVisibility.revealedCircleOrder(t, Map.of("health", 1)).size());

        ClassVisibility revealedOff = new ClassVisibility(t, Set.of("lover"), null, Map.of("health", 1), Map.of(), 1);
        assertFalse(revealedOff.hidden(friend), "a revealed class's dashed Engine line carries unlocks, so it opens Friend");
    }

    @Test
    @DisplayName("with classes hidden, the bundled tree's visible tier 1 stars ring the Engine evenly")
    void hiddenClassesCloseTheTierOneRing() {
        PerkTree t = PerkTreeLoader.get();
        Map<String, Integer> unlocks = Map.of("stackable-book-quill", 1);
        ClassVisibility v = new ClassVisibility(t, Set.of(), null, unlocks, Map.of(), 0);
        Map<String, double[]> pos = SkyLayout.target(t, v);
        java.util.List<Double> angles = new java.util.ArrayList<>();
        for (PerkTree.PerkClass c : ClassVisibility.revealedCircleOrder(t, unlocks)) {
            PerkTree.Perk t1 = t.perksOf(c.id()).stream().filter(p -> p.tier() == 1).findFirst().orElseThrow();
            double[] xy = pos.get(t1.id());
            angles.add(Math.atan2(xy[1] - PerkTree.CENTRE, xy[0] - PerkTree.CENTRE));
        }
        assertEquals(7, angles.size(), "four classes hidden");
        angles.sort(Double::compare);
        double step = Math.PI * 2 / angles.size();
        for (int i = 0; i < angles.size(); i++) {
            double gap = SkyLayout.wrap(angles.get((i + 1) % angles.size()) - angles.get(i));
            if (gap < 0) gap += Math.PI * 2;
            assertEquals(step, gap, 1e-6, "gap " + i);
        }
    }

    @Test
    @DisplayName("classes sort anticlockwise from Lover round the Engine")
    void circleOrder() {
        assertEquals(java.util.List.of("lover", "speed", "tank"),
            ClassVisibility.circleOrder(tree()).stream().map(PerkTree.PerkClass::id).toList());
    }

    @Test
    @DisplayName("every class shown: the tree as authored, nothing moves")
    void allShownIsAuthored() {
        ClassVisibility v = vis(Set.of(), null, Map.of(), Map.of(), 0);
        assertEquals("", SkyLayout.keyOf(tree(), v));
        assertTrue(new SkyLayout().positions(tree(), v, 0).isEmpty());
    }

    @Test
    @DisplayName("one class shown: it keeps its radii and spreads no wider than a third of the circle")
    void oneClassLayout() {
        ClassVisibility v = vis(Set.of("speed", "lover"), null, Map.of(), Map.of(), 0);
        Map<String, double[]> pos = SkyLayout.target(tree(), v);
        PerkTree t = tree();
        for (String id : new String[] {"health", "armour"}) {
            PerkTree.Perk p = t.perk(id).orElseThrow();
            double[] xy = pos.get(id);
            assertEquals(p.distanceToCentre(), Math.hypot(xy[0] - 400, xy[1] - 400), 1e-6, id + " keeps its radius");
        }
        double a = Math.atan2(pos.get("health")[1] - 400, pos.get("health")[0] - 400);
        double b = Math.atan2(pos.get("armour")[1] - 400, pos.get("armour")[0] - 400);
        assertTrue(Math.abs(SkyLayout.wrap(a - b)) <= SkyLayout.MAX_SPREAD * Math.PI * 2 + 1e-9);
    }

    @Test
    @DisplayName("a new layout swings stars over the move time, then lands exactly")
    void layoutAnimates() {
        SkyLayout layout = new SkyLayout();
        PerkTree t = tree();
        layout.positions(t, vis(Set.of(), null, Map.of(), Map.of(), 0), 0);
        ClassVisibility oneShown = vis(Set.of("speed", "lover"), null, Map.of(), Map.of(), 0);
        layout.positions(t, oneShown, 1000);
        assertTrue(layout.moving());
        Map<String, double[]> end = layout.positions(t, oneShown, 1000 + SkyLayout.MOVE_MS);
        assertFalse(layout.moving());
        assertEquals(SkyLayout.target(t, oneShown).get("health")[0], end.get("health")[0], 1e-9);
    }

    @Test
    @DisplayName("the Engine clock: points spent and progress through the price run")
    void engineClock() {
        assertEquals(0, EngineClock.totalFor(0));
        assertEquals(10, EngineClock.totalFor(10), "ten ranks at 1");
        assertEquals(12, EngineClock.totalFor(11), "then 2 each");
        EngineClock.Progress p = EngineClock.progress(3);
        assertEquals(1, p.price());
        assertEquals(10, p.size());
        assertEquals(3, p.done());
        assertEquals(2, EngineClock.progress(10).price());
        assertEquals(0, EngineClock.progress(10).done(), "a new run starts empty");
        assertEquals(PerkRankCost.nextCost(55), EngineClock.progress(55).price());
    }

    @Test
    @DisplayName("a refused point's path shows its hidden stars, but only in a class already on the circle")
    void refusedPathShows() {
        PerkTree t = tree();
        // tank hidden, health unlocked: armour (locked, no points held) is hidden, tank is on the circle
        ClassVisibility v = vis(ALL_OFF, null, Map.of("health", 1), Map.of(), 0);
        PerkTree.Perk armour = t.perk("armour").orElseThrow(), haste = t.perk("haste").orElseThrow();
        assertTrue(v.hidden(armour));
        ClassVisibility shown = v.showing(java.util.List.of("armour", "health", "root", "haste"));
        assertFalse(shown.hidden(armour), "the blocker shows");
        assertTrue(shown.hidden(haste), "speedster has nothing drawn, so it isn't swung onto the circle");
        assertEquals(v.onCircle("speed"), shown.onCircle("speed"));
        assertTrue(v.showing(java.util.List.of()) == v, "nothing to show changes nothing");
    }
}
