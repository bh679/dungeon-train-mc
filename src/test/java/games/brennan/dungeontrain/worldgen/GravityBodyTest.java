package games.brennan.dungeontrain.worldgen;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link GravityBody}: the hitbox and eyes of a player whose gravity rolls. */
final class GravityBodyTest {

    private static final double EPS = 1e-9;

    @Test
    @DisplayName("the box lies along the side nearest gravity, switching at the 45 degree marks")
    void axis() {
        assertEquals(0, GravityBody.axis(Math.toRadians(44)));
        assertEquals(1, GravityBody.axis(Math.toRadians(46)));
        assertEquals(1, GravityBody.axis(Math.toRadians(134)));
        assertEquals(2, GravityBody.axis(Math.toRadians(180)));
        assertEquals(3, GravityBody.axis(Math.toRadians(270)));
        assertEquals(0, GravityBody.axis(Math.toRadians(359)));
        assertEquals(1, GravityBody.axis(Math.toRadians(360 * 4 + 90)), "later laps turn many times");
    }

    @Test
    @DisplayName("standing on the left wall the box is 1.8 long sideways, growing away from the wall")
    void sidewaysBox() {
        AABB b = GravityBody.box(new Vec3(10, 64, 5), 0.6, 1.8, 1);
        assertEquals(5.0, b.minZ, EPS);
        assertEquals(6.8, b.maxZ, EPS);
        assertEquals(63.7, b.minY, EPS);
        assertEquals(64.3, b.maxY, EPS);
        assertEquals(9.7, b.minX, EPS);
        AABB up = GravityBody.box(new Vec3(10, 64, 5), 0.6, 1.8, 2);
        assertEquals(62.2, up.minY, EPS);
        assertEquals(64.0, up.maxY, EPS);
    }

    @Test
    @DisplayName("switching sides keeps the box centre")
    void switchKeepsCenter() {
        Vec3 feet = new Vec3(0, 64, 0);
        Vec3 c = GravityBody.center(feet, 1.8, 0);
        Vec3 sideFeet = GravityBody.feetFor(c, 1.8, 1);
        AABB a = GravityBody.box(feet, 0.6, 1.8, 0);
        AABB b = GravityBody.box(sideFeet, 0.6, 1.8, 1);
        assertEquals(a.getCenter().x, b.getCenter().x, EPS);
        assertEquals(a.getCenter().y, b.getCenter().y, EPS);
        assertEquals(a.getCenter().z, b.getCenter().z, EPS);
    }

    @Test
    @DisplayName("eyes: 1.62 up when standing, toward the head on a wall, always inside the box")
    void eyes() {
        Vec3 feet = new Vec3(0, 64, 0);
        Vec3 stand = GravityBody.eye(feet, 0.6, 1.8, 1.62, 1e-6);
        assertEquals(65.62, stand.y, 1e-4);
        Vec3 wall = GravityBody.eye(feet, 0.6, 1.8, 1.62, Math.PI / 2);
        assertEquals(1.62, wall.z, 1e-4);
        assertEquals(64.0, wall.y, 1e-4);
        Vec3 diag = GravityBody.eye(feet, 0.6, 1.8, 1.62, Math.toRadians(50));
        AABB box = GravityBody.box(feet, 0.6, 1.8, 1);
        assertTrue(box.contains(diag), "eye " + diag + " inside " + box);
    }
}
