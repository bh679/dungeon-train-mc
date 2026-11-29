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
    void bitsFadeAwayAfterTheSnap() {
        List<ConstellationCrack.Bit> bits = ConstellationCrack.bits(BRANCHES, SEED);
        assertFalse(bits.isEmpty());
        for (ConstellationCrack.Bit b : bits) {
            assertTrue(b.leaves() >= ConstellationCrack.SNAP * ConstellationCrack.OPEN_SECONDS);
        }
        assertEquals(1f, ConstellationCrack.fading(0f));
        assertEquals(0f, ConstellationCrack.fading(1f));
        assertTrue(ConstellationCrack.fading(0.5f) < 1f);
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
    void glowBitsAreManyAndSitOutsideTheOpening() {
        int cells = count(0.3f, ConstellationCrack.GLOW);
        List<float[]> fine = ConstellationCrack.glowPoints(0.3f, BRANCHES, SEED);
        assertTrue(fine.size() > 2 * cells, "fine bits " + fine.size() + " vs cells " + cells);
        assertTrue(ConstellationCrack.glowPoints(1f, BRANCHES, SEED).isEmpty());
    }
}
