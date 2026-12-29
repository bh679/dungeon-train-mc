package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.client.live.LiveRouteTrial.Step;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveRouteTrialTest {

    private static final long T0 = 1_000_000L;
    private static final LiveUploadHealth.Snapshot SLOW = health(2, 1.4, 400);

    private static LiveUploadHealth.Snapshot health(int samples, double utilisation, int kbps) {
        return new LiveUploadHealth.Snapshot(samples, utilisation, kbps);
    }

    private static LiveRouteTrial started(LiveUploadHealth.Snapshot before) {
        LiveRouteTrial t = new LiveRouteTrial(10);
        assertEquals(Step.START, t.step(before, true, true, true, false, T0));
        assertTrue(t.running());
        return t;
    }

    @Test
    void startsOnlyWhenALoweredSettledUploadIsStillFullAndThereIsARoute() {
        LiveRouteTrial t = new LiveRouteTrial(10);
        assertEquals(Step.NONE, t.step(SLOW, false, true, true, false, T0), "full quality: lower it first");
        assertEquals(Step.NONE, t.step(SLOW, true, false, true, false, T0), "just switched");
        assertEquals(Step.NONE, t.step(SLOW, true, true, false, false, T0), "no route");
        assertEquals(Step.NONE, t.step(health(5, 0.6, 1500), true, true, true, false, T0), "keeping up");
        assertFalse(t.running());
        assertEquals(Step.START, t.step(SLOW, true, true, true, false, T0));
    }

    @Test
    void keepsAClearlyFasterRoute() {
        LiveRouteTrial t = started(SLOW);
        assertEquals(Step.NONE, t.step(health(2, 0.2, 4000), true, true, false, true, T0 + 20_000), "too few segments");
        assertEquals(Step.KEEP, t.step(health(3, 0.2, 600), true, true, false, true, T0 + 30_000));
        assertFalse(t.running());
    }

    @Test
    void goesBackFromARouteThatIsNotClearlyFaster() {
        assertEquals(Step.BACK, started(SLOW).step(health(3, 1.0, 599), true, true, false, true, T0 + 30_000));
    }

    @Test
    void goesBackWhenTheRouteFailsOrNeverMeasures() {
        assertEquals(Step.BACK, started(SLOW).step(health(0, 0, 0), true, true, true, false, T0 + 5_000));
        LiveRouteTrial t = started(SLOW);
        assertEquals(Step.NONE, t.step(health(1, 3, 100), true, true, false, true, T0 + LiveRouteTrial.MAX_MS - 1));
        assertEquals(Step.BACK, t.step(health(1, 3, 100), true, true, false, true, T0 + LiveRouteTrial.MAX_MS));
    }

    @Test
    void whenNothingGotThroughBeforeARouteThatKeepsUpWins() {
        LiveUploadHealth.Snapshot dead = health(2, 2.0, 0);
        assertEquals(Step.KEEP, started(dead).step(health(3, 0.5, 1200), true, true, false, true, T0 + 30_000));
        assertEquals(Step.BACK, started(dead).step(health(3, 1.5, 400), true, true, false, true, T0 + 30_000));
    }

    @Test
    void shortSegmentsNeedMoreOfThem() {
        LiveRouteTrial t = new LiveRouteTrial(2);
        assertEquals(Step.START, t.step(SLOW, true, true, true, false, T0));
        assertEquals(Step.NONE, t.step(health(5, 0.2, 4000), true, true, false, true, T0 + 10_000));
        assertEquals(Step.KEEP, t.step(health(6, 0.2, 4000), true, true, false, true, T0 + 12_000));
    }

    @Test
    void neverTestsTwice() {
        LiveRouteTrial t = started(SLOW);
        assertEquals(Step.BACK, t.step(health(3, 1.4, 400), true, true, false, true, T0 + 30_000));
        assertEquals(Step.NONE, t.step(SLOW, true, true, true, false, T0 + 600_000));
        assertFalse(t.running());
    }
}
