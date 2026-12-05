package games.brennan.dungeontrain.client.constellation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The per-frame crumble must pick exactly the cells the old per-cell maths did: the skips round the
 * edge waves, the waves' per-frame parts and the label grid change the speed, never the shape.
 */
class ConstellationCrumbleCellsTest {

    private static final float[] CORES = {0.72f, 1.0f, 1.6f, 2.4f};
    private static final double[] TIMES = {0, 37.5, 1234.5, 1500, 2777.25, 9001};

    @Test
    void fastCellsMatchTheOldMathsEverywhere() {
        int checked = 0;
        for (float core : CORES) {
            for (double t : TIMES) {
                ConstellationCrumble.Arm[] arms = ConstellationCrumble.arms(core, t);
                ConstellationCrumble.Shape shape = ConstellationCrumble.shape(core, arms, t);
                int n = (int) Math.ceil(ConstellationCrumble.extent(core) / ConstellationCrumble.CELL) + 1;
                for (int i = -n; i < n; i++) {
                    for (int j = -n; j < n; j++) {
                        assertEquals(OldCrumble.on(i, j, core, arms, t), ConstellationCrumble.on(i, j, shape),
                            "cell " + i + "," + j + " core " + core + " t " + t);
                        checked++;
                    }
                }
            }
        }
        assertEquals(true, checked > 100_000, "checked " + checked);
    }

    @Test
    void wavesMatchTheOldSumExactly() {
        for (double t : TIMES) {
            for (float a = -3.14f; a < 3.14f; a += 0.013f) {
                assertEquals(OldCrumble.wave(a, t), ConstellationCrumble.wave(a, t), 0f);
            }
        }
    }

    @Test
    void labelGridMatchesTheDiscTestOnEveryCell() {
        float cell = ConstellationCrumble.CELL;
        List<float[]> discs = List.of(new float[] {0.31f, -0.52f, 0.11f}, new float[] {-0.9f, 0.4f, 0.2f},
            new float[] {1.95f, 1.95f, 0.3f}, new float[] {0f, 0f, 0.035f});
        int n = 34;
        boolean[][] grid = ConstellationCrumbleCells.labelGrid(discs, n, cell);
        for (int i = -n; i < n; i++) {
            for (int j = -n; j < n; j++) {
                boolean expected = ConstellationSky.inAny(discs, i * cell + cell / 2f, j * cell + cell / 2f);
                assertEquals(expected, grid[i + n][j + n], "cell " + i + "," + j);
            }
        }
    }

    /**
     * The crack's test now runs last, and only near enough the middle to open: every cell must come out
     * night exactly when the old order (crack first, then the shrunk edge, then the shape) said so, at
     * every stage of the opening, shrunk or not, under labels or not, for a small core and a train's.
     */
    @Test
    void crackTestLastPicksTheSameCellsAsBefore() {
        float[] ps = {0f, 0.01f, 0.1f, 0.25f, 0.4f, 0.45f, 0.5f, 0.6f, 0.75f, 0.9f, 0.97f, 0.999f, 1f};
        float[] shrunks = {-1f, 0.2f, 0.6f, 1.1f, 2.5f};
        int[] seeds = {0x5eed + 7919, 0x5eed + 7919 * 2, 0x5eed + 7919 * 17, 1234};
        List<float[]> discs = List.of(new float[] {0.31f, -0.52f, 0.11f}, new float[] {-0.9f, 0.4f, 0.2f},
            new float[] {1.95f, 1.95f, 0.3f}, new float[] {2.6f, -0.2f, 0.25f});
        long checked = 0, night = 0;
        for (float core : new float[] {1.0f, 1.6f, 3.2f}) {
            ConstellationCrumble.Shape shape = ConstellationCrumble.shape(core, 1500.0);
            int n = (int) Math.ceil(Math.max(ConstellationCrumble.extent(core), 2.3f) / ConstellationCrumble.CELL);
            boolean[][] labels = ConstellationCrumbleCells.labelGrid(discs, n, ConstellationCrumble.CELL);
            for (int seed : seeds) {
                float[][][] branches = ConstellationCrack.branches(seed);
                for (float p : ps) {
                    for (float shrunk : shrunks) {
                        for (int i = -n; i < n; i++) {
                            for (int j = -n; j < n; j++) {
                                boolean label = labels[i + n][j + n];
                                boolean expected = oldNight(i, j, label, shape, shrunk, p, branches, seed);
                                assertEquals(expected, ConstellationCrumbleCells.night(i, j, label, shape, shrunk, p, branches, seed),
                                    "cell " + i + "," + j + " p " + p + " shrunk " + shrunk + " seed " + seed + " core " + core);
                                if (expected) night++;
                                checked++;
                            }
                        }
                    }
                }
            }
        }
        assertEquals(true, checked > 1_000_000 && night > 10_000, "checked " + checked + " night " + night);
        // No crack (the window block's sky): the shape alone.
        ConstellationCrumble.Shape shape = ConstellationCrumble.shape(1f, 1500.0);
        for (int i = -30; i < 30; i++) {
            for (int j = -30; j < 30; j++) {
                assertEquals(ConstellationCrumble.on(i, j, shape),
                    ConstellationCrumbleCells.night(i, j, false, shape, -1f, 1f, null, 0));
            }
        }
    }

    /** The cell loop's tests in the order they ran before: the crack's first. The reference. */
    private static boolean oldNight(int i, int j, boolean label, ConstellationCrumble.Shape shape, float shrunk,
                                    float p, float[][][] branches, int seed) {
        if (branches != null && p < 1f && ConstellationCrack.at(i, j, p, branches, seed) != ConstellationCrack.OPEN) return false;
        if (shrunk >= 0f && ConstellationCrack.pastShrunkEdge(i, j, shrunk, seed)) return false;
        return label || ConstellationCrumble.on(i, j, shape);
    }

    /** The crumble's per-cell maths as it was before the per-frame shape: the reference. */
    private static final class OldCrumble {
        private static final double[][] WAVES = {
            {2, 0.040, 17, 23, 0.3}, {3, 0.050, 23, 37, 1.1}, {4, 0.030, 29, 19, 2.0},
            {5, 0.035, 31, 43, 2.7}, {7, 0.025, 13, 29, 0.6}, {9, 0.018, 11, 53, 1.9},
        };

        static boolean on(int i, int j, float core, ConstellationCrumble.Arm[] arms, double seconds) {
            float t = raw(i, j, core, arms, seconds);
            if (t >= 1f) return true;
            if (t <= 0f) return false;
            return raw(i + 1, j, core, arms, seconds) > 0f || raw(i - 1, j, core, arms, seconds) > 0f
                || raw(i, j + 1, core, arms, seconds) > 0f || raw(i, j - 1, core, arms, seconds) > 0f;
        }

        static float raw(int i, int j, float core, ConstellationCrumble.Arm[] arms, double seconds) {
            float cell = ConstellationCrumble.CELL;
            float x = (i + 0.5f) * cell, y = (j + 0.5f) * cell;
            float r = (float) Math.sqrt(x * x + y * y);
            float edge = core + wave((float) Math.atan2(y, x), seconds);
            float in = ConstellationCrumble.RIM_IN, out = ConstellationCrumble.RIM_OUT;
            if (r < edge - in) return 1f;
            if (r < edge + out) {
                float keep = 1f - (r - edge + in) / (in + out);
                if (ConstellationCrumble.hash(i, j, 0) < keep) return 0.5f;
            }
            float arm = ConstellationCrumble.armAt(x, y, arms);
            if (arm > 0f && ConstellationCrumble.hash(i, j, 1) < 0.55f + 0.45f * arm) return 0.5f;
            return 0f;
        }

        static float wave(float angle, double seconds) {
            double w = 0;
            for (double[] v : WAVES) {
                double f = v[0], size = v[1], drift = v[2], grow = v[3], phase = v[4];
                double amp = size * (0.35 + 0.65 * (0.5 + 0.5 * Math.sin(seconds / grow + phase * 2.3)));
                double way = ((int) f) % 2 == 1 ? 1 : -1;
                w += amp * Math.sin(f * angle + seconds / drift * way + phase + 0.8 * Math.sin(seconds / (drift * 1.7) + phase));
            }
            return (float) (w * ConstellationCrumble.WAVE_SCALE);
        }
    }

    @org.junit.jupiter.api.Test
    void distanceToNightIsZeroInsideAndToTheNearestCellOutside() {
        float cell = ConstellationCrumble.CELL;
        // night: cell (0, 0) on the picture, cell (2, 0) off it
        ConstellationCrumbleCells c = new ConstellationCrumbleCells(0L, 0f, true, 4, new int[] {0, 0}, new int[] {2, 0},
            new float[0], new float[0], new float[0], 1f, null, 0.0, ConstellationCrack.Flow.STILL, 0f);
        org.junit.jupiter.api.Assertions.assertEquals(0f, c.distanceToNight(cell / 2f, cell / 2f));
        org.junit.jupiter.api.Assertions.assertEquals(0f, c.distanceToNight(2.5f * cell, cell / 2f));
        org.junit.jupiter.api.Assertions.assertEquals(cell, c.distanceToNight(-cell, cell / 2f), 1e-6);
        org.junit.jupiter.api.Assertions.assertEquals(0.5f, c.distanceToNight(cell / 2f, cell + 0.5f), 1e-6);
        ConstellationCrumbleCells none = new ConstellationCrumbleCells(0L, 0f, true, 4, new int[0], new int[0],
            new float[0], new float[0], new float[0], 1f, null, 0.0, ConstellationCrack.Flow.STILL, 0f);
        org.junit.jupiter.api.Assertions.assertEquals(Float.MAX_VALUE, none.distanceToNight(0f, 0f));
    }
}
