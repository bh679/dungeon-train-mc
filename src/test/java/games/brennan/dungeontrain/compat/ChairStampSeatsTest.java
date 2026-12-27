package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The placement-seat rule for Better Nether chairs (bug TEBQKCP7). */
class ChairStampSeatsTest {

    @Test
    void anyBuildingTestSkipsTheSeat() {
        assertTrue(ChairStampSeats.skipPlacementSeat(true, false, false), "inside a stamp");
        assertTrue(ChairStampSeats.skipPlacementSeat(false, true, false), "at shipyard coordinates");
        assertTrue(ChairStampSeats.skipPlacementSeat(false, false, true), "in twin space");
        assertTrue(ChairStampSeats.skipPlacementSeat(true, true, true));
    }

    @Test
    void aChairPlacedInTheOrdinaryWorldKeepsItsSeat() {
        assertFalse(ChairStampSeats.skipPlacementSeat(false, false, false));
    }
}
