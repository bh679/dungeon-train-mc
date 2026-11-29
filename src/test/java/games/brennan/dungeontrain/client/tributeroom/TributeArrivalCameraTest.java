package games.brennan.dungeontrain.client.tributeroom;

import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.portal.tribute.TributeRoomCamera;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TributeArrivalCameraTest {

    private static final TributeRoomCamera.Centre CENTRE = new TributeRoomCamera.Centre(18.5, -56.5, -100001.0);
    private static final Vec3 EYE = new Vec3(18.5, -57.38, -99998.5);

    @Test
    void anAxisPointIsSquareOnAtThePicturesHeight() {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            CinematicCameraController.Pose start = TributeArrivalCamera.axisPoint(CENTRE, facing, 2.5);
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
    void theStartIsWhereThePictureFillsTheView() {
        double pictureH = 2.67;
        double start = TributeArrivalCamera.startDistance(pictureH, 70.0, 2.5);
        assertTrue(start < 2.5, "a 70 FOV fills from nearer than the player, so it backs out " + start);
        assertEquals(70.0, Math.toDegrees(2 * Math.atan(pictureH / 2 / start)), 1e-6, "fills exactly");
        // A narrow FOV would fill from behind the player: it starts at their distance instead.
        assertEquals(2.5, TributeArrivalCamera.startDistance(pictureH, 30.0, 2.5), 1e-9);
    }

    @Test
    void stageOneBacksStraightOutLevel() {
        CinematicCameraController.Pose first = TributeArrivalCamera.at(0, CENTRE, Direction.SOUTH, 1.9, 2.5, EYE, 180f, -19.4f);
        assertEquals(CENTRE.z() + 1.9, first.pos().z, 1e-9);
        CinematicCameraController.Pose held = TributeArrivalCamera.at(TributeArrivalCamera.HOLD_MS, CENTRE, Direction.SOUTH,
            1.9, 2.5, EYE, 180f, -19.4f);
        assertEquals(CENTRE.z() + 1.9, held.pos().z, 1e-9, "still while the menu dissolves");
        CinematicCameraController.Pose mid = TributeArrivalCamera.at(TributeArrivalCamera.HOLD_MS + TributeArrivalCamera.OUT_MS / 2, CENTRE, Direction.SOUTH,
            1.9, 2.5, EYE, 180f, -19.4f);
        assertEquals(CENTRE.z() + 2.2, mid.pos().z, 1e-9, "smoothstep is symmetric");
        for (CinematicCameraController.Pose p : new CinematicCameraController.Pose[] {first, mid}) {
            assertEquals(CENTRE.y(), p.pos().y, 1e-9, "stays at the picture's height");
            assertEquals(CENTRE.x(), p.pos().x, 1e-9, "stays on the axis");
            assertEquals(0f, p.pitch(), 1e-6, "level");
        }
    }

    @Test
    void stageTwoComesDownToTheEyesAndLook() {
        long down = TributeArrivalCamera.HOLD_MS + TributeArrivalCamera.OUT_MS;
        CinematicCameraController.Pose top = TributeArrivalCamera.at(down, CENTRE, Direction.SOUTH, 1.9, 2.5, EYE, 179f, -19.4f);
        assertEquals(CENTRE.y(), top.pos().y, 1e-9, "starts where stage one ended");
        assertEquals(CENTRE.z() + 2.5, top.pos().z, 1e-9);
        CinematicCameraController.Pose almost = TributeArrivalCamera.at(down + TributeArrivalCamera.DOWN_MS - 1, CENTRE,
            Direction.SOUTH, 1.9, 2.5, EYE, 179f, -19.4f);
        assertEquals(EYE.y, almost.pos().y, 1e-3);
        assertEquals(-19.4f, almost.pitch(), 1e-3);
        assertNull(TributeArrivalCamera.at(down + TributeArrivalCamera.DOWN_MS, CENTRE, Direction.SOUTH, 1.9, 2.5, EYE, 179f, -19.4f),
            "done: the player's own camera");
    }

    @Test
    void theYawTakesTheShortWayRound() {
        // Lens at 180 (looking north), player at -179: one degree apart, never 359.
        CinematicCameraController.Pose start = new CinematicCameraController.Pose(Vec3.ZERO, 180f, 0f);
        CinematicCameraController.Pose mid = TributeArrivalCamera.blend(start, Vec3.ZERO, -179f, 0f, 0.5);
        assertEquals(0f, net.minecraft.util.Mth.wrapDegrees(mid.yaw() - 180.5f), 1e-4);
    }
}
