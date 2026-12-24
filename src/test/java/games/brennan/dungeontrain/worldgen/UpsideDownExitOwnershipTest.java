package games.brennan.dungeontrain.worldgen;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The upside-down exit crossfade gives every cell to exactly one layer, so the client can tell which
 * blocks are mirrored (and render them upside down) from the seed and position alone (bug report
 * 5DB5KGCV). Exercises {@link UpsideDownBand#exitOverworldOwns} and the mirror gate the server applies.
 */
class UpsideDownExitOwnershipTest {

    private static final double EPS = 0.1;
    private static final int BED_Y = 76;

    /** The mirror gate the server applies to a non-air reflected block (UpsideDownMirror's exit crossfade). */
    private static boolean mirrorKeeps(double noise, double disperse) {
        if (UpsideDownBand.exitMirrorKeepsAll(disperse, EPS)) return true;
        if (UpsideDownBand.exitMirrorDropsAll(disperse, EPS)) return false;
        return noise < disperse;
    }

    @Test
    void overworldAndMirrorNeverClaimTheSameCellOutsideTheKeepAllEdge() {
        Random r = new Random(42);
        int checked = 0;
        for (int i = 0; i < 200_000; i++) {
            long seed = r.nextLong();
            int x = r.nextInt(200_000) - 100_000;
            int y = r.nextInt(380) - 64;
            int z = r.nextInt(2_000) - 1_000;
            double reveal = r.nextDouble();
            double disperse = 1.0 - reveal;                 // WorldGenCycle#upsideDownExitMirrorDisperseRamp
            if (UpsideDownBand.exitMirrorKeepsAll(disperse, EPS)) continue;
            double n = UpsideDownBand.exitIslandNoise(seed, x, y, z);
            boolean ow = UpsideDownBand.exitOverworldKeepsAll(reveal, EPS)
                    || UpsideDownBand.exitOverworldOwns(n, reveal, y, BED_Y);
            assertFalse(ow && mirrorKeeps(n, disperse),
                    "both layers claim seed=" + seed + " (" + x + "," + y + "," + z + ") reveal=" + reveal);
            checked++;
        }
        assertTrue(checked > 100_000);
    }

    @Test
    void clientTestMatchesTheServerGate() {
        Random r = new Random(7);
        for (int i = 0; i < 50_000; i++) {
            long seed = r.nextLong();
            int x = r.nextInt(200_000);
            int y = r.nextInt(380) - 64;
            int z = r.nextInt(2_000) - 1_000;
            double reveal = r.nextDouble();
            boolean server = UpsideDownBand.exitOverworldKeepsAll(reveal, EPS)
                    || UpsideDownBand.exitOverworldOwns(UpsideDownBand.exitIslandNoise(seed, x, y, z), reveal, y, BED_Y);
            assertEquals(server, UpsideDownBand.exitOverworldOwns(seed, x, y, z, reveal, BED_Y, EPS));
        }
    }

    @Test
    void ownershipFollowsTheCrossfade() {
        // At the band's trailing edge the mirror holds everything above the bed; at the far end the overworld does.
        assertFalse(UpsideDownBand.exitOverworldOwns(0.99, 0.0, BED_Y + 10, BED_Y));
        assertTrue(UpsideDownBand.exitOverworldOwns(0L, 1, BED_Y + 10, 1, 1.0, BED_Y, EPS));
    }
}
