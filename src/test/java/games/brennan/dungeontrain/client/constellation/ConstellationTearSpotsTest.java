package games.brennan.dungeontrain.client.constellation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The tear's cached spots give exactly the sparks the per-frame work-out gave; the patch matrix lands on the patch. */
class ConstellationTearSpotsTest {

    private static boolean[][] blob(int n, double radius, int seed) {
        boolean[][] night = new boolean[2 * n][2 * n];
        java.util.Random r = new java.util.Random(seed);
        for (int i = 0; i < 2 * n; i++) {
            for (int j = 0; j < 2 * n; j++) {
                night[i][j] = Math.hypot(i - n + 0.5, j - n + 0.3) < radius + r.nextDouble() * 2.0 - 1.0;
            }
        }
        return night;
    }

    @Test
    void sparksMatchThePerFrameWorkOutExactly() {
        float cell = ConstellationCrumble.CELL;
        int checked = 0;
        for (int g = 0; g < 4; g++) {
            int n = 8 + 3 * g, seed = 77 + g;
            boolean[][] night = blob(n, n * 0.6, g);
            for (ConstellationCrack.Flow how : ConstellationCrack.Flow.values()) {
                for (double t : new double[] {0.0, 0.31, 1.0, 1.02, 7.77, 123.456, 3599.9}) {
                    List<float[]> want = referenceSparks(night, n, cell, seed, t, how);
                    List<float[]> got = ConstellationCrack.sparks(night, n, cell, seed, t, how);
                    assertEquals(want.size(), got.size(), "spark count, grid " + g + " " + how + " t=" + t);
                    for (int k = 0; k < want.size(); k++) assertArrayEquals(want.get(k), got.get(k), 0f);
                    checked += want.size();
                }
            }
            // the line, flattened, is the same rectangles
            List<float[]> rects = ConstellationCrack.line(night, n, cell);
            ConstellationTearSpots spots = ConstellationTearSpots.of(night, n, cell, seed);
            float[] flat = spots.line();
            assertEquals(rects.size() * 4, spots.lineLength());
            for (int r = 0; r < rects.size(); r++) {
                for (int c = 0; c < 4; c++) assertEquals(rects.get(r)[c], flat[r * 4 + c], 0f);
            }
        }
        assertEquals(true, checked > 1000, "enough sparks compared: " + checked);
    }

    @Test
    void spotsAreKeptWhileTheGridStaysTheSame() {
        float cell = ConstellationCrumble.CELL;
        boolean[][] a = blob(10, 6, 1), b = blob(10, 6, 1), c = blob(10, 6, 2);
        int built = ConstellationTearSpots.of(a, 10, cell, 5).builds();
        assertEquals(built, ConstellationTearSpots.of(b, 10, cell, 5).builds(), "same grid: kept");
        assertEquals(built + 1, ConstellationTearSpots.of(c, 10, cell, 5).builds(), "new grid: worked out again");
        assertEquals(built + 2, ConstellationTearSpots.of(c, 10, cell, 6).builds(), "new seed: worked out again");
    }

    @Test
    void patchMatrixPutsThePlaneOnThePatch() {
        ConstellationGeometry.aimAt(37f, 20f);
        Matrix4f m = ConstellationGeometry.patchMatrix(new Matrix4f());
        for (float[] at : new float[][] {{0f, 0f}, {0.5f, -0.25f}, {-1f, 1f}, {0.03f, 0.9f}}) {
            Vector3f want = ConstellationGeometry.point(at[0], at[1]);
            Vector3f got = m.transformPosition(new Vector3f(at[0], at[1], 0f));
            assertEquals(want.x, got.x, 1e-4f);
            assertEquals(want.y, got.y, 1e-4f);
            assertEquals(want.z, got.z, 1e-4f);
        }
    }

    /** The spark work-out as it was before the spots were cached, kept as the reference. */
    static List<float[]> referenceSparks(boolean[][] night, int n, float cell, int seed, double time, ConstellationCrack.Flow how) {
        float[] near = new float[2];
        List<float[]> out = new ArrayList<>();
        int size = night.length;
        float step = cell / ConstellationCrack.SUB, middle = ConstellationCrack.LINE / 2f;
        for (int ci = 0; ci < size; ci++) {
            for (int cj = 0; cj < size; cj++) {
                boolean me = night[ci][cj];
                if (!ConstellationCrack.onEdge(night, ci, cj)) continue;
                for (int a = 0; a < ConstellationCrack.SUB; a++) {
                    for (int b = 0; b < ConstellationCrack.SUB; b++) {
                        int fi = ConstellationCrack.SUB * (ci - n) + a, fj = ConstellationCrack.SUB * (cj - n) + b;
                        float x = (fi + 0.5f) * step, y = (fj + 0.5f) * step;
                        // From the night's edge: + out into the sky, - in over the night.
                        float d = ConstellationCrack.distanceTo(night, ci, cj, n, cell, x, y, !me, near);
                        float edge = me ? -d : d;
                        float f = Math.abs(edge - middle) / ConstellationCrack.SPREAD;
                        if (f > 1f) continue;
                        float keep = Math.max(ConstellationCrack.SPARSEST, 1f - f * f);
                        if (how != ConstellationCrack.Flow.STILL) {
                            double trip = time * ConstellationCrack.FLOW_RATE + ConstellationCrack.hash(fi, fj, seed + 41);
                            int k = (int) Math.floor(trip);
                            float u = (float) (trip - k);
                            if (ConstellationCrack.hash(fi, fj, seed + 151 * k) >= keep) continue;
                            // Out of the night, toward the sky.
                            float nx = me ? near[0] - x : x - near[0], ny = me ? near[1] - y : y - near[1];
                            float len = (float) Math.hypot(nx, ny);
                            if (len < 1e-6f) {
                                nx = x;
                                ny = y;
                                len = Math.max(1e-6f, (float) Math.hypot(x, y));
                            }
                            float off = (how == ConstellationCrack.Flow.OUTWARD ? 1f : -1f) * (u - 0.5f) * ConstellationCrack.TRAVEL;
                            float jx = (ConstellationCrack.hash(fi, fj, seed + 151 * k + 1) - 0.5f) * 2f * ConstellationCrack.JITTER;
                            float jy = (ConstellationCrack.hash(fi, fj, seed + 151 * k + 2) - 0.5f) * 2f * ConstellationCrack.JITTER;
                            out.add(new float[] {x + nx / len * off + jx, y + ny / len * off + jy,
                                (float) Math.sin(Math.PI * u)});
                            continue;
                        }
                        int beat = (int) Math.floor(time * ConstellationCrack.TWINKLE + ConstellationCrack.hash(fi, fj, seed + 31) * 8.0);
                        if (ConstellationCrack.hash(fi, fj, seed + 131 * beat) >= keep) continue;
                        float jx = (ConstellationCrack.hash(fi, fj, seed + 131 * beat + 1) - 0.5f) * 2f * ConstellationCrack.JITTER;
                        float jy = (ConstellationCrack.hash(fi, fj, seed + 131 * beat + 2) - 0.5f) * 2f * ConstellationCrack.JITTER;
                        out.add(new float[] {x + jx, y + jy, 1f});
                    }
                }
            }
        }
        return out;
    }
}
