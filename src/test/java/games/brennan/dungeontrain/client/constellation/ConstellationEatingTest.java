package games.brennan.dungeontrain.client.constellation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ConstellationEatingTest {

    private static final int EAT = 16; // a fast food: 0.8 s

    /** Eat for {@code ticks} ticks of a {@link #EAT}-tick apple. */
    private static ConstellationEating eaten(int ticks) {
        ConstellationEating e = new ConstellationEating();
        for (int t = 0; t <= ticks; t++) e.tick(true, EAT - t, EAT);
        return e;
    }

    @Test
    void notEatingHoldsNothingOpen() {
        ConstellationEating e = new ConstellationEating();
        e.tick(false, 0, 0);
        assertFalse(e.active());
        assertEquals(0f, e.progress(0f));
    }

    @Test
    void progressFollowsTheEat() {
        assertEquals(0f, eaten(0).progress(0f), 1e-6);
        assertEquals(0.5f, eaten(8).progress(0f), 1e-6);
        assertEquals(1f, eaten(EAT).progress(0f), 1e-6);
        assertTrue(eaten(4).progress(0.5f) > eaten(4).progress(0f));
    }

    @Test
    void stoppingEarlyLetsGoAtOnce() {
        ConstellationEating e = eaten(8);
        e.tick(false, 0, 0);
        assertFalse(e.active());
    }

    @Test
    void finishingHoldsOpenForTheCarpet() {
        ConstellationEating e = eaten(EAT - 1);
        e.tick(false, 0, 0);
        assertTrue(e.active());
        assertEquals(1f, e.progress(0f));
        for (int t = 0; t < ConstellationEating.HANDOVER_TICKS; t++) e.tick(false, 0, 0);
        assertFalse(e.active());
    }

    @Test
    void eatingOpensTheCrackNoFurtherThanOpen() {
        ConstellationCrack.Opening o = new ConstellationCrack.Opening();
        o.openTo(0.5f);
        assertEquals(0.5f, o.progress(), 1e-6);
        o.openTo(0.25f); // never back
        assertEquals(0.5f, o.progress(), 1e-6);
        o.openTo(1f);
        assertEquals(ConstellationCrack.OPEN_SECONDS, o.seconds(), 1e-6);
        o.openTo(2f);
        assertEquals(ConstellationCrack.OPEN_SECONDS, o.seconds(), 1e-6);
    }

    @Test
    void anInterruptedEatClosesFully() {
        ConstellationCrack.Opening o = new ConstellationCrack.Opening();
        o.openTo(0.5f);
        o.advance(10f, false);
        assertFalse(o.shown());
    }

    @Test
    void theServerFinishingEarlyStillHolds() {
        ConstellationEating e = eaten(12); // the client still counts 4 ticks left
        e.finished();
        e.tick(false, 0, 0);
        assertTrue(e.active());
        assertEquals(1f, e.progress(0f));
    }

    @Test
    void aFinishWithNoSkyEatIsIgnored() {
        ConstellationEating e = new ConstellationEating();
        e.finished();
        assertFalse(e.active());
    }

    @Test
    void finishingReportsOnceForTheGaze() {
        ConstellationEating e = eaten(EAT - 1);
        e.tick(false, 0, 0); // ended with a tick left: eaten
        assertTrue(e.takeFinished());
        assertFalse(e.takeFinished());
    }

    @Test
    void stoppingEarlyIsNoFinish() {
        ConstellationEating e = eaten(8);
        e.tick(false, 0, 0);
        e.finished(); // a late word after letting go counts for nothing
        assertFalse(e.takeFinished());
    }

    @Test
    void theServersWordCountsAsFinished() {
        ConstellationEating e = eaten(EAT - 3);
        e.finished();
        assertTrue(e.takeFinished());
    }
}
