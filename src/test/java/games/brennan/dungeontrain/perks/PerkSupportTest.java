package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerkSupportTest {

    // top (3) - left (2) solid, top ~ right (2) dashed, top - peer (3), top - base (1); left - base, right - base
    private static final String FIXTURE = """
        {"v":1,
         "classes":[{"id":"c7","name":"Tank","color":"#e8956a"}],
         "perks":[
          {"id":"root","cls":null,"name":"The Engine","desc":"","x":400,"y":400},
          {"id":"base","cls":"c7","name":"Base","desc":"","tier":1,"x":460,"y":486},
          {"id":"left","cls":"c7","name":"Left","desc":"","tier":2,"x":479,"y":599},
          {"id":"right","cls":"c7","name":"Right","desc":"","tier":2,"x":336,"y":483},
          {"id":"peer","cls":"c7","name":"Peer","desc":"","tier":3,"x":313,"y":566},
          {"id":"orphan","cls":"c7","name":"Orphan","desc":"","tier":2,"x":320,"y":600},
          {"id":"top","cls":"c7","name":"Top","desc":"","tier":3,"x":541,"y":639}],
         "links":[
          {"a":"root","b":"base","kind":"req","oneWay":false},
          {"a":"base","b":"left","kind":"req","oneWay":false},
          {"a":"base","b":"right","kind":"req","oneWay":false},
          {"a":"base","b":"top","kind":"req","oneWay":false},
          {"a":"left","b":"top","kind":"req","oneWay":false},
          {"a":"left","b":"orphan","kind":"req","oneWay":false},
          {"a":"top","b":"right","kind":"cross","oneWay":false},
          {"a":"top","b":"peer","kind":"req","oneWay":false}]}
        """;

    private static final PerkTree TREE = PerkTreeLoader.parse(new StringReader(FIXTURE));

    private static ToIntFunction<String> points(Map<String, Integer> held) {
        return id -> held.getOrDefault(id, 0);
    }

    private static PerkSupport next(String id, Map<String, Integer> held) {
        return PerkSupport.next(TREE, id, points(held), other -> true);
    }

    @Test
    @DisplayName("points 1 to 5 need 1, 6 to 10 need 2, 11 needs 3")
    void needed() {
        assertEquals(0, PerkSupport.needed(0));
        assertEquals(1, PerkSupport.needed(1));
        assertEquals(1, PerkSupport.needed(5));
        assertEquals(2, PerkSupport.needed(6));
        assertEquals(2, PerkSupport.needed(10));
        assertEquals(3, PerkSupport.needed(11));
    }

    @Test
    @DisplayName("only the tier below counts, over solid and dashed lines, added up")
    void totals() {
        assertEquals(Set.of("left", "right"), PerkSupport.supporters(TREE, "top"));
        assertFalse(next("top", Map.of("base", 9, "peer", 9)).met(), "two tiers down and the same tier don't count");
        assertTrue(next("top", Map.of("right", 1)).met(), "a dashed line counts");
        assertTrue(next("top", Map.of("top", 4, "left", 1)).met(), "the fifth point");
        assertFalse(next("top", Map.of("top", 5, "left", 1)).met(), "the sixth point");
        assertTrue(next("top", Map.of("top", 5, "left", 1, "right", 1)).met(), "one in each adds up to 2");
        assertTrue(next("top", Map.of("top", 5, "left", 2)).met(), "or both in one");
        assertEquals(new PerkSupport(6, 2, 2, 1, List.of("left", "right")), next("top", Map.of("top", 5, "left", 1)));
    }

    @Test
    @DisplayName("tier 1, and a perk with nothing built one tier down, have no rule")
    void exempt() {
        assertTrue(next("base", Map.of("base", 50)).met());
        assertTrue(next("orphan", Map.of("orphan", 50)).met());
        assertTrue(PerkSupport.next(TREE, "top", points(Map.of("top", 50)), id -> false).met(), "Coming soon perks can't hold points");
        assertFalse(PerkSupport.next(TREE, "top", points(Map.of("right", 5)), "left"::equals).met(), "only built ones are counted");
    }

    @Test
    @DisplayName("the real tree: only Aura and Cooking Time have no tier 1 to lean on")
    void realTreeExempt() {
        PerkTree tree = PerkTreeLoader.get();
        Set<String> bare = new TreeSet<>();
        for (PerkTree.Perk p : tree.perks()) {
            if (p.tier() > 1 && PerkSupport.supporters(tree, p.id()).isEmpty()) bare.add(p.id());
        }
        assertEquals(Set.of("aura", "cooking-time"), bare);
    }

    @Test
    @DisplayName("the real tree: every built perk can still be unlocked, and filled, starting from nothing")
    void realTreeReachable() {
        PerkTree tree = PerkTreeLoader.get();
        PerkRegistry.bootstrap();
        Map<String, Integer> unlocks = new HashMap<>();
        Map<String, Integer> active = new HashMap<>();
        for (int round = 0; round < tree.perks().size(); round++) {
            for (PerkTree.Perk p : tree.perks()) {
                if (p.isRoot() || !PerkRegistry.isBuilt(p.id())) continue;
                if (PerkSupport.unlockBlock(tree, p.id(), points(unlocks)) == PerkSupport.Block.NONE) unlocks.merge(p.id(), 1, Integer::sum);
                if (PerkSupport.activeBlock(tree, p.id(), points(active)) == PerkSupport.Block.NONE) active.merge(p.id(), 1, Integer::sum);
            }
        }
        for (PerkTree.Perk p : tree.perks()) {
            if (p.isRoot() || !PerkRegistry.isBuilt(p.id())) continue;
            assertTrue(unlocks.getOrDefault(p.id(), 0) > 5, "unlock " + p.id());
            assertTrue(active.getOrDefault(p.id(), 0) > 5, "fill " + p.id());
        }
    }

    @Test
    @DisplayName("the real tree: Live Armour's sixth point needs a second point in tier 2, the path only its first unlock")
    void liveArmour() {
        PerkTree tree = PerkTreeLoader.get();
        Map<String, Integer> held = new HashMap<>(Map.of("stackable-book-quill", 1, "fav-author", 1, "live-eye-armour", 5));
        assertEquals(PerkSupport.Block.SUPPORT, PerkSupport.activeBlock(tree, "live-eye-armour", points(held)));
        assertEquals(PerkSupport.Block.SUPPORT, PerkSupport.unlockBlock(tree, "live-eye-armour", points(held)));
        held.put("armour", 1); // dashed, and cut off from the Engine: later unlocks don't ask for a path
        assertEquals(PerkSupport.Block.NONE, PerkSupport.unlockBlock(tree, "live-eye-armour", points(held)));
        assertEquals(PerkSupport.Block.NONE, PerkSupport.activeBlock(tree, "live-eye-armour", points(held)));
        assertEquals(PerkSupport.Block.PATH, PerkSupport.unlockBlock(tree, "live-eye-armour", points(Map.of("armour", 1))),
            "a dashed line never opens the first unlock");
    }

    @Test
    @DisplayName("what is shown: every linked tier 2 star, with a red line to each and none between them")
    void shownOnTheStars() {
        PerkTree tree = PerkTreeLoader.get();
        Map<String, Integer> held = Map.of("stackable-book-quill", 1, "fav-author", 1, "live-eye-armour", 5);
        PerkBlockingPath b = PerkBlockingPath.forSupport(tree, "live-eye-armour", points(held), id -> true);
        assertEquals(Set.of("fav-author", "vote-weight", "armour"), Set.copyOf(b.blockers()));
        assertTrue(b.hasLink("armour", "live-eye-armour"));
        assertTrue(b.hasLink("live-eye-armour", "vote-weight"));
        assertFalse(b.hasLink("fav-author", "vote-weight"));
        assertEquals(List.of("fav-author"), PerkBlockingPath.forSupport(tree, "live-eye-armour", points(held), "fav-author"::equals).blockers());
        assertTrue(PerkBlockingPath.forSupport(tree, "health", points(Map.of()), id -> true).isEmpty());
    }
}
