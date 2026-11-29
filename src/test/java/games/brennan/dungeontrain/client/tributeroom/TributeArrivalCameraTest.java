package games.brennan.dungeontrain.client.tributeroom;

import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.portal.tribute.TributeRoomCamera;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TributeArrivalCameraTest {

    private static final TributeRoomCamera.Centre CENTRE = new TributeRoomCamera.Centre(18.5, -56.5, -100001.0);

    @Test
    void theLensStartsSquareOnAtThePicturesHeight() {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            CinematicCameraController.Pose start = TributeArrivalCamera.lensStart(CENTRE, facing, 2.5);
            assertEquals(CENTRE.y(), start.pos().y, 1e-9, facing.toString());
            assertEquals(0f, start.pitch(), 1e-6, facing.toString());
            // Looking from the lens along its yaw reaches the centre, 2.5 blocks on.
            double yaw = Math.toRadians(start.yaw());
            assertEquals(CENTRE.x(), start.pos().x - Math.sin(yaw) * 2.5, 1e-6, facing.toString());
            assertEquals(CENTRE.z(), start.pos().z + Math.cos(yaw) * 2.5, 1e-6, facing.toString());
        }
    }

    @Test
    void distanceOutIsAlongTheFacingOnly() {
        Vec3 eye = new Vec3(18.5 + 0.7, -57.38, -100001.0 + 2.5);
        assertEquals(2.5, TributeArrivalCamera.distanceOut(CENTRE, Direction.SOUTH, eye), 1e-9);
        assertEquals(-2.5, TributeArrivalCamera.distanceOut(CENTRE, Direction.NORTH, eye), 1e-9);
    }

    @Test
    void theBlendRunsFromTheLensToThePlayersEyesAndLook() {
        CinematicCameraController.Pose start = TributeArrivalCamera.lensStart(CENTRE, Direction.SOUTH, 2.5);
        Vec3 eye = new Vec3(18.5, -57.38, -99998.5);
        CinematicCameraController.Pose at0 = TributeArrivalCamera.blend(start, eye, 179f, -19.4f, 0.0);
        assertEquals(start.pos(), at0.pos());
        assertEquals(0f, at0.pitch(), 1e-6);
        CinematicCameraController.Pose at1 = TributeArrivalCamera.blend(start, eye, 179f, -19.4f, 1.0);
        assertEquals(eye.y, at1.pos().y, 1e-9);
        assertEquals(-19.4f, at1.pitch(), 1e-5);
        assertEquals(0f, net.minecraft.util.Mth.wrapDegrees(at1.yaw() - 179f), 1e-4);
    }

    @Test
    void theYawTakesTheShortWayRound() {
        // Lens at 180 (looking north), player at -179: one degree apart, never 359.
        CinematicCameraController.Pose start = new CinematicCameraController.Pose(Vec3.ZERO, 180f, 0f);
        CinematicCameraController.Pose mid = TributeArrivalCamera.blend(start, Vec3.ZERO, -179f, 0f, 0.5);
        assertEquals(0f, net.minecraft.util.Mth.wrapDegrees(mid.yaw() - 180.5f), 1e-4);
    }
}
