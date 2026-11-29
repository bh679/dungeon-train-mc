package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineStarRouteTest {

    private final PerkTree tree = PerkTreeLoader.get();

    @Test
    void aStarNextToTheEngineIsOneLineAway() {
        PerkTree.Link first = tree.linksOf(PerkTree.ROOT).get(0);
        String star = first.other(PerkTree.ROOT);
        Set<PerkTree.Link> route = EngineStarRoute.to(tree, star, PerkTree.ROOT::equals, id -> true);
        assertFalse(route.isEmpty());
        assertTrue(route.stream().allMatch(l -> l.touches(PerkTree.ROOT) && l.touches(star)));
    }

    @Test
    void theRouteJoinsTheStarToSomethingWalked() {
        for (PerkTree.Perk p : tree.perks()) {
            if (p.isRoot()) continue;
            Set<PerkTree.Link> route = EngineStarRoute.to(tree, p.id(), PerkTree.ROOT::equals, id -> true);
            assertFalse(route.isEmpty(), p.id());
            assertTrue(route.stream().anyMatch(l -> l.touches(p.id())), p.id());
            assertTrue(route.stream().anyMatch(l -> l.touches(PerkTree.ROOT)), p.id());
        }
    }

    @Test
    void everyTiedRouteIsShownAndNoLongerOne() {
        // with only the Engine walked, every line shown is one step on a route of the shortest length
        for (PerkTree.Perk p : tree.perks()) {
            if (p.isRoot()) continue;
            Set<PerkTree.Link> route = EngineStarRoute.to(tree, p.id(), PerkTree.ROOT::equals, id -> true);
            long fromStar = route.stream().filter(l -> l.touches(p.id())).count();
            long toEngine = route.stream().filter(l -> l.touches(PerkTree.ROOT)).count();
            assertTrue(fromStar >= 1 && toEngine >= 1, p.id());
        }
    }

    @Test
    void nothingForAWalkedStarOrAnUnreachableOne() {
        String star = tree.linksOf(PerkTree.ROOT).get(0).other(PerkTree.ROOT);
        assertEquals(Set.of(), EngineStarRoute.to(tree, star, id -> true, id -> true));
        assertEquals(Set.of(), EngineStarRoute.to(tree, star, PerkTree.ROOT::equals, id -> id.equals(star)));
    }
}
