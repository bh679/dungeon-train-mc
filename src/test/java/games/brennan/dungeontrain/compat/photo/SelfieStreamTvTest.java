package games.brennan.dungeontrain.compat.photo;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Live Eye selfie's background: which TVs count as behind the player, and which show their stream. */
final class SelfieStreamTvTest {

    private static final Vec3 EYE = new Vec3(0.5, 65.6, 0.5);
    /** The player faces +X, so behind is -X. */
    private static final Vec3 BEHIND = new Vec3(-1, 0, 0);

    @Test
    @DisplayName("a TV straight behind, within reach, is in the shot")
    void straightBehind() {
        assertTrue(SelfieStreamTv.inCone(EYE, BEHIND, new Vec3(-5.5, 65.5, 0.5)));
    }

    @Test
    @DisplayName("a TV in front of the player is not the selfie's background")
    void inFront() {
        assertFalse(SelfieStreamTv.inCone(EYE, BEHIND, new Vec3(6.5, 65.5, 0.5)));
    }

    @Test
    @DisplayName("a TV off to the side, outside the cone, does not count")
    void besideOutsideCone() {
        assertFalse(SelfieStreamTv.inCone(EYE, BEHIND, new Vec3(-1.5, 65.5, 6.5)));
    }

    @Test
    @DisplayName("a TV behind but at an angle inside the cone counts")
    void angledInsideCone() {
        assertTrue(SelfieStreamTv.inCone(EYE, BEHIND, new Vec3(-6.5, 67.5, 3.5)));
    }

    @Test
    @DisplayName("a TV behind but beyond reach does not count")
    void tooFar() {
        assertFalse(SelfieStreamTv.inCone(EYE, BEHIND, new Vec3(-20.5, 65.5, 0.5)));
    }

    @Test
    @DisplayName("with one stream, either cassette shows the streamer")
    void oneStream() {
        assertTrue(SelfieStreamTv.showsStreamer(false, false, false));
        assertTrue(SelfieStreamTv.showsStreamer(true, false, false));
    }

    @Test
    @DisplayName("with two streams, only the cassette for the player's own channel counts")
    void twoStreams() {
        assertTrue(SelfieStreamTv.showsStreamer(false, true, false));
        assertFalse(SelfieStreamTv.showsStreamer(true, true, false));
        assertTrue(SelfieStreamTv.showsStreamer(true, true, true));
        assertFalse(SelfieStreamTv.showsStreamer(false, true, true));
    }
}
