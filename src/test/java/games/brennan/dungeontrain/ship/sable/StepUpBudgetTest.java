package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StepUpBudgetTest {

    private static final double MOB_STEP = 0.6;
    private static final double SIXTEENTH = 0.0625;

    @Test
    void oneSlabFits() {
        assertTrue(new StepUpBudget().take(0.5625, MOB_STEP));
    }

    @Test
    void repeatedStepsStopAtTheStepHeight() {
        StepUpBudget budget = new StepUpBudget();
        double lifted = 0.0;
        for (int pass = 0; pass < 40; pass++) {
            if (budget.take(SIXTEENTH, MOB_STEP)) lifted += SIXTEENTH;
        }
        assertTrue(lifted <= MOB_STEP, "lifted " + lifted);
        assertTrue(lifted > MOB_STEP - SIXTEENTH, "lifted " + lifted);
    }

    @Test
    void aRefusedStepLeavesTheRestUsable() {
        StepUpBudget budget = new StepUpBudget();
        assertTrue(budget.take(0.25, MOB_STEP));
        assertFalse(budget.take(0.5, MOB_STEP));
        assertTrue(budget.take(0.25, MOB_STEP));
    }

    @Test
    void theNextSweepStartsFresh() {
        StepUpBudget budget = new StepUpBudget();
        assertTrue(budget.take(0.5625, MOB_STEP));
        assertFalse(budget.take(0.5625, MOB_STEP));
        budget.reset();
        assertTrue(budget.take(0.5625, MOB_STEP));
    }

    @Test
    void exactlyTheStepHeightFits() {
        StepUpBudget budget = new StepUpBudget();
        for (int step = 0; step < 16; step++) assertTrue(budget.take(SIXTEENTH, 1.0));
        assertFalse(budget.take(SIXTEENTH, 1.0));
    }

    @Test
    void aStepWithNoLiftIsFree() {
        StepUpBudget budget = new StepUpBudget();
        assertTrue(budget.take(0.6, MOB_STEP));
        assertTrue(budget.take(0.0, MOB_STEP));
    }
}
