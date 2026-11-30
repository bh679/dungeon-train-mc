package games.brennan.dungeontrain.trader.consign;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ConsignmentBooksTest {

    @Test
    void pagesJoinWithABlankLineAndBlankPagesDrop() {
        assertEquals("Pearls\n\nor shells", ConsignmentBooks.join(List.of("  Pearls ", "", "   ", "or shells")));
    }

    @Test
    void anEmptyBookHasNoTerms() {
        assertNull(ConsignmentBooks.join(List.of("", "  ")));
        assertNull(ConsignmentBooks.join(List.of()));
    }

    @Test
    void paneIdsRoundTripAndBadIdsFallBackToBuy() {
        for (ConsignmentPane p : ConsignmentPane.values()) assertEquals(p, ConsignmentPane.byId(p.ordinal()));
        assertEquals(ConsignmentPane.BUY_VIEW, ConsignmentPane.byId(-1));
        assertEquals(ConsignmentPane.BUY_VIEW, ConsignmentPane.byId(99));
        assertEquals(ConsignmentAction.SELECT, ConsignmentAction.byId(99));
    }
}
