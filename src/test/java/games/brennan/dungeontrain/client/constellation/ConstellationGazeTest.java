package games.brennan.dungeontrain.client.constellation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ConstellationGazeTest {

    private static final float[] CENTRE = {0f, 0f};
    private static final float[] EDGE_PAD = {1.1f, 0f};      // inside the area's padding
    private static final float[] AWAY = {1.3f, 0f};          // past area + padding
    private static final float[] NEAR_SMALL = {0.3f, 0f};    // inside the small patch's padding
    private static final float[] MID = {0.6f, 0f};           // inside the area, outside the small patch

    /** Fresh from an apple, then looked into once, so the gaze rules apply. */
    private static ConstellationGaze started() {
        ConstellationGaze g = fresh();
        look(g, CENTRE, 0f);
        return g;
    }

    private static ConstellationGaze fresh() {
        ConstellationGaze g = new ConstellationGaze();
        g.start();
        return g;
    }

    /** One frame looking at {@code hit}: a star area of the whole disc, shrinking to its share of it. */
    private static void look(ConstellationGaze g, float[] hit, float dt) {
        g.look(hit, hit == null ? 180f : 30f, ConstellationGaze.reach(g.size(), 1f, g.size()), dt);
    }

    /** Look at {@code hit} for long enough to finish growing or shrinking. */
    private static void settle(ConstellationGaze g, float[] hit) {
        for (int i = 0; i < 60; i++) look(g, hit, 0.05f);
    }

    @Test
    void closedUntilAnAppleStartsIt() {
        ConstellationGaze g = new ConstellationGaze();
        settle(g, CENTRE);
        assertFalse(g.open());
        assertFalse(g.usable());
    }

    @Test
    void lookingInsideAreaPlusPaddingKeepsItFull() {
        ConstellationGaze g = started();
        settle(g, EDGE_PAD);
        assertEquals(1f, g.size(), 1e-6);
        assertTrue(g.usable());
    }

    @Test
    void lookingAwayShrinksToAFifth() {
        ConstellationGaze g = started();
        settle(g, AWAY);
        assertEquals(ConstellationGaze.SMALL, g.size(), 1e-6);
        assertTrue(g.open());
        assertFalse(g.usable());
    }

    @Test
    void facingAwayFromTheDiscCountsAsOutside() {
        ConstellationGaze g = started();
        settle(g, null);
        assertEquals(ConstellationGaze.SMALL, g.size(), 1e-6);
    }

    @Test
    void shrinkTakesTheResizeTime() {
        ConstellationGaze g = started();
        look(g, AWAY, ConstellationGaze.RESIZE_SECONDS / 2f);
        assertEquals((1f + ConstellationGaze.SMALL) / 2f, g.size(), 1e-5);
    }

    @Test
    void onlyTheSmallPatchReopensIt() {
        ConstellationGaze g = started();
        settle(g, AWAY);
        settle(g, MID); // inside the full area, but not the small patch
        assertEquals(ConstellationGaze.SMALL, g.size(), 1e-6);
        settle(g, NEAR_SMALL);
        assertEquals(1f, g.size(), 1e-6);
        assertTrue(g.usable());
    }

    @Test
    void clickAwayClosesForGood() {
        ConstellationGaze g = started();
        look(g, AWAY, 0.01f);
        assertTrue(g.click(false));
        assertFalse(g.open());
        settle(g, CENTRE);
        assertFalse(g.open());
    }

    @Test
    void clickInsideOrStartingAnAppleDoesNotClose() {
        ConstellationGaze g = started();
        look(g, CENTRE, 0.01f);
        assertFalse(g.click(false));
        look(g, AWAY, 0.01f);
        assertFalse(g.click(true));
        assertTrue(g.open());
    }

    @Test
    void anotherAppleReopensAfterAClose() {
        ConstellationGaze g = started();
        look(g, AWAY, 0.01f);
        g.click(false);
        g = fresh();
        assertTrue(g.open());
        assertEquals(1f, g.size(), 1e-6);
    }

    @Test
    void spendingTheLastPointClosesAfterTheDelay() {
        ConstellationGaze g = started();
        g.points(2, 0L);
        g.points(0, 100L);
        g.points(0, 100L + ConstellationGaze.CLOSE_AFTER_LAST_MS - 1);
        assertTrue(g.open());
        g.points(0, 100L + ConstellationGaze.CLOSE_AFTER_LAST_MS);
        assertFalse(g.open());
    }

    @Test
    void noPointsYetIsNoReasonToClose() {
        ConstellationGaze g = started(); // the apple's points have not arrived
        g.points(0, 0L);
        g.points(0, 10_000L);
        assertTrue(g.open());
    }

    @Test
    void newPointsBeforeTheDelayKeepItOpen() {
        ConstellationGaze g = started();
        g.points(1, 0L);
        g.points(0, 100L);
        g.points(3, 500L);
        g.points(3, 10_000L);
        assertTrue(g.open());
    }

    @Test
    void reachIsTheStarAreaWhenOpenAndTheSmallerOfItAndThePatchWhenShrunk() {
        assertEquals(0.6f, ConstellationGaze.reach(1f, 0.6f, 2f), 1e-6);
        assertEquals(ConstellationGaze.MIN_AREA, ConstellationGaze.reach(1f, 0.05f, 2f), 1e-6);
        assertEquals(0.32f, ConstellationGaze.reach(0.2f, 0.6f, 0.32f), 1e-6);
        assertEquals(0.6f, ConstellationGaze.reach(0.5f, 0.6f, 0.8f), 1e-6);
    }

    @Test
    void aSmallStarAreaShrinksSoonerThanTheDisc() {
        ConstellationGaze g = started();
        for (int i = 0; i < 60; i++) g.look(MID, 30f, ConstellationGaze.reach(g.size(), 0.35f, g.size() * 1.6f), 0.05f);
        assertEquals(ConstellationGaze.SMALL, g.size(), 1e-6);
    }

    @Test
    void shownReachGoesFromTheWholeTearToAFifthOfTheStarArea() {
        assertEquals(Float.MAX_VALUE, ConstellationGaze.shownReach(1f, 0.8f, 2.4f));
        assertEquals(0.16f, ConstellationGaze.shownReach(ConstellationGaze.SMALL, 0.8f, 2.4f), 1e-5);
        assertEquals(2.4f, ConstellationGaze.shownReach(0.99999f, 0.8f, 2.4f), 1e-3);
        float mid = ConstellationGaze.shownReach(0.6f, 0.8f, 2.4f);
        assertTrue(mid > 0.16f && mid < 2.4f);
    }

    @Test
    void clickedAwayWhileShrunkClosesAtThatSize() {
        ConstellationGaze g = started();
        settle(g, AWAY);
        g.click(false);
        settle(g, CENTRE);
        assertEquals(ConstellationGaze.SMALL, g.size(), 1e-6);
    }

    @Test
    void freshFromAnAppleItWaitsFullSizeWhileLookedPast() {
        ConstellationGaze g = fresh();
        for (int i = 0; i < 60; i++) g.look(AWAY, 60f, 1f, 0.05f); // past the stars, not turned far
        assertEquals(1f, g.size(), 1e-6);
        assertFalse(g.armed());
        assertFalse(g.click(false), "a click while it waits never closes it");
        assertTrue(g.open());
    }

    @Test
    void lookingIntoItOnceEndsTheWait() {
        ConstellationGaze g = fresh();
        g.look(CENTRE, 0f, 1f, 0.05f);
        assertTrue(g.armed());
        for (int i = 0; i < 60; i++) g.look(AWAY, 60f, ConstellationGaze.reach(g.size(), 1f, g.size()), 0.05f);
        assertEquals(ConstellationGaze.SMALL, g.size(), 1e-6);
    }

    @Test
    void turningWellAwayEndsTheWait() {
        ConstellationGaze g = fresh();
        g.look(null, ConstellationGaze.TURN_AWAY_DEG, 1f, 0.05f);
        assertTrue(g.armed());
        assertTrue(g.size() < 1f);
        assertTrue(g.click(false));
    }

    @Test
    void anotherAppleWaitsAgain() {
        ConstellationGaze g = started();
        g.start();
        assertFalse(g.armed());
    }
}
