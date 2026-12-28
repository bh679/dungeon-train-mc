package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomNightSkyTest {

    /** Vanilla's night: getSkyDarken bottoms out once {@code cos(angle) * 2 + 0.5} is at or under 0. */
    private static boolean fullyDark(float timeOfDay) {
        return Math.cos(timeOfDay * Math.PI * 2.0) * 2.0 + 0.5 <= 0.0;
    }

    @Test
    @DisplayName("Out of a Night room every time passes through untouched")
    void untouchedOutside() {
        for (float t = 0.0f; t < 1.0f; t += 0.05f) assertEquals(t, RoomNightSky.timeOfDay(t, 0.0f));
        assertEquals(6000, RoomNightSky.worldTime(6000, 0.0f));
    }

    @Test
    @DisplayName("In a Night room it is the same dark hour whatever the clock says")
    void darkAtEveryHour() {
        float night = RoomNightSky.timeOfDay(0.0f, 1.0f);
        assertTrue(fullyDark(night), "night at " + night);
        for (float t = 0.0f; t < 1.0f; t += 0.05f) assertEquals(night, RoomNightSky.timeOfDay(t, 1.0f), 1.0e-4f);
        for (int tick = 0; tick < 24000; tick += 1000) {
            assertEquals(RoomNightSky.NIGHT_TICK, RoomNightSky.worldTime(tick, 1.0f));
        }
    }

    @Test
    @DisplayName("Partway in, the time stays a real time of day")
    void easesOnTheRing() {
        for (float t = 0.0f; t < 1.0f; t += 0.05f) {
            float mid = RoomNightSky.timeOfDay(t, 0.5f);
            assertTrue(mid >= 0.0f && mid < 1.0f, t + " -> " + mid);
        }
    }
}
