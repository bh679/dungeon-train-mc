package games.brennan.dungeontrain.client.constellation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConstellationSkyControlsTest {

    @Test
    void barFadesInAndOutOverFadeMs() {
        assertEquals(1.0, ConstellationSkyControls.step(0.0, true, ConstellationSkyControls.FADE_MS), 1e-9);
        assertEquals(0.5, ConstellationSkyControls.step(0.0, true, ConstellationSkyControls.FADE_MS / 2), 1e-2);
        assertEquals(0.0, ConstellationSkyControls.step(1.0, false, ConstellationSkyControls.FADE_MS), 1e-9);
        assertEquals(1.0, ConstellationSkyControls.step(1.0, true, 1000), 1e-9);
    }

    @Test
    void glowColourCarriesAlpha() {
        assertEquals(0, ConstellationWindowGlow.colour(0f) >>> 24);
        assertEquals(255, ConstellationWindowGlow.colour(1f) >>> 24);
    }

    @Test
    void carpetSinksOntoShortBlocksOnly() {
        assertEquals(0.5, ConstellationCarpetSink.sinkFor(0.5), 1e-9);
        assertEquals(0.0, ConstellationCarpetSink.sinkFor(1.0), 1e-9);
        assertEquals(0.0, ConstellationCarpetSink.sinkFor(0.0), 1e-9);
    }

    @Test
    void glowCornersStayOneBlockApartOutInACarriagePlot() {
        int x = 20_481_049; // a carriage's plot sits about 2e7 out, past where a float holds every integer
        assertEquals(1.0, ConstellationWindowGlow.at(x, 1) - ConstellationWindowGlow.at(x, 0), 1e-9);
        assertEquals(0.5, ConstellationWindowGlow.at(x, 0.5) - ConstellationWindowGlow.at(x, 0), 1e-9);
    }
}
