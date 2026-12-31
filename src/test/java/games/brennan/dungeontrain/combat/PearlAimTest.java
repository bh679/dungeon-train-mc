package games.brennan.dungeontrain.combat;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link PearlAim}: flat throws at a player, lobs onto the train, and leading a moving one. */
final class PearlAimTest {

    @Test
    @DisplayName("a direct throw reaches the height it was aimed at, over the whole range, up and down")
    void direct() {
        for (double flat = 6.5; flat <= 30.5; flat += 1.0) {
            for (double rise = -6; rise <= 4; rise += 1.0) {
                double pitch = PearlAim.directPitch(flat, rise);
                assertEquals(rise, PearlAim.flight(flat, pitch).rise(), 0.35, "flat " + flat + " rise " + rise);
            }
        }
    }

    @Test
    @DisplayName("a direct throw along a carriage stays low enough to clear its roof")
    void staysLow() {
        double pitch = PearlAim.directPitch(12, -1.6);
        double top = 0;
        for (double x = 0; x <= 12; x += 0.5) top = Math.max(top, PearlAim.flight(x, pitch).rise());
        assertTrue(top < 1.0, "rose " + top);
    }

    @Test
    @DisplayName("a lob comes down onto a roof, clearing its near edge")
    void lob() {
        for (double flat = 4; flat <= 24; flat += 1.0) {
            for (double rise = 2; rise <= 12; rise += 1.0) {
                double pitch = PearlAim.lobPitch(flat, rise);
                double there = PearlAim.flight(flat, pitch).rise();
                assertTrue(there >= rise && there <= rise + 2.5, "flat " + flat + " rise " + rise + " got " + there);
                assertTrue(PearlAim.flight(flat - 3.5, pitch).rise() > rise, "edge at flat " + flat + " rise " + rise);
            }
        }
    }

    @Test
    @DisplayName("too high to reach is no throw")
    void outOfReach() {
        assertNull(PearlAim.lob(Vec3.ZERO, new Vec3(10, 60, 0), Vec3.ZERO));
    }

    @Test
    @DisplayName("on a moving train it aims at where the spot will be")
    void leads() {
        Vec3 drift = new Vec3(0.1, 0, 0);
        Vec3 to = new Vec3(0, 6, 12);
        Vec3 way = PearlAim.lob(Vec3.ZERO, to, drift);
        double pitch = Math.asin(way.y);
        double flat = 12 / (way.z / Math.cos(pitch));
        double ticks = PearlAim.flight(flat, pitch).ticks();
        assertEquals(drift.x * ticks, way.x / Math.cos(pitch) * flat, 0.3);
    }
}
