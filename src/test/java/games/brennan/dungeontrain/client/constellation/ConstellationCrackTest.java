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
    void bitsLeaveAfterTheSnapAndFlyToTheirStar() {
        List<float[]> stars = List.of(new float[] {0.2f, 0.1f}, new float[] {-0.3f, -0.2f});
        List<ConstellationCrack.Bit> bits = ConstellationCrack.bits(BRANCHES, SEED, stars);
        assertFalse(bits.isEmpty());
        for (ConstellationCrack.Bit b : bits) {
            assertTrue(b.leaves() >= ConstellationCrack.SNAP * ConstellationCrack.OPEN_SECONDS);
            float[] star = stars.get(b.star());
            float[] end = ConstellationCrack.leaving(ConstellationCrack.Exit.STARS, b, 1f, star);
            assertEquals(star[0], end[0], 1e-5);
            assertEquals(star[1], end[1], 1e-5);
            float[] dust = ConstellationCrack.leaving(ConstellationCrack.Exit.DUST, b, 1f, star);
            assertTrue(dust[1] < b.y());
            assertEquals(0f, dust[2], 1e-5);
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
    void exitParses() {
        assertEquals(ConstellationCrack.Exit.STARS, ConstellationCrack.Exit.parse("Stars"));
        assertEquals(null, ConstellationCrack.Exit.parse("nope"));
    }
}
