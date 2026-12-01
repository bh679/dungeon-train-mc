package games.brennan.dungeontrain.client.constellation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class ShootingStarsTest {

    /** Looking north (-Z), left is west (-X), up is +Y; FOV 70, 16:9. */
    private static final ShootingStars.View VIEW = new ShootingStars.View(
        new Vector3f(0, 0, -1), new Vector3f(-1, 0, 0), new Vector3f(0, 1, 0),
        (float) Math.tan(Math.toRadians(35)), 16f / 9f);
    private static final Vector3f AHEAD = new Vector3f(0, 0, -1);
    private static final Vector3f BEHIND = new Vector3f(0, 0, 1);
    private static final Vector3f RIGHT = new Vector3f(1, 0, 0);
    private static final float EDGE = (float) Math.toRadians(10);
    private static final float FRAME = 1f / 60f;

    @Test
    void wantedOnlyWhileOpenAndNotLookingOrOffScreen() {
        assertFalse(ShootingStars.wanted(false, false, true, false));
        assertFalse(ShootingStars.wanted(false, true, true, true));
        assertFalse(ShootingStars.wanted(true, true, true, true), "looking into it, centre in view");
        assertTrue(ShootingStars.wanted(true, false, true, true), "looked away: shrunk");
        assertTrue(ShootingStars.wanted(true, false, true, false));
        assertTrue(ShootingStars.wanted(true, true, true, false), "open but its centre off-screen");
    }

    @Test
    void waitingAfterTheAppleOnlyAnOffScreenSkyWantsThem() {
        assertFalse(ShootingStars.wanted(true, false, false, true), "waiting, full size, in view");
        assertTrue(ShootingStars.wanted(true, false, false, false), "waiting, off-screen (above, looking down)");
    }

    @Test
    void onScreenAheadNotBehindOrBeside() {
        assertTrue(ShootingStars.onScreen(AHEAD, VIEW));
        assertFalse(ShootingStars.onScreen(BEHIND, VIEW));
        assertFalse(ShootingStars.onScreen(RIGHT, VIEW));
        assertFalse(ShootingStars.onScreen(new Vector3f(0, 1, -1).normalize(), VIEW), "45 up, past FOV 70's 35");
        assertTrue(ShootingStars.onScreen(new Vector3f(0.5f, 0, -1).normalize(), VIEW), "27 right, in 16:9");
    }

    @Test
    void throughScreenCentreIsLookAndRightIsRight() {
        assertEquals(0f, ShootingStars.angle(ShootingStars.through(VIEW, 0, 0), AHEAD), 1e-5f);
        assertTrue(ShootingStars.through(VIEW, 1, 0).x > 0f);
        assertTrue(ShootingStars.through(VIEW, 0, 1).y > 0f);
    }

    @Test
    void alongFollowsTheGreatCircle() {
        Vector3f d = ShootingStars.along(AHEAD, RIGHT, (float) Math.PI / 4, new Vector3f());
        assertEquals(Math.PI / 4, ShootingStars.angle(d, AHEAD), 1e-4);
        assertEquals(Math.PI / 4, ShootingStars.angle(d, RIGHT), 1e-4);
        Vector3f end = ShootingStars.along(AHEAD, RIGHT, 10f, new Vector3f());
        assertEquals(0f, ShootingStars.angle(end, RIGHT), 1e-4f, "never overshoots");
    }

    @Test
    void spawnsOneOrTwoASecondUpToTheCap() {
        ShootingStars s = new ShootingStars(new Random(1));
        int born = 0;
        for (int i = 0; i < 60 * 10; i++) {
            s.step(FRAME, true, BEHIND, EDGE, VIEW);
            assertTrue(s.streaks().size() <= ShootingStars.MAX_ALIVE);
            for (ShootingStars.Streak st : s.streaks()) if (st.age() == 0f) born++;
        }
        float perSecond = born / 10f;
        assertTrue(perSecond >= 1f / ShootingStars.MAX_GAP - 0.2f && perSecond <= 1f / ShootingStars.MIN_GAP,
            "rate " + perSecond);
    }

    @Test
    void neverSpawnsInsideTheTear() {
        ShootingStars s = new ShootingStars(new Random(2));
        Vector3f target = new Vector3f(0.2f, 0.1f, -1).normalize(); // in view
        for (int i = 0; i < 60 * 20; i++) {
            s.step(FRAME, true, target, EDGE, VIEW);
            for (ShootingStars.Streak st : s.streaks()) {
                assertTrue(ShootingStars.angle(st.start(), target) >= EDGE + ShootingStars.SPAWN_MARGIN - 1e-4f);
            }
        }
    }

    @Test
    void streakFadesInThenOutAndVanishesAtTheEdge() {
        ShootingStars.Streak born = new ShootingStars.Streak(AHEAD, ShootingStars.MIN_SPEED, 0f, 0f, 1f);
        assertEquals(0f, ShootingStars.alpha(born, RIGHT, EDGE), 1e-6f);
        ShootingStars.Streak mid = new ShootingStars.Streak(AHEAD, ShootingStars.MIN_SPEED, 0.5f, 0.5f, 1f);
        assertEquals(1f, ShootingStars.alpha(mid, RIGHT, EDGE), 1e-6f);
        float total = ShootingStars.angle(AHEAD, RIGHT);
        float halfFade = total - EDGE - ShootingStars.FADE_END / 2f;
        ShootingStars.Streak near = new ShootingStars.Streak(AHEAD, ShootingStars.MIN_SPEED, halfFade, 1f, 1f);
        assertEquals(0.5f, ShootingStars.alpha(near, RIGHT, EDGE), 1e-3f);
        ShootingStars.Streak at = new ShootingStars.Streak(AHEAD, ShootingStars.MIN_SPEED, total - EDGE, 1f, 1f);
        assertTrue(ShootingStars.done(at, RIGHT, EDGE));
    }

    @Test
    void tearBehindStillConvergesAndRemoves() {
        ShootingStars s = new ShootingStars(new Random(3));
        boolean any = false;
        for (int i = 0; i < 60 * 2; i++) {
            s.step(FRAME, true, BEHIND, EDGE, VIEW);
            any |= !s.streaks().isEmpty();
        }
        assertTrue(any);
        for (int i = 0; i < 60 * 5; i++) s.step(FRAME, false, BEHIND, EDGE, VIEW);
        assertTrue(s.streaks().isEmpty());
        // flown alone, one reaches the tear within its flight time
        ShootingStars.Streak st = new ShootingStars.Streak(
            ShootingStars.through(VIEW, 0.5f, 0.5f), ShootingStars.MIN_SPEED, 0f, 0f, 1f);
        float flight = (ShootingStars.angle(st.start(), BEHIND) - EDGE) / ShootingStars.MIN_SPEED;
        assertTrue(flight < 3f, "flight " + flight);
    }

    @Test
    void notWantedFadesOutThenClearsAndNoneNew() {
        // the tear ahead, so a streak heads into the view and neither leaves it nor arrives in this test
        float edge = (float) Math.toRadians(2);
        ShootingStars s = new ShootingStars(new Random(4));
        while (s.streaks().isEmpty()) s.step(FRAME, true, AHEAD, edge, VIEW);
        s.step(ShootingStars.LEAVE / 4f, false, AHEAD, edge, VIEW);
        assertFalse(s.streaks().isEmpty());
        assertEquals(0.75f, s.streaks().get(0).leave(), 1e-4f);
        s.step(ShootingStars.LEAVE, false, AHEAD, edge, VIEW);
        assertTrue(s.streaks().isEmpty());
        for (int i = 0; i < 120; i++) s.step(FRAME, false, AHEAD, edge, VIEW);
        assertTrue(s.streaks().isEmpty());
    }

    @Test
    void clearRemovesAllAtOnce() {
        ShootingStars s = new ShootingStars(new Random(5));
        while (s.streaks().isEmpty()) s.step(FRAME, true, BEHIND, EDGE, VIEW);
        s.clear();
        assertTrue(s.streaks().isEmpty());
    }

    @Test
    void tailStartsShortAndTrailsBehindTheHead() {
        ShootingStars.Streak young = new ShootingStars.Streak(AHEAD, 1f, 0.02f, 0.02f, 1f);
        Vector3f end = ShootingStars.tailPoint(young, RIGHT, ShootingStars.TAIL_SEGMENTS, new Vector3f());
        assertEquals(0f, ShootingStars.angle(end, AHEAD), 1e-4f);
        ShootingStars.Streak old = new ShootingStars.Streak(AHEAD, 1f, 0.5f, 0.5f, 1f);
        Vector3f head = ShootingStars.tailPoint(old, RIGHT, 0, new Vector3f());
        Vector3f tail = ShootingStars.tailPoint(old, RIGHT, ShootingStars.TAIL_SEGMENTS, new Vector3f());
        assertEquals(ShootingStars.TAIL, ShootingStars.angle(head, tail), 1e-4f);
        assertTrue(ShootingStars.angle(tail, RIGHT) > ShootingStars.angle(head, RIGHT));
    }

    @Test
    void streakLeavingTheViewIsDropped() {
        ShootingStars s = new ShootingStars(new Random(6));
        while (s.streaks().isEmpty()) s.step(FRAME, true, BEHIND, EDGE, VIEW);
        // with the tear behind, every streak crosses out of view within about a second and is dropped
        for (int i = 0; i < 90; i++) s.step(FRAME, false, BEHIND, EDGE, VIEW);
        for (ShootingStars.Streak st : s.streaks()) {
            assertTrue(ShootingStars.onScreen(ShootingStars.tailPoint(st, BEHIND, 0, new Vector3f()), VIEW));
        }
        ShootingStars fresh = new ShootingStars(new Random(7));
        for (int i = 0; i < 60 * 5; i++) {
            fresh.step(FRAME, true, BEHIND, EDGE, VIEW);
            for (ShootingStars.Streak st : fresh.streaks()) {
                assertTrue(ShootingStars.onScreen(ShootingStars.tailPoint(st, BEHIND, 0, new Vector3f()), VIEW));
            }
        }
    }
}
