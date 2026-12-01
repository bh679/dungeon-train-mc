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
}
