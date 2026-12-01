package games.brennan.dungeontrain.client.constellation;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ConstellationGeometryTest {

    @Test
    void centreIsFortyFiveDegreesUpToTheSouth() {
        Vector3f c = ConstellationGeometry.point(0f, 0f);
        assertEquals(0f, c.x, 1e-4f);
        assertEquals(c.y, c.z, 1e-3f); // 45 degrees: as high as it is far
        assertEquals(ConstellationGeometry.DISTANCE, c.length(), 1e-3f);
    }

    @Test
    void lookingAtThePointHitsIt() {
        Vector3f target = ConstellationGeometry.point(0.4f, -0.3f).normalize();
        float[] hit = ConstellationGeometry.hit(target);
        assertNotNull(hit);
        assertEquals(0.4f, hit[0], 1e-4f);
        assertEquals(-0.3f, hit[1], 1e-4f);
    }

    @Test
    void lookingAwayMisses() {
        assertNull(ConstellationGeometry.hit(new Vector3f(0f, -0.7071f, -0.7071f)));
    }

    @Test
    void rightIsWestWhenFacingSouth() {
        // facing +Z, east (+X) is to the left: the disc's right points -X
        ConstellationGeometry.setHeading(0f);
        assertEquals(-1f, ConstellationGeometry.right().x, 1e-6f);
        assertEquals(0f, ConstellationGeometry.up().dot(ConstellationGeometry.forward()), 1e-5f);
    }

    @Test
    void headingTurnsThePatch() {
        try {
            ConstellationGeometry.setHeading(90f); // facing west (-X)
            org.joml.Vector3f f = ConstellationGeometry.forward();
            assertEquals(-0.7071f, f.x, 1e-3f);
            assertEquals(0.7071f, f.y, 1e-3f);
            assertEquals(0f, f.z, 1e-4f);
            assertEquals(-1f, ConstellationGeometry.right().z, 1e-5f); // facing west, north is on the right
            float[] hit = ConstellationGeometry.hit(f.normalize());
            assertEquals(0f, hit[0], 1e-4f);
            assertEquals(0f, hit[1], 1e-4f);
            assertNotNull(ConstellationGeometry.hit(ConstellationGeometry.point(0.5f, 0.5f).normalize()));
        } finally {
            ConstellationGeometry.setHeading(0f);
        }
    }

    @Test
    void aNewHeadingTurnsTheDiscOnlyWhenItMoves() {
        org.junit.jupiter.api.Assertions.assertFalse(ConstellationGeometry.turns(-90f, -90.5f));
        org.junit.jupiter.api.Assertions.assertFalse(ConstellationGeometry.turns(-90f, 270f)); // the same east
        org.junit.jupiter.api.Assertions.assertFalse(ConstellationGeometry.turns(179.5f, -179.8f)); // across the wrap
        org.junit.jupiter.api.Assertions.assertTrue(ConstellationGeometry.turns(-90f, 0f));
        org.junit.jupiter.api.Assertions.assertTrue(ConstellationGeometry.turns(-90f, 90f));
    }

    @Test
    void heightFollowsWhereThePlayerLooks() {
        org.junit.jupiter.api.Assertions.assertEquals(15f, ConstellationGeometry.elevationFor(-90f), 1e-4);
        org.junit.jupiter.api.Assertions.assertEquals(15f, ConstellationGeometry.elevationFor(-45f), 1e-4);
        org.junit.jupiter.api.Assertions.assertEquals(22.5f, ConstellationGeometry.elevationFor(-30f), 1e-4);
        org.junit.jupiter.api.Assertions.assertEquals(30f, ConstellationGeometry.elevationFor(-15f), 1e-4);
        org.junit.jupiter.api.Assertions.assertEquals(32.5f, ConstellationGeometry.elevationFor(-7.5f), 1e-4);
        org.junit.jupiter.api.Assertions.assertEquals(35f, ConstellationGeometry.elevationFor(-0.001f), 1e-2); // no step at the horizon
        org.junit.jupiter.api.Assertions.assertEquals(35f, ConstellationGeometry.elevationFor(0f), 1e-4);
        org.junit.jupiter.api.Assertions.assertEquals(40f, ConstellationGeometry.elevationFor(7.5f), 1e-4);
        org.junit.jupiter.api.Assertions.assertEquals(45f, ConstellationGeometry.elevationFor(15f), 1e-4);
        org.junit.jupiter.api.Assertions.assertEquals(45f, ConstellationGeometry.elevationFor(80f), 1e-4);
    }

    @Test
    void aimingAtTheHorizonHangsTheDisc35Up() {
        try {
            ConstellationGeometry.aimAt(0f, 0f); // south, level (pitch 0)
            org.joml.Vector3f f = ConstellationGeometry.forward();
            org.junit.jupiter.api.Assertions.assertEquals(Math.sin(Math.toRadians(35)), f.y, 1e-4);
            org.junit.jupiter.api.Assertions.assertTrue(f.z > 0); // south is +Z
            org.junit.jupiter.api.Assertions.assertTrue(ConstellationGeometry.movesFrom(0f, -15f)); // looking up: higher
            org.junit.jupiter.api.Assertions.assertFalse(ConstellationGeometry.movesFrom(0f, 0f));
        } finally {
            ConstellationGeometry.setHeading(0f);
        }
    }

    @Test
    void theDiscSpansWhatTheFovAndGuiScaleAsk() {
        // 854 x 480 GUI (GUI 3 on a 1440-high window): the sky picture's disc radius is 241.2 GUI px
        float sky = 241.2f, gui = 480f;
        // tan(a) = sky / (gui / 2) * tan(fov / 2)
        assertEquals(15.07f, ConstellationGeometry.angularRadiusFor(sky, gui, 30f), 0.05f);
        assertEquals(35.13f, ConstellationGeometry.angularRadiusFor(sky, gui, 70f), 0.05f);
        assertEquals(55.13f, ConstellationGeometry.angularRadiusFor(sky, gui, 110f), 0.05f);
        // only the picture-to-window ratio counts: twice both is the same disc
        float at3 = ConstellationGeometry.angularRadiusFor(sky, gui, 70f);
        assertEquals(at3, ConstellationGeometry.angularRadiusFor(sky * 2f, gui * 2f, 70f), 1e-4f);
    }

    @Test
    void aSkyPixelTakesTheScreenSpaceOfAGuiPixel() {
        float sky = 241.2f, gui = 480f, fov = 70f;
        float deg = ConstellationGeometry.angularRadiusFor(sky, gui, fov);
        // the disc's edge, seen straight on, sits sky GUI px from the screen's middle
        double edgeOnScreen = Math.tan(Math.toRadians(deg)) / Math.tan(Math.toRadians(fov / 2.0)) * (gui / 2.0);
        assertEquals(sky, edgeOnScreen, 1e-2);
    }

    @Test
    void fittingResizesTheDiscWhereItHangs() {
        try {
            ConstellationGeometry.setHeading(0f);
            Vector3f centre = ConstellationGeometry.point(0f, 0f);
            ConstellationGeometry.fit(50f);
            assertEquals((float) (ConstellationGeometry.DISTANCE * Math.tan(Math.toRadians(50))),
                ConstellationGeometry.radius(), 1e-3f);
            Vector3f again = ConstellationGeometry.point(0f, 0f);
            assertEquals(centre.x, again.x, 1e-4f);
            assertEquals(centre.y, again.y, 1e-4f);
            assertEquals(centre.z, again.z, 1e-4f);
            // the edge is 50 degrees off the centre, and a look at it hits radius 1
            Vector3f edge = ConstellationGeometry.point(1f, 0f).normalize();
            assertEquals(50f, (float) Math.toDegrees(edge.angle(new Vector3f(centre).normalize())), 1e-2f);
            float[] hit = ConstellationGeometry.hit(edge);
            assertNotNull(hit);
            assertEquals(1f, hit[0], 1e-4f);
            // turning keeps the size
            ConstellationGeometry.aimAt(90f, -30f);
            assertEquals((float) (ConstellationGeometry.DISTANCE * Math.tan(Math.toRadians(50))),
                ConstellationGeometry.radius(), 1e-3f);
        } finally {
            ConstellationGeometry.fit(ConstellationGeometry.DEFAULT_ANGULAR_RADIUS_DEG);
            ConstellationGeometry.setHeading(0f);
        }
    }

    @Test
    void fittingStaysWithinSaneBounds() {
        try {
            ConstellationGeometry.fit(89f);
            assertEquals((float) (ConstellationGeometry.DISTANCE
                * Math.tan(Math.toRadians(ConstellationGeometry.MAX_ANGULAR_RADIUS_DEG))), ConstellationGeometry.radius(), 1e-3f);
            ConstellationGeometry.fit(0f);
            assertEquals((float) (ConstellationGeometry.DISTANCE
                * Math.tan(Math.toRadians(ConstellationGeometry.MIN_ANGULAR_RADIUS_DEG))), ConstellationGeometry.radius(), 1e-3f);
            assertEquals(ConstellationGeometry.DEFAULT_ANGULAR_RADIUS_DEG,
                ConstellationGeometry.angularRadiusFor(0f, 480f, 70f), 1e-6f);
        } finally {
            ConstellationGeometry.fit(ConstellationGeometry.DEFAULT_ANGULAR_RADIUS_DEG);
        }
    }
}
