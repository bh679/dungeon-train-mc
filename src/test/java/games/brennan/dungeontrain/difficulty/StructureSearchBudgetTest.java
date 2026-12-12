package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static games.brennan.dungeontrain.difficulty.StructureSearchBudget.SEARCH_BUDGET_MS;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StructureSearchBudgetTest {

    @AfterEach
    void clear() {
        StructureSearchBudget.end();
    }

    @Test
    void noSearchRunningIsNeverSpent() {
        assertFalse(StructureSearchBudget.isSpent(Long.MAX_VALUE));
        assertFalse(StructureSearchBudget.wasCut());
    }

    @Test
    void spentOnlyOnceTheLimitRunsOut() {
        StructureSearchBudget.begin(1_000L);
        assertFalse(StructureSearchBudget.isSpent(1_000L + SEARCH_BUDGET_MS - 1));
        assertFalse(StructureSearchBudget.wasCut());
        assertTrue(StructureSearchBudget.isSpent(1_000L + SEARCH_BUDGET_MS));
        assertTrue(StructureSearchBudget.wasCut());
    }

    @Test
    void beginResetsAStaleSearch() {
        StructureSearchBudget.begin(0L);
        assertTrue(StructureSearchBudget.isSpent(SEARCH_BUDGET_MS * 5));
        StructureSearchBudget.begin(SEARCH_BUDGET_MS * 5);
        assertFalse(StructureSearchBudget.wasCut());
        assertFalse(StructureSearchBudget.isSpent(SEARCH_BUDGET_MS * 5 + 1));
    }

    @Test
    void endClearsTheLimit() {
        StructureSearchBudget.begin(0L);
        assertTrue(StructureSearchBudget.isSpent(SEARCH_BUDGET_MS));
        StructureSearchBudget.end();
        assertFalse(StructureSearchBudget.isSpent(Long.MAX_VALUE));
        assertFalse(StructureSearchBudget.wasCut());
    }

    @Test
    void eachThreadHasItsOwnLimit() throws InterruptedException {
        StructureSearchBudget.begin(0L);
        AtomicBoolean otherSpent = new AtomicBoolean(true);
        Thread other = new Thread(() -> otherSpent.set(StructureSearchBudget.isSpent(Long.MAX_VALUE)));
        other.start();
        other.join();
        assertFalse(otherSpent.get());
        assertTrue(StructureSearchBudget.isSpent(SEARCH_BUDGET_MS));
    }
}
