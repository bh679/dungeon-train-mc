package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PerkRetiredTest {

    private static final Predicate<String> KNOWN = Set.of("health", "speed")::contains;

    @Test
    void nothingRetiredIsANoOp() {
        PerkRetired.Result r = PerkRetired.retire(Map.of("health", 3, "speed", 1), KNOWN);
        assertFalse(r.changed());
        assertEquals(0, r.refund());
        assertEquals(Map.of("health", 3, "speed", 1), r.kept());
    }

    @Test
    void removedPerkRanksAreDroppedAndTheirCostComesBack() {
        Map<String, Integer> active = new LinkedHashMap<>();
        active.put("health", 4);
        active.put("live-eye-safe-duration", 3);
        PerkRetired.Result r = PerkRetired.retire(active, KNOWN);
        assertTrue(r.changed());
        assertEquals(Map.of("health", 4), r.kept());
        assertEquals(PerkRankCost.totalCost(7) - PerkRankCost.totalCost(4), r.refund());
    }

    @Test
    void onlyRemovedPerksGiveEverythingBack() {
        PerkRetired.Result r = PerkRetired.retire(Map.of("extra-journal", 2), KNOWN);
        assertTrue(r.kept().isEmpty());
        assertEquals(PerkRankCost.totalCost(2), r.refund());
    }

    @Test
    void emptyStateIsEmpty() {
        PerkRetired.Result r = PerkRetired.retire(Map.of(), KNOWN);
        assertFalse(r.changed());
        assertTrue(r.kept().isEmpty());
    }

    @Test
    void sprintHungerComesBackAndEatingSpeedIsKept() {
        PerkRetired.Result r = PerkRetired.retire(Map.of("sprint-hunger", 3, "cooking-time", 2));
        assertEquals(Map.of("cooking-time", 2), r.kept());
        assertEquals(PerkRankCost.totalCost(5) - PerkRankCost.totalCost(2), r.refund());
    }
}
