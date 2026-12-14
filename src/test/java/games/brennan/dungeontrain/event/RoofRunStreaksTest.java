package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.RoofRunStreaks.Reading;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Train layout used here: groups of {@link #GS} carriages, each group {@link #STRIDE} blocks long
 * with a {@link #PAD}-block half-pad at each end. Group {@code g} (anchor {@code g * GS}) has its roof
 * from {@code g * STRIDE + PAD} to {@code g * STRIDE + PAD + ROOF}.
 */
class RoofRunStreaksTest {

    private static final long P = 10;
    private static final int GS = 3;
    private static final double PAD = 2;
    private static final double ROOF = 27;
    private static final double STRIDE = ROOF + 2 * PAD;
    private static final UUID RUNNER = UUID.randomUUID();
    private static final Object WORLD_A = new Object();
    private static final Object WORLD_B = new Object();

    private RoofRunStreaks streaks;
    private long now;

    @BeforeEach
    void setUp() {
        streaks = new RoofRunStreaks(P);
        now = 1000;
    }

    private static double roofStart(int group) {
        return group * STRIDE + PAD;
    }

    /** On group {@code group}'s roof, {@code into} blocks past its back end. */
    private OptionalInt roof(int group, double into) {
        return roofIn(WORLD_A, group, into);
    }

    private OptionalInt roofIn(Object level, int group, double into) {
        double start = roofStart(group);
        Reading r = Reading.onRoof(start + into, GS, group * GS, start, start + ROOF);
        return streaks.observe(RUNNER, level, r, tick());
    }

    /** On a pad deck (or airborne over the coupling) at train position {@code t}. */
    private OptionalInt pad(double t) {
        return padIn(WORLD_A, t);
    }

    private OptionalInt padIn(Object level, double t) {
        return streaks.observe(RUNNER, level, Reading.onTopOther(t, GS), tick());
    }

    private OptionalInt inside() {
        return streaks.observe(RUNNER, WORLD_A, Reading.BELOW_ROOF, tick());
    }

    private long tick() {
        long t = now;
        now += P;
        return t;
    }

    /** Group 0's back pad, behind its roof. */
    private static double backPad(int group) {
        return group * STRIDE + 1;
    }

    /** Group's front pad, past its roof. */
    private static double frontPad(int group) {
        return group * STRIDE + PAD + ROOF + 1;
    }

    @Test
    void steppingOntoARoofAndBackDownTheSameEndPaysNothing() {
        assertTrue(pad(backPad(0)).isEmpty());
        assertTrue(roof(0, 0.5).isEmpty());
        assertTrue(roof(0, 2).isEmpty());
        assertTrue(pad(backPad(0)).isEmpty());
    }

    @Test
    void oneRoofThenThePadWithoutCrossingPaysNothing() {
        // The old bug: any roof reading followed by a pad reading paid 1.
        assertTrue(roof(0, 10).isEmpty());
        assertTrue(pad(backPad(0)).isEmpty());
    }

    @Test
    void crossingOneRoofBackPadToFrontPadPaysOne() {
        pad(backPad(0));
        roof(0, 3);
        roof(0, 12);
        roof(0, 24);
        assertEquals(OptionalInt.of(1), pad(frontPad(0)));
    }

    @Test
    void aRunFrontToBackPaysToo() {
        pad(frontPad(0));
        roof(0, 24);
        roof(0, 3);
        assertEquals(OptionalInt.of(1), pad(backPad(0)));
    }

    @Test
    void aRunStartedOnTheRoofsBackEdgeDoesNotCountThatRoof() {
        roof(0, 0);
        roof(0, 14);
        assertTrue(roof(0, ROOF).isEmpty(), "standing on the very end is not past it");
        // The back end itself was never behind the run either.
        assertTrue(pad(frontPad(0)).isEmpty());
    }

    @Test
    void threeRoofsAlongTheTrainPayThree() {
        pad(backPad(0));
        roof(0, 10);
        roof(0, 25);
        assertEquals(OptionalInt.of(1), pad(frontPad(0)));
        roof(1, 5);
        roof(1, 25);
        assertEquals(OptionalInt.of(2), pad(frontPad(1)));
        roof(2, 5);
        roof(2, 25);
        assertEquals(OptionalInt.of(3), pad(frontPad(2)));
    }

    @Test
    void walkingThePadsAloneNeverPays() {
        for (int g = 0; g < 4; g++) {
            assertTrue(pad(backPad(g)).isEmpty());
            assertTrue(pad(frontPad(g)).isEmpty());
        }
    }

    @Test
    void droppingInsideMidRunRestarts() {
        pad(backPad(0));
        roof(0, 10);
        inside();
        assertFalse(streaks.has(RUNNER));
        roof(0, 20);
        assertTrue(pad(frontPad(0)).isEmpty(), "the back of the roof was before the drop");
    }

    @Test
    void aMissedScanRestartsTheRun() {
        pad(backPad(0));
        roof(0, 10);
        now += P; // one scan with no reading
        roof(0, 20);
        assertTrue(pad(frontPad(0)).isEmpty());
    }

    @Test
    void aDifferentGroupSizeRestartsTheRun() {
        pad(backPad(0));
        roof(0, 10);
        streaks.observe(RUNNER, WORLD_A, Reading.onTopOther(frontPad(0), GS + 1), tick());
        assertTrue(pad(frontPad(0) + 1).isEmpty());
    }

    /** A run left in the dying world does not carry into the next one. */
    @Test
    void aRunFromTheLastWorldDoesNotPayInTheNextWorld() {
        padIn(WORLD_A, backPad(0));
        roofIn(WORLD_A, 0, 10);
        assertTrue(padIn(WORLD_B, frontPad(0)).isEmpty());
    }

    @Test
    void serverStopClearsEveryRun() {
        pad(backPad(0));
        roof(0, 10);
        streaks.clearAll();
        assertTrue(pad(frontPad(0)).isEmpty());
    }

    @Test
    void deathOrRespawnClearsTheRun() {
        pad(backPad(0));
        roof(0, 10);
        streaks.clear(RUNNER);
        assertTrue(pad(frontPad(0)).isEmpty());
    }

    @Test
    void offTheTrainEndsTheRun() {
        pad(backPad(0));
        roof(0, 10);
        streaks.observe(RUNNER, WORLD_A, Reading.OFF, tick());
        assertFalse(streaks.has(RUNNER));
    }

    @Test
    void playersWhoLeftAreDropped() {
        pad(backPad(0));
        streaks.retainOnly(Set.of());
        assertFalse(streaks.has(RUNNER));
    }
}
