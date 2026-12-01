package games.brennan.dungeontrain.client.constellation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstellationTearMaskTest {

    @Test
    void lineWidthFollowsTheFieldOfView() {
        // FOV 70: m11 = 1 / tan(35 degrees)
        float m11 = (float) (1.0 / Math.tan(Math.toRadians(35)));
        float wide = ConstellationTearMask.linePixels(0.01f, m11, 1000);
        assertEquals(0.01f * m11 * 500f, wide, 1e-4f);
        // a narrower FOV zooms in: the same angle covers more pixels
        float m11Zoomed = (float) (1.0 / Math.tan(Math.toRadians(15)));
        assertTrue(ConstellationTearMask.linePixels(0.01f, m11Zoomed, 1000) > wide);
        // twice the frame height, twice the pixels
        assertEquals(2f * wide, ConstellationTearMask.linePixels(0.01f, m11, 2000), 1e-3f);
    }

    @Test
    void lineIsNeverUnderAPixel() {
        assertEquals(1f, ConstellationTearMask.linePixels(1e-6f, 1f, 100), 0f);
    }

    @Test
    void sparksAreThickestJustPastTheLineAndRareFurtherOut() {
        float peak = ConstellationTearMask.sparkKeep(ConstellationTearMask.MIDDLE);
        assertEquals(1f, peak, 1e-6f);
        assertTrue(ConstellationTearMask.sparkKeep(0.5f) < peak);
        assertTrue(ConstellationTearMask.sparkKeep(3f) < 0.5f, "few by three line widths");
        assertTrue(ConstellationTearMask.sparkKeep(3.4f) >= ConstellationTearMask.SPARSEST);
        assertEquals(0f, ConstellationTearMask.sparkKeep(ConstellationTearMask.BAND + 0.1f), 0f, "none past the band");
    }

    @Test
    void shaderKeepsTheSameNumbers() throws Exception {
        String fsh;
        try (var in = getClass().getResourceAsStream("/assets/dungeontrain/shaders/core/block_tear.fsh")) {
            fsh = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        assertTrue(fsh.contains("const float BAND = " + ConstellationTearMask.BAND + ";"));
        assertTrue(fsh.contains("const float MIDDLE = " + ConstellationTearMask.MIDDLE + ";"));
        assertTrue(fsh.contains("const float FOCUS = " + ConstellationTearMask.FOCUS + ";"));
        assertTrue(fsh.contains("const float SPARSEST = " + ConstellationTearMask.SPARSEST + ";"));
    }

    @Test
    void cloudsCountAsSkyNotBlocks() {
        assertEquals(ConstellationClouds.BIT, ConstellationTearMask.SKY_BITS, "only the cloud mark, stamped fresh each frame");
        assertEquals(0, ConstellationTearMask.SKY_BITS & (ConstellationSky.HIDE_BIT | ConstellationSky.PATCH_BIT | 0x0F | 0x80),
            "never the patch's working bits, the skybox ids or the hole reopen");
    }
}
