package games.brennan.dungeontrain.client.live.cinematic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientTickRateTest {

    private static final long SECOND = 1_000_000_000L;

    /** {@code seconds} of client ticks at 20 a second, the world clock gaining {@code serverTps} a second. */
    private static ClientTickRate run(int seconds, double serverTps) {
        ClientTickRate rate = new ClientTickRate();
        for (int i = 0; i <= seconds * 20; i++) {
            rate.sample(i * SECOND / 20, Math.round(i * serverTps / 20.0));
        }
        return rate;
    }

    @Test
    @DisplayName("A healthy server reads 20")
    void healthy() {
        assertEquals(20.0, run(10, 20).tps(), 0.3);
    }

    @Test
    @DisplayName("A server at half speed reads about 10")
    void halfSpeed() {
        assertEquals(10.0, run(10, 10).tps(), 0.5);
    }

    @Test
    @DisplayName("Under three seconds on record is unknown, not slow")
    void tooLittle() {
        assertEquals(-1.0, run(2, 20).tps());
        assertEquals(-1.0, new ClientTickRate().tps());
    }

    @Test
    @DisplayName("Joining another world throws away what was on record")
    void newWorldResets() {
        ClientTickRate rate = run(10, 20);
        rate.sample(11 * SECOND, 5_000_000L);
        assertEquals(-1.0, rate.tps());
    }

    @Test
    @DisplayName("Never reads above 20, even when the clock is corrected forwards")
    void capped() {
        assertEquals(20.0, run(10, 26).tps());
    }
}
