package games.brennan.dungeontrain.client.dhperf;

import games.brennan.dungeontrain.client.dhperf.DhPerformanceLadder.Sample;
import games.brennan.dungeontrain.client.dhperf.DhPerformanceLadder.State;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DhPerformanceLadderTest {

    private static final double NO_CAP = 0;
    private static final double NO_SERVER = -1;

    private static Sample fps(double fps) {
        return new Sample(fps, NO_CAP, NO_SERVER, 0);
    }

    private static Sample tick(double fps, double tickMs, int windows) {
        return new Sample(fps, NO_CAP, tickMs, windows);
    }

    @Test
    void lowFrameRateWalksOneTwoFourAndNeverStopsBuilding() {
        State s = State.UNTOUCHED;
        s = DhPerformanceLadder.next(s, fps(20));
        assertEquals(1, s.step());
        s = DhPerformanceLadder.next(s, fps(20));
        assertEquals(2, s.step());
        s = DhPerformanceLadder.next(s, fps(20));
        assertEquals(4, s.step());
        assertTrue(s.building(), "a low frame rate alone never stops building");
        assertEquals(s, DhPerformanceLadder.next(s, fps(20)), "nothing left to lower");
    }

    @Test
    void lowTickRateWalksTwoThreeAndNeverStopsDrawing() {
        State s = State.UNTOUCHED;
        assertEquals(s, DhPerformanceLadder.next(s, tick(50, 60, 1)), "one slow window is not enough");
        s = DhPerformanceLadder.next(s, tick(50, 60, 2));
        assertEquals(2, s.step());
        s = DhPerformanceLadder.next(s, tick(50, 60, 3));
        assertEquals(3, s.step());
        assertTrue(s.drawing());
        assertEquals(s, DhPerformanceLadder.next(s, tick(50, 60, 4)));
    }

    @Test
    void middlingFrameRateChangesNothing() {
        for (State s : new State[] {State.UNTOUCHED, State.WEAK_START, new State(1, true, true, -1)}) {
            assertEquals(s, DhPerformanceLadder.next(s, fps(45)));
        }
    }

    @Test
    void climbsOneStepAtATimeWhenThereIsRoom() {
        State s = DhPerformanceLadder.next(State.WEAK_START, fps(90));
        assertEquals(1, s.step());
        assertTrue(s.trial(), "a climb is a trial");
        s = DhPerformanceLadder.next(s, fps(90));
        assertEquals(0, s.step());
        assertTrue(s.trial());
        s = DhPerformanceLadder.next(s, fps(90));
        assertEquals(new State(0, true, true, -1), s, "the raise held, so it is kept and settled");
        assertEquals(s, DhPerformanceLadder.next(s, fps(90)));
    }

    @Test
    void aRaiseThatDoesNotHoldTheHighBarIsUndoneForGood() {
        State s = DhPerformanceLadder.next(State.WEAK_START, fps(90));   // 2 -> 1, on trial
        s = DhPerformanceLadder.next(s, fps(45));                        // playable, but not the high bar
        assertEquals(new State(2, true, true, 1), s, "back down, level 1 marked failed, settled");
        assertEquals(s, DhPerformanceLadder.next(s, fps(90)), "never tried again");
        assertEquals(s, DhPerformanceLadder.next(s, fps(45)), "and a middling frame rate leaves it be");
    }

    @Test
    void aRaiseWithASlowServerIsUndone() {
        State s = DhPerformanceLadder.next(State.WEAK_START, tick(90, 20, 0));
        assertTrue(s.trial());
        s = DhPerformanceLadder.next(s, tick(90, 60, 1));                // one slow window is enough in a trial
        assertEquals(new State(2, true, true, 1), s);
    }

    @Test
    void raisingWaitsForAWindowOnTheTrain() {
        Sample offTrain = fps(90).withOnTrain(false);
        assertEquals(State.WEAK_START, DhPerformanceLadder.next(State.WEAK_START, offTrain), "no climb off the train");

        State trial = DhPerformanceLadder.next(State.WEAK_START, fps(90));
        assertEquals(trial, DhPerformanceLadder.next(trial, fps(45).withOnTrain(false)),
            "a trial is not judged in a dimensional carriage or off the train");
        assertEquals(trial, DhPerformanceLadder.next(trial, offTrain), "nor kept there");
        assertEquals(new State(2, true, true, 1), DhPerformanceLadder.next(trial, fps(45)), "back on the train it is judged");
    }

    @Test
    void loweringDoesNotWaitForTheTrain() {
        assertEquals(1, DhPerformanceLadder.next(State.UNTOUCHED, fps(20).withOnTrain(false)).step());
        assertEquals(2, DhPerformanceLadder.next(State.UNTOUCHED, tick(90, 60, 2).withOnTrain(false)).step());
    }

    @Test
    void aSettledMachineIsNotLoweredByAMiddlingFrameRate() {
        State kept = new State(0, true, true, -1);
        assertEquals(kept, DhPerformanceLadder.next(kept, fps(45)), "only a trial needs the high bar");
    }

    @Test
    void stopsClimbingAtAStepThatDroppedUnderTheBar() {
        State s = DhPerformanceLadder.next(State.WEAK_START, fps(90));   // 2 -> 1
        s = DhPerformanceLadder.next(s, fps(20));                        // 1 failed -> 2
        assertEquals(2, s.step());
        assertEquals(s, DhPerformanceLadder.next(s, fps(90)), "never back to a step that failed");
    }

    @Test
    void neverClimbsWhileTheServerIsSlowOrSomethingIsOff() {
        assertEquals(State.WEAK_START, DhPerformanceLadder.next(State.WEAK_START, tick(90, 60, 1)));
        State noBuilding = new State(2, false, true, -1);
        assertEquals(noBuilding, DhPerformanceLadder.next(noBuilding, fps(90)));
        assertEquals(State.ALL_OFF, DhPerformanceLadder.next(State.ALL_OFF, fps(90)));
    }

    @Test
    void barsFollowAFrameRateCap() {
        // Capped at 30: a steady 30 is neither low nor a reason to lower; it is as high as it can go.
        Sample capped = new Sample(30, 30, NO_SERVER, 0);
        assertFalse(DhPerformanceLadder.lowFps(capped));
        assertTrue(DhPerformanceLadder.highFps(capped));
        assertTrue(DhPerformanceLadder.lowFps(new Sample(20, 30, NO_SERVER, 0)));
        // Vsync at 60: 58 counts as room to climb, 50 does not.
        assertTrue(DhPerformanceLadder.highFps(new Sample(58, 60, NO_SERVER, 0)));
        assertFalse(DhPerformanceLadder.highFps(new Sample(50, 60, NO_SERVER, 0)));
        // Nothing measured is not a low frame rate.
        assertFalse(DhPerformanceLadder.lowFps(fps(0)));
    }

    @Test
    void stateSurvivesSavingAndBadTextIsRejected() {
        for (State s : new State[] {State.UNTOUCHED, State.WEAK_START, State.ALL_OFF, new State(2, false, true, 1),
                new State(1, true, true, -1, true)}) {
            assertEquals(s, State.decode(s.encode()));
        }
        assertEquals(new State(2, true, true, 1), State.decode("2,1,1,1"), "text saved before trials existed");
        assertNull(State.decode(null));
        assertNull(State.decode(""));
        assertNull(State.decode("2,1,1"));
        assertNull(State.decode("a,b,c,d"));
        assertEquals(2, State.decode("9,1,1,-1").quality(), "out-of-range quality is clamped");
    }
}
