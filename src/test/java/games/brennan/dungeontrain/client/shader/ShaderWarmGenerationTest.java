package games.brennan.dungeontrain.client.shader;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.client.shader.ShaderWorldCrossfade.NONE;
import static games.brennan.dungeontrain.client.shader.ShaderWorldCrossfade.needsWarm;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When the Nether and End shader pipelines must be re-warmed, from Iris' pipeline generation. */
final class ShaderWarmGenerationTest {

    @Test
    @DisplayName("nothing warmed yet this session: warm on the first frame")
    void warmsFirstFrame() {
        assertTrue(needsWarm(NONE, 0L));
    }

    @Test
    @DisplayName("same generation as the last warm: the pipelines are still cached, no warm")
    void sameGenerationNoWarm() {
        assertFalse(needsWarm(3L, 3L));
    }

    @Test
    @DisplayName("Iris destroyed its cache (pack change, option change, respawn): warm again")
    void destroyedCacheWarms() {
        assertTrue(needsWarm(3L, 4L));
    }

    @Test
    @DisplayName("generation unreadable: warm once per login, then never again until logout")
    void unreadableGenerationWarmsOnce() {
        assertTrue(needsWarm(NONE, -1L));
        assertFalse(needsWarm(-1L, -1L));
    }
}
