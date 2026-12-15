package games.brennan.dungeontrain.client.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Throwables outline: two pixels, solid against the item and fading outward. */
final class OutlineGlowTest {

    @Test
    @DisplayName("solid next to the shape, half a pixel further, then nothing")
    void fades() {
        assertEquals(0f, OutlineGlow.strength(0));
        assertEquals(1f, OutlineGlow.strength(1));
        assertEquals(0.5f, OutlineGlow.strength(2), 1e-6);
        assertEquals(0f, OutlineGlow.strength(3));
        assertTrue(OutlineGlow.strength(Math.sqrt(2)) < 1f);
    }

    @Test
    @DisplayName("a shape touching its edge still gets the whole outline")
    void reachesPastTheEdge() {
        boolean[] shape = new boolean[16 * 16];
        shape[0] = true; // the top-left corner
        float[] a = OutlineGlow.alphas(shape, 16, 1);
        int side = 20, corner = 2 * side + 2;
        assertEquals(side * side, a.length);
        assertEquals(0f, a[corner]);
        assertEquals(1f, a[corner - 1]);
        assertEquals(0.5f, a[corner - 2], 1e-6);
        assertEquals(0.5f, a[corner - 2 * side], 1e-6);
        assertEquals(0f, a[corner + 3]);
    }

    @Test
    @DisplayName("a sharper texture's outline is as wide on screen")
    void scales() {
        boolean[] shape = new boolean[32 * 32];
        shape[0] = true;
        float[] a = OutlineGlow.alphas(shape, 32, 2);
        int side = 40, corner = 4 * side + 4;
        assertEquals(1f, a[corner - 2]);
        assertEquals(0.5f, a[corner - 4], 1e-6);
    }

    @Test
    @DisplayName("an empty texture has no outline")
    void empty() {
        for (float alpha : OutlineGlow.alphas(new boolean[16 * 16], 16, 1)) assertEquals(0f, alpha);
    }
}
