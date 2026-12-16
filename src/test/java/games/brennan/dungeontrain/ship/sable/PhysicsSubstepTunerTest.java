package games.brennan.dungeontrain.ship.sable;

import games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.Landing;
import games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.Mode;
import games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.Reason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;
import java.util.UUID;

import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.HIGH_WATER;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.LANDING_TICKS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.LOW_SUBSTEPS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.LOW_WATER;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.QUIET_MS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.QUIET_WINDOWS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.SLOW_MS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.SLOW_WINDOWS;
import static games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner.desired;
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

    /** The mode after {@code windows} identical windows at a baseline of 2. */
    private static Mode run(Mode mode, int windows, int count, double physMs) {
        Mode m = mode;
        for (int i = 0; i < windows; i++) m = next(m, count, physMs, 2);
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
        assertEquals(LONG, next(Mode.BASELINE, HIGH_WATER, 0, 2));
        assertEquals(LONG, next(Mode.BASELINE, 18, 0, 2), "single-player steady-state train");
        assertFalse(next(Mode.BASELINE, HIGH_WATER - 1, 0, 2).lowered());
        assertFalse(next(Mode.BASELINE, 6, 0, 2).lowered(), "spawn-up phase keeps Sable's baseline");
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
        m = next(m, SHORT, NORMAL_MS, 2);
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

        Mode broken = next(run(SLOW, QUIET_WINDOWS - 1, SHORT, 1), SHORT, NORMAL_MS, 2);
        assertTrue(run(broken, QUIET_WINDOWS - 1, SHORT, 1).lowered(), "a busier window starts the count again");
    }

    @Test
    @DisplayName("restoring needs a short train as well as quiet physics")
    void restore_needsShortTrain() {
        assertTrue(run(SLOW, QUIET_WINDOWS * 3, IN_BAND, 0).lowered());
        Mode inBand = run(SLOW, QUIET_WINDOWS * 3, IN_BAND, 0);
        assertTrue(next(inBand, SHORT, 0, 2).lowered(), "quiet windows in the band don't count");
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
                Mode after = next(m, SHORT, m.lowered() ? fullMs * ratio : fullMs, 2);
                if (after.lowered() != m.lowered()) switches++;
                m = after;
            }
            assertTrue(switches <= 1, fullMs + " ms switched " + switches + " times");
            assertEquals(fullMs >= SLOW_MS, m.lowered(), fullMs + " ms");
        }
    }

    private static final Set<UUID> BODY = Set.of(new UUID(0, 1), new UUID(0, 2));
    private static final Set<UUID> TWO_BODIES = Set.of(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3));

    /** The landing spell after {@code ticks} ticks with the same ragdoll parts about. */
    private static Landing land(Landing landing, int ticks, Set<UUID> parts) {
        Landing l = landing;
        for (int i = 0; i < ticks; i++) l = l.next(parts);
        return l;
    }

    @Test
    @DisplayName("a new ragdoll brings the baseline back at once, on long and slow trains alike")
    void newBody_startsLanding() {
        assertFalse(land(Landing.NONE, 5, Set.of()).running(), "no ragdoll, no landing");
        Landing landing = Landing.NONE.next(BODY);
        assertEquals(LANDING_TICKS, landing.ticksLeft());
        assertEquals(2, desired(LONG, landing, 2));
        assertEquals(2, desired(SLOW, landing, 2));
        assertEquals(3, desired(LONG, landing, 3));
    }

    @Test
    @DisplayName("the landing ends on time though the body still lies there, and one substep returns")
    void landing_ends() {
        Landing landing = Landing.NONE.next(BODY);
        assertTrue(land(landing, LANDING_TICKS - 1, BODY).running());
        Landing over = land(landing, LANDING_TICKS, BODY);
        assertFalse(over.running());
        assertEquals(LOW_SUBSTEPS, desired(LONG, over, 2));
        assertEquals(LOW_SUBSTEPS, desired(SLOW, over, 2));
        assertFalse(land(over, LANDING_TICKS * 3, BODY).running(), "a body at rest never starts it again");
    }

    @Test
    @DisplayName("a second body starts the landing again; a body going does not")
    void landing_restartsForNewBodyOnly() {
        Landing half = land(Landing.NONE.next(BODY), LANDING_TICKS / 2, BODY);
        assertEquals(LANDING_TICKS, half.next(TWO_BODIES).ticksLeft());
        assertEquals(half.ticksLeft() - 1, half.next(Set.of()).ticksLeft());
        Landing over = land(Landing.NONE.next(TWO_BODIES), LANDING_TICKS, TWO_BODIES);
        assertFalse(over.next(BODY).running());
        assertTrue(over.next(Set.of()).next(BODY).running(), "gone and back counts as new");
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
        assertEquals(Mode.BASELINE, next(Mode.BASELINE, HIGH_WATER + 100, 100, LOW_SUBSTEPS));
        assertEquals(Mode.BASELINE, next(LONG, HIGH_WATER + 100, 100, LOW_SUBSTEPS));
        assertEquals(0, next(Mode.BASELINE, HIGH_WATER + 100, 100, 0).substeps(0));
    }
}
