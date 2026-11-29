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
    void glowFadesOnlyOnceFullyOpen() {
        assertEquals(1f, ConstellationCrack.glow(0.5f));
        assertEquals(1f, ConstellationCrack.glow(ConstellationCrack.OPEN_SECONDS));
        assertEquals(0f, ConstellationCrack.glow(ConstellationCrack.endSeconds()), 1e-6);
    }

    @Test
    void speedScalesTheOpening() {
        ConstellationCrack.Opening o = new ConstellationCrack.Opening();
        o.advance(0f, false, false);
        ConstellationCrack.setSpeed(2f);
        try {
            o.advance(0.5f, true, true);
            assertEquals(0.5f, o.progress(), 1e-5);
        } finally {
            ConstellationCrack.setSpeed(1f);
        }
    }

    @Test
    void openingPlaysOnceFromClosedAndSkipsWhenSteppingOut() {
        ConstellationCrack.Opening o = new ConstellationCrack.Opening();
        o.advance(0f, false, false);
        assertTrue(o.active());
        o.advance(1f, true, true);
        assertEquals(0.5f, o.progress(), 1e-5);
        o.advance(0.1f, true, false);
        assertFalse(o.active());
        o.advance(0.1f, true, true);
        assertFalse(o.active());
        o.advance(0f, false, false);
        assertTrue(o.active());
        assertEquals(0f, o.progress());
    }

    @Test
    void edgeBitsSitOnTheSkySideOfTheNightEdgeOnly() {
        int n = 10;
        float cell = ConstellationCrumble.CELL;
        boolean[][] night = new boolean[2 * n][2 * n];
        for (int i = 0; i < 2 * n; i++) for (int j = 0; j < 2 * n; j++) night[i][j] = Math.hypot(i - n + 0.5, j - n + 0.5) < 5;
        List<float[]> bits = ConstellationCrack.edgePoints(night, n, cell, SEED);
        assertFalse(bits.isEmpty());
        for (float[] b : bits) {
            int ci = (int) Math.floor(b[0] / cell) + n, cj = (int) Math.floor(b[1] / cell) + n;
            assertFalse(night[ci][cj], "a bit inside the night");
            double r = Math.hypot(b[0], b[1]) / cell;
            assertTrue(r > 4 && r < 7.5, "a bit off the edge at " + r);
        }
    }

    @Test
    void everySkyCellTouchingTheNightIsCoveredOnItsNightSide() {
        int n = 10;
        float cell = ConstellationCrumble.CELL;
        boolean[][] night = new boolean[2 * n][2 * n];
        for (int i = 0; i < 2 * n; i++) for (int j = 0; j < 2 * n; j++) night[i][j] = Math.hypot(i - n + 0.5, j - n + 0.3) < 5.5;
        java.util.Set<String> lit = new java.util.HashSet<>();
        for (float[] b : ConstellationCrack.edgePoints(night, n, cell, SEED)) {
            lit.add((int) Math.floor(b[0] / (cell / 2)) + "," + (int) Math.floor(b[1] / (cell / 2)));
        }
        // every half-cell square of sky sharing an edge or corner with a night cell carries a bit
        for (int ci = 0; ci < 2 * n; ci++) {
            for (int cj = 0; cj < 2 * n; cj++) {
                if (night[ci][cj]) continue;
                for (int a = 0; a < 2; a++) for (int b = 0; b < 2; b++) {
                    int fi = 2 * (ci - n) + a, fj = 2 * (cj - n) + b;
                    boolean touches = false;
                    for (int di = -1; di <= 1; di++) for (int dj = -1; dj <= 1; dj++) {
                        int gi = fi + di, gj = fj + dj;
                        int ni = Math.floorDiv(gi, 2) + n, nj = Math.floorDiv(gj, 2) + n;
                        if (ni >= 0 && nj >= 0 && ni < 2 * n && nj < 2 * n && night[ni][nj]) touches = true;
                    }
                    if (!touches) continue;
                    assertTrue(lit.contains(fi + "," + fj), "sky touches night at half-cell " + fi + "," + fj);
                }
            }
        }
    }
}
