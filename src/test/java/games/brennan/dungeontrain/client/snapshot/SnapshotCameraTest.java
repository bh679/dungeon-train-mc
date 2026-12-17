package games.brennan.dungeontrain.client.snapshot;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tribute shot's angles follow the player, so the flower they planted is on the camera's side of them. */
class SnapshotCameraTest {

    private static final double EPS = 1.0e-6;

    /** MC yaw: 0 faces +Z, 90 faces -X. */
    private static Vec3 facing(float yaw) {
        double rad = Math.toRadians(yaw);
        return new Vec3(-Math.sin(rad), 0, Math.cos(rad));
    }

    @Test
    void firstAnglesAreInFrontWhicheverWayThePlayerFaces() {
        for (float yaw : new float[] { 0, 90, 180, -90, 37.5f, 725 }) {
            double[][] dirs = SnapshotCamera.tributeDirs(yaw);
            for (int i = 0; i < 4; i++) {
                double front = facing(yaw).dot(new Vec3(dirs[i][0], 0, dirs[i][1]));
                assertTrue(front > 0.4, "angle " + i + " at yaw " + yaw + " should be in front, was " + front);
            }
        }
    }

    @Test
    void directlyBehindIsTheLastResort() {
        double[][] dirs = SnapshotCamera.tributeDirs(90);
        double[] last = dirs[dirs.length - 1];
        assertTrue(last[0] > 0.8 && Math.abs(last[1]) < EPS, "facing -X, behind is +X");
    }

    @Test
    void earlierAnglesReachFurtherSoTheyWinWhenAllAreClear() {
        double[][] dirs = SnapshotCamera.tributeDirs(12);
        for (int i = 1; i < dirs.length; i++) {
            assertTrue(Math.hypot(dirs[i][0], dirs[i][1]) < Math.hypot(dirs[i - 1][0], dirs[i - 1][1]));
        }
    }

    @Test
    void aimsAtTheGroundInFrontOfThePlayer() {
        Vec3 aim = SnapshotCamera.tributeAim(new Vec3(10, 64, 20), 90);
        assertTrue(aim.x < 10, "facing -X");
        assertEquals(20, aim.z, EPS);
        assertTrue(aim.y > 64 && aim.y < 65);
    }
}
