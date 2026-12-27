package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.TrackPresenceEvents.PresenceStep;
import games.brennan.dungeontrain.event.TrackPresenceEvents.State;
import games.brennan.dungeontrain.track.TrackGeometry;
import games.brennan.dungeontrain.train.CarriageDims;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-logic coverage for {@link TrackPresenceEvents#step} — the leave/return state machine behind
 * <em>Off the Rails</em>, <em>Back on Board</em> and {@code landed_on_tracks}. No Minecraft
 * bootstrap: the four position reads (carriage AABB, rail bed, corridor edge, bedrock level) are
 * supplied as arguments and verified in-game, so this table pins only what a given observation
 * means. Same style as {@link PlayerMobReboarderTest}.
 *
 * <p>The below-bedrock cases are the point of the file. The hallway-portal system builds its rooms
 * in the basement under a DT overworld's bedrock, so a player who walks through a portal reads as
 * off every carriage — and without the gate, a round trip through a door awards both markers.</p>
 */
final class TrackPresenceStepTest {

    /** Grace is {@code OFF_GRACE_SCANS = 2}, so a departure latches on the second off-carriage scan. */
    private static final int GRACE = 2;

    /** A player who has been riding: aboard, nothing latched. */
    private static State aboard() {
        return new State(true, true, 0, false);
    }

    /** One scan while standing in a carriage. */
    private static PresenceStep onCarriage(State s) {
        return TrackPresenceEvents.step(s, true, false, false, false);
    }

    /** One scan while off the carriage and clear of the corridor — a genuine departure. */
    private static PresenceStep offSide(State s) {
        return TrackPresenceEvents.step(s, false, false, true, false);
    }

    /** One scan while off the carriage but inside the corridor, e.g. in the gap between two carriages. */
    private static PresenceStep inGap(State s) {
        return TrackPresenceEvents.step(s, false, false, false, false);
    }

    /** One scan on the rail bed between carriages. */
    private static PresenceStep onRails(State s) {
        return TrackPresenceEvents.step(s, false, true, false, false);
    }

    /** One scan while under the world's bedrock layer. */
    private static PresenceStep belowBedrock(State s) {
        return TrackPresenceEvents.step(s, false, false, true, true);
    }

    // ---- the ordinary path still works ----

    @Test
    @DisplayName("standing on the rail bed → landed_on_tracks")
    void railBed_grantsLandedOnTracks() {
        PresenceStep out = TrackPresenceEvents.step(State.INITIAL, false, true, false, false);
        assertTrue(out.landedOnTracks());
        assertTrue(out.next().wasOnTrainOrTracks());
    }

    @Test
    @DisplayName("off the corridor after riding → left_train")
    void offCorridor_grantsLeftTrain() {
        assertTrue(offSide(aboard()).leftTrain());
    }

    @Test
    @DisplayName("never aboard and never on the tracks → left_train stays latched shut")
    void neverAboard_noLeftTrain() {
        assertFalse(offSide(State.INITIAL).leftTrain());
    }

    @Test
    @DisplayName("jump off, wait out the grace, climb back on → returned_to_train")
    void realDeparture_thenReboard_grantsReturn() {
        State s = aboard();
        for (int i = 0; i < GRACE; i++) {
            s = offSide(s).next();
        }
        assertTrue(s.leftCarriageSinceAboard(), "departure should latch at the grace bound");

        PresenceStep back = onCarriage(s);
        assertTrue(back.returnedToTrain());
        assertFalse(back.next().leftCarriageSinceAboard(), "the latch clears on re-boarding");
    }

    @Test
    @DisplayName("a one-scan hop off the deck does not latch a departure")
    void briefHop_doesNotLatch() {
        PresenceStep hop = offSide(aboard());
        assertFalse(hop.next().leftCarriageSinceAboard());
        assertFalse(onCarriage(hop.next()).returnedToTrain());
    }

    @Test
    @DisplayName("loitering in the gap between carriages, then stepping back on → no returned_to_train")
    void gapBetweenCarriages_doesNotLatch() {
        State s = aboard();
        for (int i = 0; i < 10; i++) {
            s = inGap(s).next();
        }
        assertFalse(s.leftCarriageSinceAboard());
        assertFalse(onCarriage(s).returnedToTrain());
    }

    @Test
    @DisplayName("dropping onto the rails between carriages, then climbing back → no returned_to_train")
    void railBedBetweenCarriages_doesNotLatch() {
        State s = aboard();
        for (int i = 0; i < 10; i++) {
            s = onRails(s).next();
        }
        assertFalse(onCarriage(s).returnedToTrain());
    }

    @Test
    @DisplayName("wandering back and forth across a gap many times never latches")
    void backAndForthOverGap_neverLatches() {
        State s = aboard();
        for (int i = 0; i < 20; i++) {
            s = inGap(inGap(s).next()).next();
            PresenceStep back = onCarriage(s);
            assertFalse(back.returnedToTrain());
            s = back.next();
        }
    }

    @Test
    @DisplayName("time in the gap then off the side still latches once out of the corridor")
    void gapThenOffSide_latches() {
        State s = aboard();
        for (int i = 0; i < GRACE; i++) {
            s = inGap(s).next();
        }
        s = offSide(s).next();
        assertTrue(onCarriage(s).returnedToTrain());
    }

    // ---- below the bedrock ----

    @Test
    @DisplayName("a scan below bedrock grants nothing and changes nothing")
    void belowBedrock_isInert() {
        State before = aboard();
        PresenceStep out = belowBedrock(before);
        assertFalse(out.landedOnTracks());
        assertFalse(out.returnedToTrain());
        assertFalse(out.leftTrain());
        assertEquals(before, out.next(), "state must be frozen, not advanced");
    }

    @Test
    @DisplayName("the whole round trip below bedrock awards neither marker")
    void portalRoundTrip_awardsNothing() {
        State s = aboard();
        // Ten scans down there is five seconds — well past the two-scan grace that would otherwise
        // have latched a departure on the way in.
        for (int i = 0; i < 10; i++) {
            PresenceStep out = belowBedrock(s);
            assertFalse(out.leftTrain(), "no Off the Rails while under the world");
            s = out.next();
        }
        PresenceStep back = onCarriage(s);
        assertFalse(back.returnedToTrain(), "no Back on Board on climbing out of the basement");
    }

    @Test
    @DisplayName("a trip below bedrock does not cost a later, genuine departure")
    void portalTrip_leavesTheMachineIntact() {
        State s = onCarriage(belowBedrock(aboard()).next()).next();
        assertTrue(s.hasBeenAboard(), "freezing must not clear the aboard history");

        for (int i = 0; i < GRACE; i++) {
            s = offSide(s).next();
        }
        assertTrue(onCarriage(s).returnedToTrain(), "a real jump-off still earns the marker");
    }

    // ---- a new life starts with nothing latched (reboard) ----

    @Test
    @DisplayName("forget drops the last run's latches: off the side at spawn grants nothing")
    void forget_clearsLastRun() {
        UUID player = UUID.randomUUID();
        State lastRun = offSide(offSide(aboard()).next()).next();
        assertTrue(lastRun.leftCarriageSinceAboard());
        TrackPresenceEvents.remember(player, lastRun);

        TrackPresenceEvents.forget(player);
        State fresh = TrackPresenceEvents.stateOf(player);
        assertEquals(State.INITIAL, fresh);

        PresenceStep atSpawn = offSide(fresh);
        assertFalse(atSpawn.leftTrain());
        assertFalse(atSpawn.returnedToTrain());
    }

    @Test
    @DisplayName("reboard: waiting at spawn, then placed aboard, grants nothing; stepping off later does")
    void reboardSequence() {
        State s = State.INITIAL;
        for (int i = 0; i < 5; i++) {
            PresenceStep out = offSide(s);
            assertFalse(out.leftTrain());
            s = out.next();
        }
        PresenceStep placed = onCarriage(s);
        assertFalse(placed.returnedToTrain());
        assertFalse(placed.leftTrain());

        PresenceStep off = offSide(placed.next());
        assertTrue(off.leftTrain());
    }

    // ---- where the rail bed and the corridor end ----

    /** Default train: floor at y 78, seven wide, so the bed is y 76 and spans z 0 to 7. */
    private static final TrackGeometry TRACK = TrackGeometry.from(CarriageDims.DEFAULT, 78);

    @Test
    @DisplayName("feet on the bed count as on the rails, up to the carriage floor and across its width")
    void railBed_bounds() {
        assertTrue(TrackPresenceEvents.isOnRailBed(TRACK, 77.0, 3.5));
        assertTrue(TrackPresenceEvents.isOnRailBed(TRACK, 77.0, 0.0));
        assertTrue(TrackPresenceEvents.isOnRailBed(TRACK, 77.0, 7.0));
        assertFalse(TrackPresenceEvents.isOnRailBed(TRACK, 77.0, -0.1));
        assertFalse(TrackPresenceEvents.isOnRailBed(TRACK, 77.0, 7.1));
        assertFalse(TrackPresenceEvents.isOnRailBed(TRACK, 75.9, 3.5));
        assertFalse(TrackPresenceEvents.isOnRailBed(TRACK, 79.0, 3.5));
    }

    @Test
    @DisplayName("off the corridor starts one block past either edge")
    void corridor_bounds() {
        assertFalse(TrackPresenceEvents.isOffCorridor(TRACK, 3.5));
        assertFalse(TrackPresenceEvents.isOffCorridor(TRACK, -1.0));
        assertFalse(TrackPresenceEvents.isOffCorridor(TRACK, 8.0));
        assertTrue(TrackPresenceEvents.isOffCorridor(TRACK, -1.1));
        assertTrue(TrackPresenceEvents.isOffCorridor(TRACK, 8.1));
    }
}
