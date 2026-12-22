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
    private static final Vec3 POS = new Vec3(10, 64, 5);

    @Test
    @DisplayName("at 0 degrees the box is vanilla's and the feet are the position")
    void vanilla() {
        AABB b = GravityBody.box(POS, 0.6, 1.8, 0.0);
        assertEquals(64.0, b.minY, EPS);
        assertEquals(65.8, b.maxY, EPS);
        assertEquals(4.7, b.minZ, EPS);
        assertEquals(5.3, b.maxZ, EPS);
        assertEquals(0.0, GravityBody.feetOffset(0.6, 1.8, 0.0).length(), EPS);
    }

    @Test
    @DisplayName("the box stays anchored at its bottom centre (Sable's assumption) and only its size turns")
    void anchoredLikeVanilla() {
        for (int deg = 0; deg < 360; deg += 5) {
            AABB b = GravityBody.box(POS, 0.6, 1.8, Math.toRadians(deg));
            assertEquals(POS.y, b.minY, EPS, "bottom at " + deg);
            assertEquals(POS.z, b.getCenter().z, EPS, "centred at " + deg);
            assertEquals(POS.x, b.getCenter().x, EPS);
        }
        AABB wall = GravityBody.box(POS, 0.6, 1.8, Math.PI / 2);
        assertEquals(0.6, wall.getYsize(), 1e-6);
        assertEquals(1.8, wall.getZsize(), 1e-6);
        AABB up = GravityBody.box(POS, 0.6, 1.8, Math.PI);
        assertEquals(1.8, up.getYsize(), 1e-6, "upside down it is vanilla's box again");
        double diag = (1.8 + 0.6) * Math.sqrt(0.5);
        assertEquals(diag, GravityBody.box(POS, 0.6, 1.8, Math.PI / 4).getYsize(), 1e-6);
    }

    @Test
    @DisplayName("the body turned about its feet fills the box: feet at the bottom, the wall side, or the top")
    void feet() {
        assertEquals(1.8, GravityBody.feetOffset(0.6, 1.8, Math.PI).y, 1e-6, "upside down the feet are at the top");
        Vec3 wall = GravityBody.feetOffset(0.6, 1.8, Math.PI / 2);
        assertEquals(0.3, wall.y, 1e-6);
        assertEquals(-0.9, wall.z, 1e-6, "on the left wall the feet are at the box's -Z face");
    }

    @Test
    @DisplayName("the box never jumps as the roll turns, over many turns")
    void continuous() {
        AABB prev = GravityBody.box(POS, 0.6, 1.8, 0.0);
        for (int i = 1; i <= 3600 * 4; i++) {
            AABB b = GravityBody.box(POS, 0.6, 1.8, Math.toRadians(i * 0.1));
            double step = Math.max(Math.abs(b.maxY - prev.maxY), Math.abs(b.maxZ - prev.maxZ));
            assertTrue(step < 0.005, "jump of " + step + " at " + (i * 0.1) + " degrees");
            prev = b;
        }
    }

    @Test
    @DisplayName("eyes: 1.62 up when standing, toward the head on a wall, always inside the box")
    void eyes() {
        assertEquals(65.62, GravityBody.eye(POS, 0.6, 1.8, 1.62, 0.0).y, 1e-9);
        Vec3 wall = GravityBody.eye(POS, 0.6, 1.8, 1.62, Math.PI / 2);
        assertEquals(5.0 - 0.9 + 1.62, wall.z, 1e-9);
        assertEquals(64.3, wall.y, 1e-9);
        for (int deg = 0; deg < 360; deg += 7) {
            double t = Math.toRadians(deg);
            assertTrue(GravityBody.box(POS, 0.6, 1.8, t).inflate(1e-9).contains(GravityBody.eye(POS, 0.6, 1.8, 1.62, t)), "eye at " + deg);
        }
    }

    @Test
    @DisplayName("step-up is off once the body leans past 45 degrees")
    void axis() {
        assertEquals(0, GravityBody.axis(Math.toRadians(44)));
        assertEquals(1, GravityBody.axis(Math.toRadians(46)));
        assertEquals(2, GravityBody.axis(Math.toRadians(180)));
        assertEquals(0, GravityBody.axis(Math.toRadians(359)));
    }
}
