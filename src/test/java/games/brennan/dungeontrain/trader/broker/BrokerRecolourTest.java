package games.brennan.dungeontrain.trader.broker;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link BrokerRecolour}: the approved look, on pixels sampled from the vanilla trader's palette. */
final class BrokerRecolourTest {

    private static final int ROBE_BLUE = 0xFF2C4561;
    private static final int GOLD = 0xFFCC8E3A;
    private static final int SKIN = 0xFFB07A5A;

    private static float[] hls(int argb) {
        return BrokerRecolour.toHls((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF);
    }

    @Test
    @DisplayName("the robe's blue takes each coat's own hue (charcoal goes grey)")
    void robe() {
        for (BrokerIdentity.Coat coat : BrokerIdentity.Coat.values()) {
            float[] c = hls(BrokerRecolour.recolour(ROBE_BLUE, 10, 50, coat));
            if (coat.saturation == 0f) {
                assertEquals(0f, c[2], 0.01f, coat + " saturation");
                continue;
            }
            float want = coat.hueDegrees / 360f;
            float diff = Math.abs(c[0] - want);
            assertTrue(Math.min(diff, 1f - diff) < 0.02f, coat + " hue " + c[0] + " want " + want);
        }
        float[] navy = hls(BrokerRecolour.recolour(ROBE_BLUE, 10, 50, BrokerIdentity.Coat.NAVY));
        assertTrue(navy[1] < hls(ROBE_BLUE)[1], "navy is darker than vanilla");
    }

    @Test
    @DisplayName("the hood's blue turns dark purple, whatever the coat")
    void hood() {
        int out = BrokerRecolour.recolour(ROBE_BLUE, 40, 12, BrokerIdentity.Coat.MUSTARD);
        float[] c = hls(out);
        assertEquals(270f / 360f, c[0], 0.03f);
        assertTrue(c[1] < 0.15f, "hood lightness " + c[1]);
    }

    @Test
    @DisplayName("gold trim and the face frame turn white")
    void gold() {
        for (int[] xy : new int[][] {{6, 50}, {40, 14}}) {
            float[] c = hls(BrokerRecolour.recolour(GOLD, xy[0], xy[1], BrokerIdentity.Coat.NAVY));
            assertEquals(0f, c[2], 0.01f);
            assertTrue(c[1] > 0.7f, "white lightness " + c[1]);
        }
    }

    @Test
    @DisplayName("skin and transparent pixels are untouched")
    void untouched() {
        assertEquals(SKIN, BrokerRecolour.recolour(SKIN, 9, 14, BrokerIdentity.Coat.TEAL));
        assertEquals(0, BrokerRecolour.recolour(0, 9, 14, BrokerIdentity.Coat.TEAL));
    }

    @Test
    @DisplayName("HLS round trip matches the colour it started from")
    void roundTrip() {
        for (int argb : new int[] {ROBE_BLUE, GOLD, SKIN, 0xFF808080}) {
            float[] c = hls(argb);
            int back = BrokerRecolour.fromHls(0xFF, c[0], c[1], c[2]);
            for (int shift : new int[] {16, 8, 0}) {
                assertEquals((argb >> shift) & 0xFF, (back >> shift) & 0xFF, 2);
            }
        }
    }
}
