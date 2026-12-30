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

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("a gap splits the train only between two players' windows")
    void windowRunEnds_onlyBetweenWindows() {
        List<NeedWindow> two = List.of(new NeedWindow(-20, 24), new NeedWindow(100, 144));
        List<NeedWindow> one = List.of(new NeedWindow(-20, 24));
        // two players far apart: the resting middle is a real break
        assertEquals(List.of(2, 4), CarriageFootprint.windowRunEnds(List.of(0, 3, 120, 123), 3, 2, two));
        // one rider with a pinned stub far behind (unsaved tail groups): one stretch
        assertEquals(List.of(4), CarriageFootprint.windowRunEnds(List.of(-90, -87, 0, 3), 3, 2, one));
        // nobody near, or groups still surfacing at world load: one stretch
        assertEquals(List.of(4), CarriageFootprint.windowRunEnds(List.of(0, 3, 30, 33), 3, 2, List.of()));
        // a hole inside one window is not a leading face either
        assertEquals(List.of(4), CarriageFootprint.windowRunEnds(List.of(-18, -15, 0, 3), 3, 2, one));
        // a stub between two windows: every break lies between different windows
        assertEquals(List.of(2, 3, 5), CarriageFootprint.windowRunEnds(List.of(0, 3, 60, 120, 123), 3, 2, two));
        // a stub behind the rear window of two: joined to it
        assertEquals(List.of(3, 5), CarriageFootprint.windowRunEnds(List.of(-90, 0, 3, 120, 123), 3, 2, two));
        assertEquals(List.of(), CarriageFootprint.windowRunEnds(List.of(), 3, 2, two));
    }
}
