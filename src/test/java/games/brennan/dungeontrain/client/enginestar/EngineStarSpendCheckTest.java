package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.client.perks.PathDenial;
import games.brennan.dungeontrain.client.perks.PerkMenuSnapshot;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EngineStarSpendCheckTest {

    private final PerkTree tree = PerkTreeLoader.get();

    /** A tier 1 joined to The Engine by a solid line: open to a first point. */
    private PerkTree.Perk firstStep() {
        return tree.perks().stream()
            .filter(p -> !p.isRoot() && tree.activeReachable(p.id(), other -> false))
            .findFirst().orElseThrow();
    }

    @Test
    void lockedPerkIsRefused() {
        PerkTree.Perk p = firstStep();
        PerkMenuSnapshot s = new PerkMenuSnapshot(Map.of(), Map.of(), 0, 10);
        assertEquals(EngineStarSpendCheck.LOCKED, EngineStarSpendCheck.refusal(tree, s, p));
    }

    @Test
    void fullPerkIsRefused() {
        PerkTree.Perk p = firstStep();
        PerkMenuSnapshot s = new PerkMenuSnapshot(Map.of(p.id(), 1), Map.of(p.id(), 1), 0, 10);
        assertEquals(EngineStarSpendCheck.FULL, EngineStarSpendCheck.refusal(tree, s, p));
    }

    @Test
    void noActivePointsIsRefused() {
        PerkTree.Perk p = firstStep();
        PerkMenuSnapshot s = new PerkMenuSnapshot(Map.of(p.id(), 1), Map.of(), 0, 0);
        assertEquals(EngineStarSpendCheck.NO_ACTIVE, EngineStarSpendCheck.refusal(tree, s, p));
    }

    @Test
    void unlockedReachableAffordableGoesIn() {
        PerkTree.Perk p = firstStep();
        PerkMenuSnapshot s = new PerkMenuSnapshot(Map.of(p.id(), 1), Map.of(), 0, 10);
        assertNull(EngineStarSpendCheck.refusal(tree, s, p));
    }

    @Test
    void tooLittleInTheTierBelowIsRefused() {
        PerkTree.Perk p = tree.perk("live-eye-armour").orElseThrow();
        Map<String, Integer> active = Map.of("stackable-book-quill", 1, "fav-author", 1, p.id(), 5);
        PerkMenuSnapshot s = new PerkMenuSnapshot(Map.of(p.id(), 6), active, 0, 10);
        assertEquals(PathDenial.SUPPORT_KEY, EngineStarSpendCheck.refusal(tree, s, p));
    }
}
