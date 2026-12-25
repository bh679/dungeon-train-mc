package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrainCrawlEntryTest {

    /** A sprint begun two ticks ago, 0.2 blocks back, now stopped against the block over a hole. */
    private static TrainCrawlEntry.Facts atTheHole() {
        return new TrainCrawlEntry.Facts(true, true, true, true, 2, 0.2, true, true, false);
    }

    private static TrainCrawlEntry.Facts with(TrainCrawlEntry.Facts f, int sinceSprint, double moved) {
        return new TrainCrawlEntry.Facts(f.enabled(), f.able(), f.forward(), f.blockedSideways(), sinceSprint, moved,
                f.standingBlockedAhead(), f.crawlFitsAhead(), f.standingInside());
    }

    @Test
    void aSprintBegunBesideTheHoleStartsACrawl() {
        assertTrue(TrainCrawlEntry.starts(atTheHole()));
    }

    @Test
    void theOptionOffNeverStartsOrHolds() {
        TrainCrawlEntry.Facts off = new TrainCrawlEntry.Facts(false, true, true, true, 2, 0.2, true, true, true);
        assertFalse(TrainCrawlEntry.starts(off));
        assertFalse(TrainCrawlEntry.holds(off, 0));
    }

    @Test
    void walkingIntoTheHoleDoesNothing() {
        assertFalse(TrainCrawlEntry.starts(with(atTheHole(), -1, 0.0)));
    }

    @Test
    void aRunningSprintDoesNothing() {
        assertFalse(TrainCrawlEntry.starts(with(atTheHole(), 6, 1.5)), "sprint began 1.5 blocks back");
        assertFalse(TrainCrawlEntry.starts(with(atTheHole(), TrainCrawlEntry.SPRINT_WINDOW_TICKS + 1, 0.2)),
                "sprint began too long ago");
        assertTrue(TrainCrawlEntry.starts(with(atTheHole(), 4, TrainCrawlEntry.SPRINT_START_REACH)));
    }

    @Test
    void aSprintThatStopsAndRestartsAgainstTheBlockIsNotNew() {
        // Holding sprint against a block turns sprinting off and on every tick.
        assertFalse(TrainCrawlEntry.isNewSprint(100, 99));
        assertFalse(TrainCrawlEntry.isNewSprint(100, 100 - TrainCrawlEntry.SPRINT_REST_TICKS));
        assertTrue(TrainCrawlEntry.isNewSprint(100, 100 - TrainCrawlEntry.SPRINT_REST_TICKS - 1));
    }

    @Test
    void aFullWallOrATallDoorwayDoesNothing() {
        TrainCrawlEntry.Facts wall = new TrainCrawlEntry.Facts(true, true, true, true, 2, 0.2, true, false, false);
        TrainCrawlEntry.Facts doorway = new TrainCrawlEntry.Facts(true, true, true, true, 2, 0.2, false, true, false);
        assertFalse(TrainCrawlEntry.starts(wall));
        assertFalse(TrainCrawlEntry.starts(doorway));
    }

    @Test
    void needsGroundForwardAndABlockInTheWay() {
        assertFalse(TrainCrawlEntry.starts(new TrainCrawlEntry.Facts(true, false, true, true, 2, 0.2, true, true, false)));
        assertFalse(TrainCrawlEntry.starts(new TrainCrawlEntry.Facts(true, true, false, true, 2, 0.2, true, true, false)));
        assertFalse(TrainCrawlEntry.starts(new TrainCrawlEntry.Facts(true, true, true, false, 2, 0.2, true, true, false)));
    }

    @Test
    void anEntryLastsWhileTheBodyIsUnderTheBlock() {
        TrainCrawlEntry.Facts under = new TrainCrawlEntry.Facts(true, true, false, false, -1, 0.0, false, false, true);
        assertTrue(TrainCrawlEntry.holds(under, 500), "stopped under the block, however long");
    }

    @Test
    void anEntryEndsOnceClearOfTheBlock() {
        TrainCrawlEntry.Facts clearMoving = new TrainCrawlEntry.Facts(true, true, true, false, -1, 0.0, false, false, false);
        TrainCrawlEntry.Facts clearStill = new TrainCrawlEntry.Facts(true, true, false, false, -1, 0.0, false, false, false);
        assertTrue(TrainCrawlEntry.holds(clearMoving, TrainCrawlEntry.ENTRY_HOLD_TICKS - 1), "still getting under it");
        assertFalse(TrainCrawlEntry.holds(clearMoving, TrainCrawlEntry.ENTRY_HOLD_TICKS));
        assertFalse(TrainCrawlEntry.holds(clearStill, 1), "let go of forward at the face");
    }
}
