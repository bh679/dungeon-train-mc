package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerkEffectsViewTest {

    @Test
    void oneNeverShowsEach() {
        for (int n : new int[] {0, 1, 3, 4, 10}) assertFalse(PerkEffectsView.showEach(PerkEffectsView.ONE, n));
    }

    @Test
    void eachAlwaysShowsEach() {
        for (int n : new int[] {0, 1, 3, 4, 10}) assertTrue(PerkEffectsView.showEach(PerkEffectsView.EACH, n));
    }

    @Test
    void fewShowsEachUntilFourThenCollapses() {
        assertTrue(PerkEffectsView.showEach(PerkEffectsView.FEW, 1));
        assertTrue(PerkEffectsView.showEach(PerkEffectsView.FEW, 3));
        assertFalse(PerkEffectsView.showEach(PerkEffectsView.FEW, 4));
        assertFalse(PerkEffectsView.showEach(PerkEffectsView.FEW, 10));
    }

    @Test
    void unknownViewIsOne() {
        assertFalse(PerkEffectsView.showEach("bogus", 1));
        assertFalse(PerkEffectsView.showEach(null, 1));
    }

    @Test
    void defaultIsFew() {
        assertEquals(PerkEffectsView.FEW, PerkEffectsView.DEFAULT);
        assertTrue(PerkEffectsView.IDS.contains(PerkEffectsView.DEFAULT));
    }
}
