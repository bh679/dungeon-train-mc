package games.brennan.dungeontrain.client.menu;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class PanelRayTest {

    private static final Vec3 ANCHOR = new Vec3(10, 64, 20);
    private static final Vec3 RIGHT = new Vec3(1, 0, 0);
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Vec3 NORMAL = new Vec3(0, 0, 1);

    @Test
    void straightOnHitGivesPanelLocalCoordinates() {
        Vec3 origin = new Vec3(10.5, 64.25, 23);
        PanelRay.Hit hit = PanelRay.hit(ANCHOR, RIGHT, UP, NORMAL, origin, new Vec3(0, 0, -1), 1.0);
        assertNotNull(hit);
        assertEquals(0.5, hit.x(), 1.0e-9);
        assertEquals(0.25, hit.y(), 1.0e-9);
        assertEquals(3.0, hit.t(), 1.0e-9);
    }

    @Test
    void angledRayLandsWhereItCrossesThePlane() {
        Vec3 origin = new Vec3(10, 64, 22);
        Vec3 dir = new Vec3(1, 0.5, -1).normalize();
        PanelRay.Hit hit = PanelRay.hit(ANCHOR, RIGHT, UP, NORMAL, origin, dir, 1.0);
        assertNotNull(hit);
        assertEquals(2.0, hit.x(), 1.0e-9);
        assertEquals(1.0, hit.y(), 1.0e-9);
    }

    @Test
    void hitIsDividedByTheWorldScaleButDistanceIsNot() {
        Vec3 origin = new Vec3(11, 65, 24);
        PanelRay.Hit hit = PanelRay.hit(ANCHOR, RIGHT, UP, NORMAL, origin, new Vec3(0, 0, -1), 2.0);
        assertNotNull(hit);
        assertEquals(0.5, hit.x(), 1.0e-9);
        assertEquals(0.5, hit.y(), 1.0e-9);
        assertEquals(4.0, hit.t(), 1.0e-9);
    }

    @Test
    void parallelRayMisses() {
        assertNull(PanelRay.hit(ANCHOR, RIGHT, UP, NORMAL, new Vec3(10, 64, 23), new Vec3(1, 0, 0), 1.0));
    }

    @Test
    void panelBehindTheCameraMisses() {
        assertNull(PanelRay.hit(ANCHOR, RIGHT, UP, NORMAL, new Vec3(10, 64, 23), new Vec3(0, 0, 1), 1.0));
    }

    @Test
    void rayStartingOnThePlaneHitsAtZeroDistance() {
        PanelRay.Hit hit = PanelRay.hit(ANCHOR, RIGHT, UP, NORMAL, new Vec3(12, 64, 20), new Vec3(0, 0, -1), 1.0);
        assertNotNull(hit);
        assertEquals(0.0, hit.t(), 1.0e-9);
        assertEquals(2.0, hit.x(), 1.0e-9);
    }
}
