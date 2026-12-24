package games.brennan.dungeontrain.worldgen;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link GravityFrame} and {@link GravityRoll#jumpVelocity}: the maths behind walking on walls and ceilings. */
final class GravityFrameTest {

    private static final double EPS = 1e-6;
    private static final double HALF_PI = Math.PI / 2;

    @Test
    @DisplayName("the frame turns world down into gravity's direction")
    void frameTurnsDownIntoGravity() {
        for (double theta : new double[] {0.3, HALF_PI, Math.PI, 4.0}) {
            double[] down = GravityFrame.toWorld(theta, 0, -1, 0);
            double[] dir = GravityRoll.direction(theta);
            for (int i = 0; i < 3; i++) assertEquals(dir[i], down[i], EPS);
            double[] back = GravityFrame.toLocal(theta, down[0], down[1], down[2]);
            assertEquals(-1.0, back[1], EPS);
        }
    }

    @Test
    @DisplayName("local and world look round-trip; with no roll they are the same")
    void lookRoundTrip() {
        double[] same = GravityFrame.worldLook(0.0, 30, 20);
        assertEquals(30, same[0], EPS);
        assertEquals(20, same[1], EPS);
        double[] w = GravityFrame.worldLook(1.1, 40, -25);
        double[] l = GravityFrame.localLook(1.1, w[0], w[1]);
        assertEquals(40, l[0], 1e-4);
        assertEquals(-25, l[1], 1e-4);
        // standing on the left wall (gravity -Z) looking along the track: still facing +X
        double[] along = GravityFrame.worldLook(HALF_PI, -90, 0);
        assertEquals(-90, along[0], 1e-4);
        assertEquals(0, along[1], 1e-4);
        // ...and looking "down" at that wall means looking toward -Z in the world
        double[] atWall = GravityFrame.look(GravityFrame.worldLook(HALF_PI, -90, 90)[0], GravityFrame.worldLook(HALF_PI, -90, 90)[1]);
        assertEquals(-1.0, atWall[2], 1e-4);
    }

    @Test
    @DisplayName("camera: no roll is the plain look; along the track it rolls by the gravity angle")
    void cameraAngles() {
        double[] plain = GravityFrame.cameraAngles(0.0, 30, 20);
        assertEquals(0.0, wrap(plain[0] - 30), 1e-3);
        assertEquals(20, plain[1], 1e-3);
        assertEquals(0.0, plain[2], 1e-3);
        double[] side = GravityFrame.cameraAngles(HALF_PI, -90, 0);
        assertEquals(0.0, wrap(side[0] + 90), 1e-3);
        assertEquals(0.0, side[1], 1e-3);
        assertEquals(90.0, side[2], 1e-3);
        // the camera looks where the player's world look points
        double[] w = GravityFrame.worldLook(0.7, 15, 35);
        double[] cam = GravityFrame.cameraAngles(0.7, 15, 35);
        double[] wl = GravityFrame.look(w[0], w[1]);
        double[] cl = GravityFrame.look(cam[0], cam[1]);
        for (int i = 0; i < 3; i++) assertEquals(wl[i], cl[i], 1e-4);
    }

    @Test
    @DisplayName("walkable: within 70 degrees of up; at 45 degrees floor and wall both count")
    void walkable() {
        double[] down = GravityRoll.direction(0.0);
        assertTrue(GravityFrame.walkable(0, 1, 0, down));
        assertFalse(GravityFrame.walkable(0, 0, 1, down));
        double[] left = GravityRoll.direction(HALF_PI);
        assertTrue(GravityFrame.walkable(0, 0, 1, left), "the left wall's face is the floor");
        assertFalse(GravityFrame.walkable(0, 1, 0, left));
        double[] corner = GravityRoll.direction(Math.PI / 4);
        assertTrue(GravityFrame.walkable(0, 1, 0, corner));
        assertTrue(GravityFrame.walkable(0, 0, 1, corner));
        double[] steep = GravityRoll.direction(Math.toRadians(75));
        assertFalse(GravityFrame.walkable(0, 1, 0, steep), "75 degrees from up is too steep");
        assertTrue(GravityFrame.walkable(0, -1, 0, GravityRoll.direction(Math.PI)), "the ceiling, upside down");
    }

    @Test
    @DisplayName("drag and fall: vanilla's numbers when gravity is down, turned with it otherwise")
    void dragAndFall() {
        double[] d = GravityFrame.dragAndFall(0.2, 0.0, 0.1, GravityRoll.direction(0.0), 0.08, 0.546);
        assertEquals(0.2 * 0.546, d[0], EPS);
        assertEquals(-0.08 * 0.98, d[1], EPS);
        assertEquals(0.1 * 0.546, d[2], EPS);
        double[] s = GravityFrame.dragAndFall(0.2, 0.0, 0.0, GravityRoll.direction(HALF_PI), 0.08, 0.546);
        assertEquals(-0.08 * 0.98, s[2], EPS);
        assertEquals(0.0, s[1], EPS);
    }

    @Test
    @DisplayName("a jump pushes away from gravity: up off the floor, off the left wall, down off the ceiling")
    void jumpAgainstGravity() {
        double[] floor = GravityRoll.jumpVelocity(0.1, -0.08, 0.0, GravityRoll.direction(0.0), 0.42);
        assertEquals(0.1, floor[0], EPS);
        assertEquals(0.42, floor[1], EPS);
        double[] wall = GravityRoll.jumpVelocity(0.1, 0.0, -0.08, GravityRoll.direction(HALF_PI), 0.42);
        assertEquals(0.42, wall[2], EPS);
        assertEquals(0.0, wall[1], EPS);
        double[] ceiling = GravityRoll.jumpVelocity(0.0, 0.08, 0.0, GravityRoll.direction(Math.PI), 0.42);
        assertEquals(-0.42, ceiling[1], EPS);
    }

    private static double wrap(double deg) {
        double d = deg % 360.0;
        if (d > 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }

    @Test
    @DisplayName("standing on a walkable floor at 60 degrees: no slide, only pressed into it")
    void standNoSlide() {
        double[] g60 = GravityRoll.direction(Math.toRadians(60));
        double[] v = {0, 0, 0};
        for (int i = 0; i < 40; i++) v = GravityFrame.stand(v[0], 0.0, v[2], g60, 0.08, 0.546, true, false);
        assertEquals(0.0, v[2], EPS, "no sideways slide");
        assertTrue(v[1] < 0, "pressed into the floor");
        double[] corner = GravityFrame.stand(0, 0, 0, g60, 0.08, 0.546, true, true);
        assertTrue(corner[1] < 0 && corner[2] < 0, "in a corner both surfaces are pressed");
    }

    @Test
    @DisplayName("walking keys follow the surface stood on, and walking into a wall in a corner walks up it")
    void walkAlongSurface() {
        // on the floor only, keys tilted up off it walk along it at full speed
        double[] w = GravityFrame.alongSurface(0.0, 0.05, -0.0866, true, -1, false, 0);
        assertEquals(0.0, w[1], EPS);
        assertEquals(-0.1, w[2], 1e-4);
        // floor-and-left-wall corner at 45 degrees, facing the wall: up the wall
        double[] up = GravityFrame.alongSurface(0.0, 0.0707, -0.0707, true, -1, true, -1);
        assertEquals(0.1, up[1], 1e-4);
        assertEquals(0.0, up[2], EPS);
        // same corner, facing away from the wall: along the floor
        double[] away = GravityFrame.alongSurface(0.0, -0.0707, 0.0707, true, -1, true, -1);
        assertEquals(0.0, away[1], EPS);
        assertEquals(0.1, away[2], 1e-4);
        // which surface a step walks away from: the wall on the -Z side, not the floor it walks along
        assertTrue(GravityFrame.leaves(away[2], -1), "a step toward +Z leaves a wall on the -Z side");
        assertFalse(GravityFrame.leaves(away[1], -1), "it does not leave the floor");
        assertFalse(GravityFrame.leaves(up[2], -1), "walking up the wall does not leave it");
        double[] straight = GravityFrame.alongSurface(0.0, -0.1, 0.0, true, -1, false, 0);
        assertEquals(-0.1, straight[1], EPS, "walking straight at the surface is left alone");
    }
}
