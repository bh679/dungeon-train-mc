package games.brennan.dungeontrain.client.loadingnews;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class LoadingTextSpeedTest {

    @Test
    @DisplayName("The default speed leaves every line's time as it was")
    void defaultSpeed_changesNothing() {
        for (long ms : new long[] {1, 1200, 2505, 6000, 12000}) {
            assertEquals(ms, LoadingTextSpeed.scale(ms, ClientDisplayConfig.DEFAULT_LOADING_TEXT_SPEED));
            assertEquals(ms, LoadingTextSpeed.scale(ms), "before the config loads");
        }
    }

    @Test
    @DisplayName("Slower speeds hold a line longer, faster speeds shorter")
    void speed_scalesTime() {
        assertEquals(2400, LoadingTextSpeed.scale(1200, 50));
        assertEquals(600, LoadingTextSpeed.scale(1200, 200));
        assertEquals(400, LoadingTextSpeed.scale(1200, 300));
    }

    @Test
    @DisplayName("Out-of-range speeds are held to the slider's ends, and a line always has some time")
    void speed_isClamped() {
        assertEquals(LoadingTextSpeed.scale(1200, 50), LoadingTextSpeed.scale(1200, 0));
        assertEquals(LoadingTextSpeed.scale(1200, 50), LoadingTextSpeed.scale(1200, -100));
        assertEquals(LoadingTextSpeed.scale(1200, 300), LoadingTextSpeed.scale(1200, 9999));
        assertEquals(1, LoadingTextSpeed.scale(1, 300));
    }
}
