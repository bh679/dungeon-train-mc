package games.brennan.dungeontrain.client.consign;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OfferPagesTest {

    @Test
    void countsWholePagesAndNeverZero() {
        assertEquals(1, OfferPages.count(0, 3));
        assertEquals(1, OfferPages.count(1, 3));
        assertEquals(1, OfferPages.count(3, 3));
        assertEquals(2, OfferPages.count(4, 3));
        assertEquals(2, OfferPages.count(6, 3));
        assertEquals(3, OfferPages.count(7, 3));
    }

    @Test
    void clampStepsBackWhenTheLastPageEmpties() {
        assertEquals(2, OfferPages.clamp(2, 7, 3));
        // The only offer on page 3 was accepted: 6 left, back to page 2.
        assertEquals(1, OfferPages.clamp(2, 6, 3));
        assertEquals(0, OfferPages.clamp(5, 0, 3));
        assertEquals(0, OfferPages.clamp(-1, 7, 3));
    }

    @Test
    void rejectsNonPositivePageSize() {
        assertThrows(IllegalArgumentException.class, () -> OfferPages.count(4, 0));
    }
}
