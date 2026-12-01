package games.brennan.dungeontrain.client.constellation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstellationCarpetSinkTest {

    @Test
    void sinksOntoAShortBlockBelow() {
        assertEquals(15.0 / 16, ConstellationCarpetSink.sinkFor(1.0 / 16), 1e-9, "onto a carpet");
        assertEquals(0.5, ConstellationCarpetSink.sinkFor(0.5), 1e-9, "onto a slab");
    }

    @Test
    void staysOnAFullBlockOrNothing() {
        assertEquals(0, ConstellationCarpetSink.sinkFor(1.0), 1e-9);
        assertEquals(0, ConstellationCarpetSink.sinkFor(0), 1e-9);
    }

    @Test
    void cosmicCarpetAndEngineStarBothDrawDown() {
        assertTrue(ConstellationCarpetSink.appliesTo(
            games.brennan.dungeontrain.block.SkyboxSky.CONSTELLATION));
        assertTrue(ConstellationCarpetSink.appliesTo(
            games.brennan.dungeontrain.block.SkyboxSky.ENGINE_STAR), "the 3D view's window sits on a carpet too");
        for (games.brennan.dungeontrain.block.SkyboxSky sky : games.brennan.dungeontrain.block.SkyboxSky.values()) {
            if (sky == games.brennan.dungeontrain.block.SkyboxSky.CONSTELLATION
                || sky == games.brennan.dungeontrain.block.SkyboxSky.ENGINE_STAR) continue;
            assertFalse(ConstellationCarpetSink.appliesTo(sky), sky.name());
        }
    }
}
