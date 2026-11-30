package games.brennan.dungeontrain.client.constellation;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StarPaddingTest {

    @Test
    void paddingReachesThreeTimesTheStarWithNoWideGap() {
        List<float[]> out = new ArrayList<>();
        StarPadding.around(10f, 20f, 3f, out);
        double far = out.stream().mapToDouble(p -> Math.hypot(p[0] - 10f, p[1] - 20f)).max().orElse(0);
        assertEquals(9.0, far, 1e-4);
        // a ring at twice the size too, so no ring gap is wider than the star itself
        assertTrue(out.stream().anyMatch(p -> Math.abs(Math.hypot(p[0] - 10f, p[1] - 20f) - 6.0) < 1e-4));
    }

    @Test
    void discIsFilledToItsEdgeAndNoFurther() {
        List<float[]> out = new ArrayList<>();
        StarPadding.disc(0f, 0f, 40f, 4f, out);
        double far = out.stream().mapToDouble(p -> Math.hypot(p[0], p[1])).max().orElse(0);
        assertEquals(40.0, far, 1e-3);
        // no point of the disc is further than a step from a sample
        for (float x = -38; x <= 38; x += 7) {
            for (float y = -38; y <= 38; y += 7) {
                if (Math.hypot(x, y) > 40) continue;
                final float fx = x, fy = y;
                double nearest = out.stream().mapToDouble(p -> Math.hypot(p[0] - fx, p[1] - fy)).min().orElse(99);
                assertTrue(nearest <= 5.0, "gap at " + x + "," + y + ": " + nearest);
            }
        }
    }

    @Test
    void boxCoversALabelAndItsPaddingAndNoFurther() {
        List<float[]> out = new ArrayList<>();
        StarPadding.box(10f, 20f, 60f, 26f, 2f, 4f, out);
        double minX = out.stream().mapToDouble(p -> p[0]).min().orElse(0);
        double maxX = out.stream().mapToDouble(p -> p[0]).max().orElse(0);
        double minY = out.stream().mapToDouble(p -> p[1]).min().orElse(0);
        double maxY = out.stream().mapToDouble(p -> p[1]).max().orElse(0);
        assertEquals(8.0, minX, 1e-4);
        assertEquals(62.0, maxX, 1e-4);
        assertEquals(18.0, minY, 1e-4);
        assertEquals(28.0, maxY, 1e-4);
        // every point of the grown box is within a spacing of a sample
        for (float x = 8; x <= 62; x += 1.3f) {
            for (float y = 18; y <= 28; y += 1.1f) {
                final float fx = x, fy = y;
                double near = out.stream().mapToDouble(p -> Math.hypot(p[0] - fx, p[1] - fy)).min().orElse(99);
                assertTrue(near <= 4.0, "gap at " + x + "," + y);
            }
        }
    }

    @Test
    void emptyBoxStillGetsItsPadding() {
        List<float[]> out = new ArrayList<>();
        StarPadding.box(5f, 5f, 5f, 5f, 0f, 4f, out);
        assertTrue(!out.isEmpty());
        for (float[] p : out) {
            assertEquals(5.0, p[0], 1e-4);
            assertEquals(5.0, p[1], 1e-4);
        }
    }

    @Test
    void labelDiscsCoverTheWholeGrownLabel() {
        List<float[]> out = new ArrayList<>();
        StarPadding.labelDiscs(10f, 20f, 70f, 26f, 2f, out);
        assertTrue(out.size() > 1);
        for (float x = 8f; x <= 72f; x += 0.5f) {
            for (float y = 18f; y <= 28f; y += 0.5f) {
                final float fx = x, fy = y;
                boolean in = out.stream().anyMatch(d -> Math.hypot(d[0] - fx, d[1] - fy) <= d[2] + 1e-3);
                assertTrue(in, "uncovered at " + x + "," + y);
            }
        }
    }

    @Test
    void shortLabelGetsOneDiscReachingItsCorners() {
        List<float[]> out = new ArrayList<>();
        StarPadding.labelDiscs(0f, 0f, 2f, 6f, 1f, out);
        assertEquals(1, out.size());
        float[] d = out.get(0);
        for (float[] c : new float[][] {{-1f, -1f}, {3f, -1f}, {3f, 7f}, {-1f, 7f}}) {
            assertTrue(Math.hypot(d[0] - c[0], d[1] - c[1]) <= d[2]);
        }
    }

}
