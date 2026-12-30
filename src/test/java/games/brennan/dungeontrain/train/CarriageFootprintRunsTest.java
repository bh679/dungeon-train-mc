package games.brennan.dungeontrain.train;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class CarriageFootprintRunsTest {

    @Test
    void anUnbrokenTrainIsOneRun() {
        assertEquals(List.of(5), CarriageFootprint.runEnds(List.of(0, 3, 6, 9, 12), 3, 2));
        assertEquals(List.of(1), CarriageFootprint.runEnds(List.of(42), 3, 2));
        assertEquals(List.of(), CarriageFootprint.runEnds(List.of(), 3, 2));
    }

    @Test
    void oneMissingGroupIsNotABreak() {
        // anchor 6 absent for a tick: still one run, so nothing on it reads as open track
        assertEquals(List.of(4), CarriageFootprint.runEnds(List.of(0, 3, 9, 12), 3, 2));
    }

    @Test
    void twoMissingGroupsSplitTheTrain() {
        // anchors 6 and 9 absent
        assertEquals(List.of(2, 4), CarriageFootprint.runEnds(List.of(0, 3, 12, 15), 3, 2));
        // two players far apart, and a third further still
        assertEquals(List.of(2, 4, 5), CarriageFootprint.runEnds(List.of(-30, -27, 0, 3, 300), 3, 2));
    }

    @Test
    void aDuplicateAnchorStaysInItsRun() {
        assertEquals(List.of(4), CarriageFootprint.runEnds(List.of(0, 3, 3, 6), 3, 2));
    }
}
