package games.brennan.dungeontrain.trader.broker;

/**
 * Turns a pixel of the vanilla wandering trader's texture into the broker's, as Brennan approved it:
 * the robe's blue becomes the broker's {@link BrokerIdentity.Coat coat} colour, the hood's blue
 * becomes purple-black, and every gold pixel (robe trim and the frame round the face) becomes white.
 * Anything else, the face, hands and boots, is left alone.
 *
 * <p>Pure so it can be tested without a client. The client applies it to the player's own copy of the
 * vanilla texture when resources load, so DT ships no Mojang pixels.</p>
 */
public final class BrokerRecolour {

    /** Texture rows above this hold the head and the hood (hat layer); the hood's shadow lies on the head. */
    private static final int HEAD_ROWS = 18;

    private static final float HOOD_HUE = 270f / 360f;
    private static final float HOOD_LIGHTNESS = 0.42f;

    private BrokerRecolour() {}

    /** The broker's colour for the vanilla pixel {@code argb} at texture {@code (x, y)}. */
    public static int recolour(int argb, int x, int y, BrokerIdentity.Coat coat) {
        int a = argb >>> 24;
        if (a == 0) return argb;
        float[] hls = toHls((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF);
        float h = hls[0], l = hls[1], s = hls[2];
        if (isBlue(h, s)) {
            return y < HEAD_ROWS
                ? fromHls(a, HOOD_HUE, l * HOOD_LIGHTNESS, s)
                : fromHls(a, coat.hueDegrees / 360f, l * coat.lightness, s * coat.saturation);
        }
        if (isGold(h, l, s)) {
            return fromHls(a, 0f, Math.min(0.97f, 0.55f + l * 0.5f), 0f);
        }
        return argb;
    }

    /** The vanilla robe and hood blue. */
    static boolean isBlue(float h, float s) {
        return h > 0.52f && h < 0.70f && s > 0.15f;
    }

    /** The vanilla trim and face-frame gold. */
    static boolean isGold(float h, float l, float s) {
        return h > 0.06f && h < 0.17f && s > 0.45f && l > 0.35f;
    }

    /** {@code [hue, lightness, saturation]} in 0..1, as Python's {@code colorsys.rgb_to_hls}. */
    static float[] toHls(int ri, int gi, int bi) {
        float r = ri / 255f, g = gi / 255f, b = bi / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2f;
        if (max == min) return new float[] {0f, l, 0f};
        float d = max - min;
        float s = l <= 0.5f ? d / (max + min) : d / (2f - max - min);
        float rc = (max - r) / d, gc = (max - g) / d, bc = (max - b) / d;
        float h;
        if (r == max) h = bc - gc;
        else if (g == max) h = 2f + rc - bc;
        else h = 4f + gc - rc;
        h = (h / 6f) % 1f;
        if (h < 0) h += 1f;
        return new float[] {h, l, s};
    }

    static int fromHls(int alpha, float h, float l, float s) {
        l = clamp(l);
        s = clamp(s);
        float r, g, b;
        if (s == 0f) {
            r = g = b = l;
        } else {
            float m2 = l <= 0.5f ? l * (1f + s) : l + s - l * s;
            float m1 = 2f * l - m2;
            r = channel(m1, m2, h + 1f / 3f);
            g = channel(m1, m2, h);
            b = channel(m1, m2, h - 1f / 3f);
        }
        return alpha << 24 | to255(r) << 16 | to255(g) << 8 | to255(b);
    }

    private static float channel(float m1, float m2, float hue) {
        hue = hue % 1f;
        if (hue < 0) hue += 1f;
        if (hue < 1f / 6f) return m1 + (m2 - m1) * hue * 6f;
        if (hue < 0.5f) return m2;
        if (hue < 2f / 3f) return m1 + (m2 - m1) * (2f / 3f - hue) * 6f;
        return m1;
    }

    private static float clamp(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static int to255(float v) {
        return Math.max(0, Math.min(255, (int) (v * 255f)));
    }
}
