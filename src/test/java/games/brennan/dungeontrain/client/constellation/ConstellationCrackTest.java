package games.brennan.dungeontrain.client.constellation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConstellationCrackTest {

    private static final int SEED = 1234;
    private static final float[][][] BRANCHES = ConstellationCrack.branches(SEED);

    private static int count(float p, int kind) {
        int n = 40, c = 0;
        for (int i = -n; i < n; i++) for (int j = -n; j < n; j++) if (ConstellationCrack.at(i, j, p, BRANCHES, SEED) == kind) c++;
        return c;
    }

    @Test
    void closedShowsNothingAndFullyOpenShowsEverything() {
        assertEquals(0, count(0f, ConstellationCrack.OPEN));
        assertEquals(0, count(0f, ConstellationCrack.GLOW));
        assertEquals(0, count(1f, ConstellationCrack.SKY));
    }

    @Test
    void cracksGlowWhileSpreadingAndTheOpeningGrows() {
        assertTrue(count(0.3f, ConstellationCrack.GLOW) > 0);
        assertTrue(count(0.8f, ConstellationCrack.OPEN) > count(0.4f, ConstellationCrack.OPEN));
    }

    @Test
    void pictureComesInAfterTheCracks() {
        assertEquals(0f, ConstellationCrack.reveal(0.5f));
        assertEquals(1f, ConstellationCrack.reveal(1f));
    }

    @Test
    void tearDimsToHalfOnceOpenAndStays() {
        assertEquals(1f, ConstellationCrack.glow(0.5f));
        assertEquals(1f, ConstellationCrack.glow(ConstellationCrack.OPEN_SECONDS));
        assertEquals(ConstellationCrack.HELD, ConstellationCrack.glow(ConstellationCrack.endSeconds()), 1e-6);
        assertEquals(0.7f, ConstellationCrack.HELD);
    }

    @Test
    void speedScalesTheOpening() {
        ConstellationCrack.Opening o = new ConstellationCrack.Opening();
        ConstellationCrack.setSpeed(2f);
        try {
            o.advance(0.5f, true);
            assertEquals(0.5f, o.progress(), 1e-5);
        } finally {
            ConstellationCrack.setSpeed(1f);
        }
    }

    @Test
    void openingRunsForwardInsideAndBackwardOutside() {
        ConstellationCrack.Opening o = new ConstellationCrack.Opening();
        assertFalse(o.shown());
        o.advance(1f, true);
        assertEquals(0.5f, o.progress(), 1e-5);
        int seed = o.seed();
        o.advance(10f, true);
        assertEquals(ConstellationCrack.endSeconds(), o.seconds(), 1e-5);
        o.advance(1f, false);
        assertTrue(o.shown());
        assertEquals(ConstellationCrack.endSeconds() - ConstellationCrack.CLOSE_RATE, o.seconds(), 1e-5);
        o.advance(1f, true);
        assertEquals(seed, o.seed(), "stepping back in mid-close keeps the same cracks");
        o.advance(10f, false);
        assertFalse(o.shown());
        o.advance(0.1f, true);
        assertTrue(o.seed() != seed, "a fresh opening gets new cracks");
    }

    private static boolean[][] disc(int n, double radius) {
        boolean[][] night = new boolean[2 * n][2 * n];
        for (int i = 0; i < 2 * n; i++) for (int j = 0; j < 2 * n; j++) night[i][j] = Math.hypot(i - n + 0.5, j - n + 0.3) < radius;
        return night;
    }

    @Test
    void sparksStraddleTheLineAndStayCloseToIt() {
        int n = 10;
        float cell = ConstellationCrumble.CELL;
        boolean[][] night = disc(n, 5);
        float reach = ConstellationCrack.LINE / 2f + ConstellationCrack.SPREAD + ConstellationCrack.JITTER * 1.5f;
        int over = 0, outside = 0;
        for (double t = 0; t < 2; t += 0.1) {
            for (float[] b : ConstellationCrack.sparks(night, n, cell, SEED, t)) {
                int ci = (int) Math.floor(b[0] / cell) + n, cj = (int) Math.floor(b[1] / cell) + n;
                if (night[ci][cj]) over++; else outside++;
                // near some edge between a night cell and a sky cell
                boolean near = false;
                for (int di = -1; di <= 1 && !near; di++) for (int dj = -1; dj <= 1; dj++) {
                    int a = ci + di, c = cj + dj;
                    boolean other = a >= 0 && c >= 0 && a < 2 * n && c < 2 * n && night[a][c];
                    if (other != night[ci][cj]) { near = true; break; }
                }
                assertTrue(near, "a spark away from the edge");
            }
        }
        assertTrue(over > 0, "some sparks over the night");
        assertTrue(outside > 0, "some sparks over the sky");
        assertTrue(reach < cell, "the band stays within a cell of the line");
    }

    @Test
    void sparksAreDenseAndNeverStandStill() {
        int n = 10;
        float cell = ConstellationCrumble.CELL;
        boolean[][] night = disc(n, 5);
        List<float[]> a = ConstellationCrack.sparks(night, n, cell, SEED, 0.0);
        List<float[]> b = ConstellationCrack.sparks(night, n, cell, SEED, 0.5);
        assertTrue(a.size() > 150, "a thick band: " + a.size());
        java.util.Set<String> was = new java.util.HashSet<>();
        for (float[] p : a) was.add(p[0] + "," + p[1]);
        int same = 0;
        for (float[] p : b) if (was.contains(p[0] + "," + p[1])) same++;
        assertTrue(same < b.size() / 2, "most sparks moved or changed in half a second");
    }

    @Test
    void lineRunsAlongEverySideOfNightFacingSkyAndStaysOutOfTheNight() {
        int n = 10;
        float cell = ConstellationCrumble.CELL;
        boolean[][] night = disc(n, 5.5);
        int exposed = 0;
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int i = 0; i < 2 * n; i++) for (int j = 0; j < 2 * n; j++) {
            if (!night[i][j]) continue;
            for (int[] d : around) {
                int a = i + d[0], b = j + d[1];
                if (a < 0 || b < 0 || a >= 2 * n || b >= 2 * n || !night[a][b]) exposed++;
            }
        }
        List<float[]> line = ConstellationCrack.line(night, n, cell);
        assertEquals(exposed, line.size());
        for (float[] r : line) {
            assertTrue(Math.min(r[2] - r[0], r[3] - r[1]) <= ConstellationCrack.LINE + 1e-6f, "the line is thin");
            float mx = (r[0] + r[2]) / 2f, my = (r[1] + r[3]) / 2f;
            int ci = (int) Math.floor(mx / cell) + n, cj = (int) Math.floor(my / cell) + n;
            assertFalse(night[ci][cj], "a line strip inside the night");
        }
    }

    @Test
    void movingSparksTravelAcrossTheLineTheChosenWay() {
        int n = 10;
        float cell = ConstellationCrumble.CELL;
        boolean[][] night = disc(n, 5);
        for (ConstellationCrack.Flow how : new ConstellationCrack.Flow[] {ConstellationCrack.Flow.INWARD, ConstellationCrack.Flow.OUTWARD}) {
            double out = 0, in = 0;
            // Same spot, a moment apart within one trip: radius grows going out, shrinks going in.
            for (double t = 0; t < 3; t += 0.05) {
                List<float[]> a = ConstellationCrack.sparks(night, n, cell, SEED, t, how);
                for (float[] p : a) {
                    assertTrue(p[2] >= 0f && p[2] <= 1f, "alpha in range");
                }
            }
            List<float[]> a = ConstellationCrack.sparks(night, n, cell, SEED, 1.00, how);
            List<float[]> b = ConstellationCrack.sparks(night, n, cell, SEED, 1.02, how);
            for (int k = 0; k < Math.min(a.size(), b.size()); k++) {
                float ra = (float) Math.hypot(a.get(k)[0], a.get(k)[1]), rb = (float) Math.hypot(b.get(k)[0], b.get(k)[1]);
                if (rb > ra) out++; else if (rb < ra) in++;
            }
            if (how == ConstellationCrack.Flow.OUTWARD) assertTrue(out > in, "outward: more sparks moving out");
            else assertTrue(in > out, "inward: more sparks moving in");
        }
    }

    @org.junit.jupiter.api.Test
    void shrunkEdgeCrumblesRoundItsLimit() {
        float cell = ConstellationCrumble.CELL;
        // well inside: never cut; well outside: always cut; at the limit: some of each
        org.junit.jupiter.api.Assertions.assertFalse(ConstellationCrack.pastShrunkEdge(0, 0, 0.3f, 1));
        org.junit.jupiter.api.Assertions.assertTrue(ConstellationCrack.pastShrunkEdge(20, 0, 0.3f, 1));
        int cut = 0, kept = 0;
        int ring = Math.round(0.3f / cell);
        for (int j = -ring; j < ring; j++) {
            if (ConstellationCrack.pastShrunkEdge(ring, j, ring * cell + cell / 2f, 7)) cut++;
            else kept++;
        }
        org.junit.jupiter.api.Assertions.assertTrue(cut > 0 && kept > 0, "cut " + cut + " kept " + kept);
    }

    @org.junit.jupiter.api.Test
    void openingStartsAndResetsFullSize() {
        ConstellationCrack.Opening op = new ConstellationCrack.Opening();
        org.junit.jupiter.api.Assertions.assertEquals(1f, op.size());
        op.size(0.2f);
        org.junit.jupiter.api.Assertions.assertEquals(0.2f, op.size(), 1e-6);
        op.reset();
        org.junit.jupiter.api.Assertions.assertEquals(1f, op.size());
    }

    /** {@link ConstellationCrack#opens} is {@code at(...) == OPEN} everywhere, far cells included, at every stage. */
    @Test
    void opensMatchesAtOnEveryCellAndNothingOpensPastTheReach() {
        int n = 90;
        for (int seed : new int[] {SEED, 0x5eed + 7919, 0x5eed + 7919 * 5, -77}) {
            float[][][] branches = ConstellationCrack.branches(seed);
            for (float p = 0f; p <= 1.0001f; p += 0.02f) {
                float q = Math.min(1f, p);
                for (int i = -n; i < n; i++) {
                    for (int j = -n; j < n; j++) {
                        boolean open = ConstellationCrack.at(i, j, q, branches, seed) == ConstellationCrack.OPEN;
                        assertEquals(open, ConstellationCrack.opens(i, j, q, branches, seed), "cell " + i + "," + j + " p " + q);
                        if (open && q < 1f) {
                            float x = (i + 0.5f) * ConstellationCrumble.CELL, y = (j + 0.5f) * ConstellationCrumble.CELL;
                            assertTrue(Math.hypot(x, y) < ConstellationCrack.OPEN_REACH - 0.05f, "open too far out " + i + "," + j);
                        }
                    }
                }
            }
        }
    }
}
