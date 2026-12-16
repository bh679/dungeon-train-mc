package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.worldgen.CycleLayout;
import games.brennan.dungeontrain.worldgen.PlainOverworldSitesTest;
import games.brennan.dungeontrain.worldgen.SecondLapOverworld.Stretch;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which overworld columns a room sample may be cut from ({@link StretchSites}), under the shipped cycle. */
final class StretchSitesTest {

    private static final WorldGenCycle SHIPPED = PlainOverworldSitesTest.SHIPPED;
    private static final long REACH = 960_000L;

    @Test
    @DisplayName("every range chunk is accepted, except in a sunk gap, where none is")
    void sunkGapsAreRefused() {
        int sunk = 0;
        int plain = 0;
        for (int[] range : StretchSites.chunkRanges(SHIPPED, Stretch.VANILLA, REACH)) {
            boolean isSunk = isSunk(range);
            if (isSunk) sunk++; else plain++;
            for (int chunkX = range[0]; chunkX < range[1]; chunkX++) {
                boolean accepted = StretchSites.matches(SHIPPED, Stretch.VANILLA, chunkX << 4);
                if (isSunk) assertFalse(accepted, "sunk chunk " + chunkX + " was accepted");
                else assertTrue(accepted, "vanilla chunk " + chunkX + " was refused");
            }
        }
        assertTrue(sunk > 0, "the shipped cycle no longer has a sunk gap in reach; revisit this test");
        assertTrue(plain > 0, "no ordinary vanilla gap in reach");
    }

    /**
     * The retry pass picks a range by its place in the list, so leaving the sunk gaps out of it would move
     * the rooms of pairs that already stood on good ground. {@code matches} is what turns them away.
     */
    @Test
    @DisplayName("the range list still counts the sunk gaps, so no good pair's pick shifts")
    void rangeListKeepsSunkGaps() {
        List<int[]> ranges = StretchSites.chunkRanges(SHIPPED, Stretch.VANILLA, REACH);
        long gaps = SHIPPED.overworldGapRanges(StretchSites.LAPS).stream()
            .filter(gap -> gap[0] < REACH)
            .map(gap -> SHIPPED.overworldStyleAt((int) ((gap[0] + gap[1]) / 2)))
            .filter(style -> style == CycleLayout.Style.VANILLA || style == CycleLayout.Style.SUNK)
            .count();
        assertEquals(gaps, ranges.size());
    }

    private static boolean isSunk(int[] range) {
        return SHIPPED.overworldStyleAt((range[0] + range[1]) / 2 << 4) == CycleLayout.Style.SUNK;
    }
}
