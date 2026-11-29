package games.brennan.dungeontrain.client.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StarShapeTest {

    @Test
    @DisplayName("ten corners, a point at the top, the bottom points at -r cos 36")
    void vertices() {
        double[] v = StarShape.vertices(10);
        assertEquals(20, v.length);
        assertEquals(0, v[0], 1e-9);
        assertEquals(10, v[1], 1e-9);
        double low = Double.MAX_VALUE;
        for (int i = 1; i < v.length; i += 2) low = Math.min(low, v[i]);
        assertEquals(StarShape.bottom(10), low, 1e-9);
    }

    @Test
    @DisplayName("a line through the middle crosses once; one through the legs crosses twice")
    void spans() {
        double[] v = StarShape.vertices(10);
        double[] mid = StarShape.spans(v, 0);
        assertEquals(2, mid.length);
        assertTrue(mid[0] < 0 && mid[1] > 0);
        assertEquals(4, StarShape.spans(v, -6).length, "between the two bottom points");
        assertEquals(0, StarShape.spans(v, 11).length);
    }
}
