package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.client.live.cinematic.CinematicShotFinder.Place;
import org.joml.Vector3d;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CinematicShotPlaceTest {

    @Test
    @DisplayName("Off the train, or walled on both sides, is no place for a shot")
    void none() {
        assertEquals(Place.NONE, CinematicShotFinder.place(false, false, true, true, true, false));
        assertEquals(Place.NONE, CinematicShotFinder.place(true, true, false, false, false, false));
        assertEquals(Place.NONE, CinematicShotFinder.place(true, false, false, false, false, false));
    }

    @Test
    @DisplayName("Under a roof with one side open is an open wall")
    void openWall() {
        assertEquals(Place.OPEN_WALL, CinematicShotFinder.place(true, true, true, false, false, false));
        assertEquals(Place.OPEN_WALL, CinematicShotFinder.place(true, true, false, true, false, false));
    }

    @Test
    @DisplayName("Open on both sides along the carriage with no room underneath is a whole flatbed")
    void flatbed() {
        assertEquals(Place.FLATBED, CinematicShotFinder.place(true, false, true, true, true, false));
    }

    @Test
    @DisplayName("A roof, a coupling pad or a flatbed with something standing on it is the nearer shot")
    void roofOrPad() {
        assertEquals(Place.ROOF_OR_PAD, CinematicShotFinder.place(true, false, true, true, true, true));
        assertEquals(Place.ROOF_OR_PAD, CinematicShotFinder.place(true, false, true, true, false, false));
        assertEquals(Place.ROOF_OR_PAD, CinematicShotFinder.place(true, false, true, false, true, false));
    }

    @Test
    @DisplayName("A whole flatbed is shot from further back than a roof, and a roof from further than an open wall")
    void distances() {
        double flatbed = CinematicShotFinder.distancesFor(Place.FLATBED)[0];
        double roof = CinematicShotFinder.distancesFor(Place.ROOF_OR_PAD)[0];
        double wall = CinematicShotFinder.distancesFor(Place.OPEN_WALL)[0];
        assertTrue(flatbed > roof && roof > wall);
        assertEquals(0, CinematicShotFinder.distancesFor(Place.NONE).length);
        for (Place place : Place.values()) {
            for (double d : CinematicShotFinder.distancesFor(place)) assertTrue(d >= CinematicShotFinder.MIN_CLEAR);
        }
    }

    @Test
    @DisplayName("The camera stands out to the chosen side, and beside an open wall stays near eye level")
    void cameraSpot() {
        Vector3d feet = new Vector3d(10, 64, 0);
        Vector3d right = CinematicShotFinder.cameraLocal(Place.FLATBED, feet, 1, 18);
        Vector3d left = CinematicShotFinder.cameraLocal(Place.FLATBED, feet, -1, 18);
        assertEquals(18, right.z, 1e-9);
        assertEquals(-18, left.z, 1e-9);
        Vector3d wall = CinematicShotFinder.cameraLocal(Place.OPEN_WALL, feet, 1, 7);
        assertTrue(wall.y - feet.y < 2.0, "level enough to see in under the roof");
        assertTrue(right.y > wall.y);
    }

    @Test
    @DisplayName("a wide shot is further out, higher and further behind than the close one")
    void wideShotsSitFurtherOut() {
        for (Place place : new Place[] {Place.FLATBED, Place.ROOF_OR_PAD, Place.OPEN_WALL}) {
            double[] close = CinematicShotFinder.distancesFor(place, false);
            double[] wide = CinematicShotFinder.distancesFor(place, true);
            assertTrue(wide.length > 0);
            for (double w : wide) assertTrue(w > close[0], place + " wide " + w + " is not past the close " + close[0]);
            Vector3d feet = new Vector3d(4, 1, 0);
            Vector3d near = CinematicShotFinder.cameraLocal(place, feet, 1, close[0], false);
            Vector3d far = CinematicShotFinder.cameraLocal(place, feet, 1, wide[0], true);
            assertTrue(far.z > near.z);
            assertTrue(far.y > near.y);
            assertTrue(far.x < near.x);
        }
        assertEquals(0, CinematicShotFinder.distancesFor(Place.NONE, true).length);
    }

    @Test
    @DisplayName("a far shot starts at any of its distances and only steps nearer from there")
    void farShotsStartAnywhereAndStepNearer() {
        double[] all = CinematicShotFinder.distancesFor(Place.ROOF_OR_PAD, true);
        assertEquals(45, all[0]);
        assertEquals(25, all[all.length - 1]);
        for (int pick = 0; pick < 8; pick++) {
            double[] from = CinematicShotFinder.wideFrom(Place.ROOF_OR_PAD, pick);
            assertEquals(all[pick % all.length], from[0]);
            for (int i = 1; i < from.length; i++) assertTrue(from[i] < from[i - 1]);
        }
        assertEquals(0, CinematicShotFinder.wideFrom(Place.NONE, 3).length);
    }
}
