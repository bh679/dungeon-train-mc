package games.brennan.dungeontrain.ship.sable;

import games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.Mode;
import games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.Reason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.HIGH_WATER;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.LOW_SUBSTEPS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.LOW_WATER;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.QUIET_MS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.QUIET_WINDOWS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.SLOW_MS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.SLOW_WINDOWS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.next;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-logic coverage for {@link PhysicsSubstepTuner#next}: drop 2→1 on long trains (issue #642) and
 * on any train whose physics stays slow, restore only once it is short and quiet, never flap.
 * Registry-free, so no Minecraft bootstrap. Expectations are derived from the package-private
 * thresholds so tuning them can't stale the test.
 */
final class PhysicsSubstepTunerTest {

    private static final int SHORT = LOW_WATER - 2;
    private static final int IN_BAND = LOW_WATER + 1;
    private static final double NORMAL_MS = (QUIET_MS + SLOW_MS) / 2;
    private static final Mode LONG = new Mode(Reason.LENGTH, 0);
    private static final Mode SLOW = new Mode(Reason.TIME, 0);

    /** One window with no ragdoll body about. */
    private static Mode step(Mode mode, int count, double physMs, int baseline) {
        return next(mode, count, physMs, baseline, false);
    }

    /** The mode after {@code windows} identical windows at a baseline of 2. */
    private static Mode run(Mode mode, int windows, int count, double physMs) {
        Mode m = mode;
        for (int i = 0; i < windows; i++) m = step(m, count, physMs, 2);
        return m;
    }

    @Test
    @DisplayName("thresholds leave room for hysteresis")
    void thresholdsAreUsable() {
        assertTrue(HIGH_WATER - LOW_WATER >= 2, "band needs an interior for hysteresis to matter");
        assertTrue(LOW_SUBSTEPS >= 1, "must never drop below one substep");
        assertTrue(SLOW_WINDOWS >= 2, "the first window after a trainless spell can read high");
        assertTrue(QUIET_MS / 0.39 < SLOW_MS, "restoring must not put physics back over the slow mark");
    }

    @Test
    @DisplayName("a long train drops at once, however cheap its physics")
    void longTrain_drops() {
        assertEquals(LONG, step(Mode.BASELINE, HIGH_WATER, 0, 2));
        assertEquals(LONG, step(Mode.BASELINE, 18, 0, 2), "single-player steady-state train");
        assertFalse(step(Mode.BASELINE, HIGH_WATER - 1, 0, 2).lowered());
        assertFalse(step(Mode.BASELINE, 6, 0, 2).lowered(), "spawn-up phase keeps Sable's baseline");
    }

    @Test
    @DisplayName("a long train stays dropped however quiet")
    void longTrain_holds() {
        assertTrue(run(LONG, QUIET_WINDOWS * 3, HIGH_WATER + 5, 0).lowered());
    }

    @Test
    @DisplayName("a short train drops after enough slow windows in a row, not before")
    void slowPhysics_drops() {
        assertFalse(run(Mode.BASELINE, SLOW_WINDOWS - 1, SHORT, 100).lowered());
        assertEquals(SLOW, run(Mode.BASELINE, SLOW_WINDOWS, SHORT, 100));
        assertEquals(SLOW, run(Mode.BASELINE, SLOW_WINDOWS, 1, 100));
        assertEquals(SLOW, run(Mode.BASELINE, SLOW_WINDOWS, IN_BAND, 100));
    }

    @Test
    @DisplayName("a normal window between slow ones starts the count again")
    void slowStreak_resets() {
        Mode m = run(Mode.BASELINE, SLOW_WINDOWS - 1, SHORT, 100);
        m = step(m, SHORT, NORMAL_MS, 2);
        assertEquals(Mode.BASELINE, m);
        assertFalse(run(m, SLOW_WINDOWS - 1, SHORT, 100).lowered());
    }

    @Test
    @DisplayName("the slow and quiet marks are inclusive")
    void marksAreInclusive() {
        assertTrue(run(Mode.BASELINE, SLOW_WINDOWS, SHORT, SLOW_MS).lowered());
        assertFalse(run(Mode.BASELINE, SLOW_WINDOWS * 5, SHORT, SLOW_MS - 0.01).lowered());
        assertFalse(run(SLOW, QUIET_WINDOWS, SHORT, QUIET_MS).lowered());
        assertTrue(run(SLOW, QUIET_WINDOWS * 5, SHORT, QUIET_MS + 0.01).lowered());
    }

    @Test
    @DisplayName("restoring needs enough quiet windows in a row")
    void quiet_restores() {
        assertTrue(run(SLOW, QUIET_WINDOWS - 1, LOW_WATER, 1).lowered());
        assertEquals(Mode.BASELINE, run(SLOW, QUIET_WINDOWS, LOW_WATER, 1));
        assertEquals(Mode.BASELINE, run(LONG, QUIET_WINDOWS, LOW_WATER, 1), "a shrunk long train too");

        Mode broken = step(run(SLOW, QUIET_WINDOWS - 1, SHORT, 1), SHORT, NORMAL_MS, 2);
        assertTrue(run(broken, QUIET_WINDOWS - 1, SHORT, 1).lowered(), "a busier window starts the count again");
    }

    @Test
    @DisplayName("restoring needs a short train as well as quiet physics")
    void restore_needsShortTrain() {
        assertTrue(run(SLOW, QUIET_WINDOWS * 3, IN_BAND, 0).lowered());
        Mode inBand = run(SLOW, QUIET_WINDOWS * 3, IN_BAND, 0);
        assertTrue(step(inBand, SHORT, 0, 2).lowered(), "quiet windows in the band don't count");
    }

    @Test
    @DisplayName("inside the band and quiet, either mode holds")
    void insideBand_holds() {
        assertFalse(run(Mode.BASELINE, 20, IN_BAND, 0).lowered());
        assertTrue(run(LONG, 20, IN_BAND, 0).lowered());
    }

    /** Dropping the substeps lowers the time being watched; that alone must never bring them back. */
    @ParameterizedTest(name = "one substep costs {0} of two")
    @ValueSource(doubles = {0.4, 0.5, 0.66, 0.75, 1.0})
    @DisplayName("steady load switches at most once")
    void steadyLoad_neverFlaps(double ratio) {
        for (int fullMs = 5; fullMs <= 100; fullMs++) {
            Mode m = Mode.BASELINE;
            int switches = 0;
            for (int w = 0; w < 200; w++) {
                Mode after = step(m, SHORT, m.lowered() ? fullMs * ratio : fullMs, 2);
                if (after.lowered() != m.lowered()) switches++;
                m = after;
            }
            assertTrue(switches <= 1, fullMs + " ms switched " + switches + " times");
            assertEquals(fullMs >= SLOW_MS, m.lowered(), fullMs + " ms");
        }
    }

    @Test
    @DisplayName("slow physics never lowers a short train while a ragdoll body is there")
    void body_blocksTimeTrigger() {
        Mode m = Mode.BASELINE;
        for (int i = 0; i < SLOW_WINDOWS * 5; i++) {
            m = next(m, HIGH_WATER - 1, 100, 2, true);
            assertEquals(Mode.BASELINE, m);
        }
        assertFalse(run(m, SLOW_WINDOWS - 1, SHORT, 100).lowered(), "the count starts once the body is gone");
        assertTrue(run(m, SLOW_WINDOWS, SHORT, 100).lowered());
    }

    @Test
    @DisplayName("a body gives a short train its baseline back at once, and leaves a long one alone")
    void body_restoresShortTrain() {
        assertEquals(Mode.BASELINE, next(SLOW, SHORT, 100, 2, true));
        assertEquals(Mode.BASELINE, next(SLOW, IN_BAND, 100, 2, true));
        assertEquals(Mode.BASELINE, next(LONG, LOW_WATER, 100, 2, true), "a long train that shrank");
        assertTrue(next(SLOW, HIGH_WATER, 100, 2, true).lowered(), "grew long since");
        assertTrue(next(LONG, HIGH_WATER, 0, 2, true).lowered());
        assertTrue(next(LONG, IN_BAND, 0, 2, true).lowered(), "still inside the length band");
        assertEquals(LONG, next(Mode.BASELINE, HIGH_WATER, 0, 2, true));
    }

    @Test
    @DisplayName("a mode maps to one substep, or to the level's own baseline")
    void substeps() {
        assertEquals(LOW_SUBSTEPS, LONG.substeps(2));
        assertEquals(LOW_SUBSTEPS, SLOW.substeps(3));
        assertEquals(3, Mode.BASELINE.substeps(3), "a non-default baseline is what comes back");
    }

    @Test
    @DisplayName("baseline already at/below LOW_SUBSTEPS → nothing to reduce, ever")
    void baselineAtFloor_noOp() {
        assertEquals(Mode.BASELINE, step(Mode.BASELINE, HIGH_WATER + 100, 100, LOW_SUBSTEPS));
        assertEquals(Mode.BASELINE, step(LONG, HIGH_WATER + 100, 100, LOW_SUBSTEPS));
        assertEquals(0, step(Mode.BASELINE, HIGH_WATER + 100, 100, 0).substeps(0));
    }
}
