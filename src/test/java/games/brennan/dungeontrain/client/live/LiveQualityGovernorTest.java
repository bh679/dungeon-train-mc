package games.brennan.dungeontrain.client.live;

import org.junit.jupiter.api.Test;

import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveQualityGovernorTest {

    private static final long T0 = 1_000_000L;
    private static final int SEG = 10;
    private static final long AFTER_COOLDOWN = T0 + LiveQualityGovernor.COOLDOWN_MS;

    private static LiveUploadHealth.Snapshot health(int samples, double utilisation, int kbps) {
        return new LiveUploadHealth.Snapshot(samples, utilisation, kbps);
    }

    @Test
    void ladderStepsDownFromTheCeilingAndStopsAtTheFloor() {
        assertArrayEquals(new int[]{2500, 2000, 1550, 1200, 900, 650, 500}, LiveQualityGovernor.ladder(2500));
        assertArrayEquals(new int[]{800, 640, 500}, LiveQualityGovernor.ladder(800));
        assertArrayEquals(new int[]{500}, LiveQualityGovernor.ladder(300));
    }

    @Test
    void aHealthyUploadStaysAtTheCeiling() {
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 2500, 96, SEG, T0);
        assertEquals(OptionalInt.empty(), g.decide(health(10, 0.3, 9000), AFTER_COOLDOWN));
        assertEquals(2500, g.kbps());
        assertFalse(g.lowered());
    }

    @Test
    void aSaturatedUploadDropsStraightToTheRungItsSpeedCarries() {
        // saojianshiren's case: ~2.65 Mbit/s up for a 2.6 Mbit/s stream.
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 2500, 96, SEG, T0);
        assertEquals(OptionalInt.of(1550), g.decide(health(2, 1.05, 2650), AFTER_COOLDOWN));
        assertTrue(g.lowered());
    }

    @Test
    void aVerySlowUploadGoesToTheBottomRung() {
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 2500, 96, SEG, T0);
        assertEquals(OptionalInt.of(500), g.decide(health(3, 2.4, 700), AFTER_COOLDOWN));
    }

    @Test
    void stepsAtLeastOneRungEvenWhenTheSpeedLooksEnough() {
        // Saturated though the PUTs measure fast: latency-bound small segments. Still go down one.
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 2500, 0, SEG, T0);
        assertEquals(OptionalInt.of(2000), g.decide(health(2, 0.95, 20_000), AFTER_COOLDOWN));
    }

    @Test
    void theFirstStepDownDoesNotWaitForTheCooldown() {
        LiveQualityGovernor two = new LiveQualityGovernor(2500, 2500, 96, SEG, T0);
        assertEquals(OptionalInt.empty(), two.decide(health(1, 1.2, 2100), T0 + 22_000), "one segment, only a little late");
        assertEquals(OptionalInt.of(1200), two.decide(health(2, 1.2, 2100), T0 + 34_000));
        LiveQualityGovernor one = new LiveQualityGovernor(2500, 2500, 96, SEG, T0);
        assertEquals(OptionalInt.of(900), one.decide(health(1, 1.6, 1600), T0 + 26_000), "one segment, far too late");
        LiveQualityGovernor timedOut = new LiveQualityGovernor(2500, 2500, 96, SEG, T0);
        assertEquals(OptionalInt.of(500), timedOut.decide(health(1, 2.0, 0), T0 + 30_000), "nothing got through");
    }

    @Test
    void shortSegmentsNeedMoreStreamBeforeTheFirstStepDown() {
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 2500, 96, 2, T0);
        assertEquals(OptionalInt.empty(), g.decide(health(1, 3.0, 800), T0 + 8_000));
        assertEquals(OptionalInt.empty(), g.decide(health(3, 1.6, 1600), T0 + 10_000));
        assertEquals(OptionalInt.of(900), g.decide(health(4, 1.6, 1600), T0 + 12_000));
    }

    @Test
    void everyLaterSwitchWaitsForTheCooldown() {
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 2500, 96, SEG, T0);
        long first = T0 + 30_000;
        assertTrue(g.decide(health(2, 1.2, 2100), first).isPresent());
        assertFalse(g.settled(first + 1000));
        assertEquals(OptionalInt.empty(), g.decide(health(5, 2.0, 700), first + LiveQualityGovernor.COOLDOWN_MS - 1));
        assertEquals(OptionalInt.empty(), g.decide(health(1, 2.0, 700), first + LiveQualityGovernor.COOLDOWN_MS), "one sample is only enough the first time");
        assertEquals(OptionalInt.of(500), g.decide(health(2, 2.0, 700), first + LiveQualityGovernor.COOLDOWN_MS));
    }

    @Test
    void aFastLinkThatDroppedEarlyGoesStraightBackToTheTop() {
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 2500, 96, SEG, T0);
        long dropped = T0 + 30_000;
        assertEquals(OptionalInt.of(500), g.decide(health(1, 2.0, 0), dropped));
        long settled = dropped + LiveQualityGovernor.COOLDOWN_MS;
        assertEquals(OptionalInt.empty(), g.decide(health(4, 0.05, 12_000), settled - 1), "still in the cooldown");
        assertEquals(OptionalInt.empty(), g.decide(health(3, 0.05, 12_000), settled), "too few samples");
        assertEquals(OptionalInt.of(2500), g.decide(health(4, 0.05, 12_000), settled));
        assertFalse(g.lowered());
    }

    @Test
    void aStreamStartedLowFromAnOldSpeedClimbsToo() {
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 650, 96, SEG, T0);
        assertEquals(OptionalInt.of(2500), g.decide(health(4, 0.08, 9000), AFTER_COOLDOWN));
    }

    @Test
    void shortSegmentsNeedMoreStreamBeforeTheClimb() {
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 650, 96, 2, T0);
        assertEquals(OptionalInt.empty(), g.decide(health(9, 0.08, 9000), AFTER_COOLDOWN));
        assertEquals(OptionalInt.of(2500), g.decide(health(10, 0.08, 9000), AFTER_COOLDOWN));
    }

    @Test
    void theClimbStopsWhereTheUploadWouldGetCrowded() {
        // 3000 kbit/s: 596 of it busy 0.2 of the time; 1550 + 96 would be 0.552, 1200 + 96 is 0.435.
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 500, 96, SEG, T0);
        assertEquals(OptionalInt.of(1200), g.decide(health(5, 0.2, 3000), AFTER_COOLDOWN));
    }

    @Test
    void onlyOneClimbAStreamThenOneRungAfterMinutesOfHeadroom() {
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 500, 96, SEG, T0);
        long climbed = AFTER_COOLDOWN;
        assertEquals(OptionalInt.of(1200), g.decide(health(5, 0.2, 3000), climbed));
        long early = climbed + LiveQualityGovernor.UP_AFTER_MS - 1;
        assertEquals(OptionalInt.empty(), g.decide(health(20, 0.2, 9000), early));
        long later = climbed + LiveQualityGovernor.UP_AFTER_MS;
        assertEquals(OptionalInt.empty(), g.decide(health(5, 0.2, 9000), later), "too few samples");
        assertEquals(OptionalInt.of(1550), g.decide(health(6, 0.2, 9000), later));
    }

    @Test
    void aSteadyLinkNeverBouncesWhateverItsSpeed() {
        // Half an hour of 10 s segments on a link of constant speed: at most one drop, then at most one climb.
        for (int link = 300; link <= 12_000; link += 50) {
            LiveQualityGovernor g = new LiveQualityGovernor(2500, 2500, 96, SEG, T0);
            LiveUploadHealth h = new LiveUploadHealth(SEG);
            int ups = 0;
            int downs = 0;
            int was = g.kbps();
            for (long t = SEG * 1000L; t < 1_800_000; t += SEG * 1000L) {
                long bytes = (g.kbps() + 96) * SEG * 1000L / 8;
                h.uploaded(bytes, bytes * 8 / link);
                OptionalInt next = g.decide(h.snapshot(), T0 + t);
                if (next.isEmpty()) continue;
                if (next.getAsInt() > was) ups++; else downs++;
                was = next.getAsInt();
                h.restart();
            }
            assertTrue(downs <= 1 && ups <= 1, link + " kbit/s: " + downs + " down, " + ups + " up");
            if (link >= 3500) assertEquals(2500, g.kbps(), link + " kbit/s carries full quality");
            if (link >= 1000) assertTrue(g.kbps() + 96 <= 0.9 * link, link + " kbit/s keeps up with " + g.kbps());
        }
    }

    @Test
    void doesNotStepUpWhenTheNextRungWouldCrowdTheUpload() {
        LiveQualityGovernor g = new LiveQualityGovernor(2500, 1200, 96, SEG, T0);
        // 0.5 now -> ~0.64 at 1550: over the 0.55 bar.
        assertEquals(OptionalInt.empty(), g.decide(health(10, 0.5, 3000), T0 + LiveQualityGovernor.UP_AFTER_MS));
        assertEquals(1200, g.kbps());
    }

    @Test
    void neverAboveTheCeilingNorBelowTheBottom() {
        LiveQualityGovernor top = new LiveQualityGovernor(2500, 2500, 0, SEG, T0);
        assertEquals(OptionalInt.empty(), top.decide(health(50, 0.01, 99_000), T0 + 10 * LiveQualityGovernor.UP_AFTER_MS));
        LiveQualityGovernor bottom = new LiveQualityGovernor(2500, 500, 0, SEG, T0);
        assertEquals(OptionalInt.empty(), bottom.decide(health(5, 3.0, 100), AFTER_COOLDOWN));
    }

    @Test
    void startsFromTheRememberedSpeed() {
        assertEquals(2500, LiveQualityGovernor.startKbps(2500, 0, 96), "nothing remembered");
        assertEquals(2500, LiveQualityGovernor.startKbps(2500, 20_000, 96));
        assertEquals(1550, LiveQualityGovernor.startKbps(2500, 2650, 96));
        assertEquals(650, LiveQualityGovernor.startKbps(2500, 1000, 96));
        assertEquals(500, LiveQualityGovernor.startKbps(2500, 600, 96));
    }

    @Test
    void aSlowRememberedLinkStartsAtASmallerPicture() {
        assertEquals(1280, LiveQualityGovernor.startWidth(1280, 0));
        assertEquals(1280, LiveQualityGovernor.startWidth(1280, 5000));
        assertEquals(854, LiveQualityGovernor.startWidth(1280, 1200));
        assertEquals(640, LiveQualityGovernor.startWidth(640, 1200), "never wider than the player's own");
    }
}
